package vibro.navigator.nav.session;

import vibro.navigator.nav.location.NavigationLocation;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.compass.CompassOrientationCue;
import vibro.navigator.nav.compass.CompassRadiusTransition;
import vibro.navigator.nav.compass.CompassRouteGeometry;
import vibro.navigator.nav.compass.CompassRouteGeometryFactory;
import vibro.navigator.nav.compass.NavCompassStateFactory;
import vibro.navigator.nav.model.NavState;
import vibro.navigator.nav.policy.NavigationSpeedBucket;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.VoiceHint;

import java.util.List;

final class CompassDisplayMemory {
    private static final long NO_COMPASS_RADIUS_UPDATE_TIME_MS = -1L;

    @Nullable
    private CompassRouteGeometry routeGeometry;
    private CompassRouteGeometry originalGeometry;
    @Nullable
    private Float lastVisibleRadiusMeters;
    @Nullable
    private Float lastReliableMovingVisibleRadiusMeters;
    @Nullable
    private NavigationSpeedBucket lastReliableMovingSpeedBucket;
    @Nullable
    private CompassOrientationCue activeTurnManeuverCue;
    @Nullable
    private VoiceHint activeTurnManeuver;
    private float lastSmoothedAccuracyMeters = Float.NaN;
    private long lastRadiusUpdateTimeMs = NO_COMPASS_RADIUS_UPDATE_TIME_MS;
    @NonNull
    final CompassRadiusTransition radiusTransition = new CompassRadiusTransition(1_000L);

    void reset() {
        routeGeometry = null;
        originalGeometry = null;
        lastVisibleRadiusMeters = null;
        lastReliableMovingVisibleRadiusMeters = null;
        lastReliableMovingSpeedBucket = null;
        clearTurnManeuverCue();
        lastSmoothedAccuracyMeters = Float.NaN;
        lastRadiusUpdateTimeMs = NO_COMPASS_RADIUS_UPDATE_TIME_MS;
        radiusTransition.reset();
    }

    void onRouteApplied(
            @NonNull GeoJsonRoute route,
            @NonNull PolylineIndex polylineIndex,
            @NonNull List<LatLon> intermediateStops
    ) {
        routeGeometry = CompassRouteGeometryFactory.build(
                route,
                polylineIndex,
                intermediateStops
        );
        originalGeometry = routeGeometry;
        lastVisibleRadiusMeters = null;
        clearTurnManeuverCue();
        lastSmoothedAccuracyMeters = Float.NaN;
        lastRadiusUpdateTimeMs = NO_COMPASS_RADIUS_UPDATE_TIME_MS;
        radiusTransition.reset();
    }

    void rememberSmoothedAccuracyMeters(float smoothedAccuracyMeters) {
        lastSmoothedAccuracyMeters = smoothedAccuracyMeters;
    }

    float resolveAccuracyMeters(float fallbackAccuracyMeters) {
        if (Float.isFinite(lastSmoothedAccuracyMeters) && lastSmoothedAccuracyMeters > 0f) {
            return lastSmoothedAccuracyMeters;
        }
        return Float.isFinite(fallbackAccuracyMeters) && fallbackAccuracyMeters > 0f
                ? fallbackAccuracyMeters
                : 0f;
    }

    @Nullable
    CompassOrientationCue resolveOrientationCue(
            @NonNull NavigationDisplaySnapshot snapshot,
            @Nullable VoiceHint maneuver,
            @NonNull PolylineIndex polylineIndex,
            @NonNull PolylineIndex.Match match,
            @NonNull List<VoiceHint> routeHints,
            float routeDisplayBearing
    ) {
        if (maneuver == null || maneuver.isRoundabout()) {
            clearTurnManeuverCue();
            CompassOrientationCue roundabout = RoundaboutOrientationCue.resolve(
                    maneuver, polylineIndex, match, routeHints, snapshot.motionState.isMoving(), snapshot.speedMps,
                    routeDisplayBearing);
            return roundabout != null ? roundabout : snapshot.orientationCue;
        }
        CompassOrientationCue closeTurn = RoadTurnOrientationCue.resolve(
                maneuver, polylineIndex, match, routeHints, snapshot.motionState.isMoving());
        if (closeTurn != null) {
            return closeTurn;
        }
        if (maneuver == activeTurnManeuver) {
            return activeTurnManeuverCue;
        }
        activeTurnManeuver = maneuver;
        activeTurnManeuverCue = RoadTurnOrientationCue.resolveRegular(
                maneuver,
                polylineIndex,
                normalizeHeading(snapshot.headingDegrees)
        );
        return activeTurnManeuverCue;
    }

    @NonNull
    CompassOrientationCue resolveDirectGuidanceCue(@NonNull NavigationLocation location, @NonNull LatLon target) {
        clearTurnManeuverCue();
        return new CompassOrientationCue((float) GeoMath.bearingDegrees(
                location.getLatitude(), location.getLongitude(), target.lat, target.lon));
    }

    long resolveRadiusUpdateDeltaMs(long nowMs) {
        if (lastRadiusUpdateTimeMs == NO_COMPASS_RADIUS_UPDATE_TIME_MS || nowMs <= lastRadiusUpdateTimeMs) {
            return 0L;
        }
        return nowMs - lastRadiusUpdateTimeMs;
    }

    void synchronizeHistory(double entry, List<List<LatLon>> passed, List<List<LatLon>> bridges) {
        if (originalGeometry != null) {
            routeGeometry = originalGeometry.withTravelHistory(entry, passed, bridges);
        }
    }

    void rememberCompassState(
            @NonNull NavState state,
            long nowMs,
            @Nullable NavigationLocation lastFiltered,
            float speedMps,
            boolean likelyStationary
    ) {
        if (state.routeStatus.compassState == null) {
            return;
        }
        lastVisibleRadiusMeters = state.routeStatus.compassState.radiusState.visibleRadiusMeters;
        lastRadiusUpdateTimeMs = nowMs;
        if (lastFiltered != null
                && NavCompassStateFactory.hasReliableMovingSpeed(lastFiltered, speedMps, likelyStationary)) {
            lastReliableMovingVisibleRadiusMeters =
                    state.routeStatus.compassState.radiusState.movingScaleVisibleRadiusMeters;
            lastReliableMovingSpeedBucket =
                    state.routeStatus.compassState.displayMode.movingScaleSpeedBucket;
        }
    }

    @Nullable
    CompassRouteGeometry routeGeometry() {
        return routeGeometry;
    }

    @Nullable
    Float lastVisibleRadiusMeters() {
        return lastVisibleRadiusMeters;
    }

    @Nullable
    Float lastReliableMovingVisibleRadiusMeters() {
        return lastReliableMovingVisibleRadiusMeters;
    }

    @Nullable
    NavigationSpeedBucket lastReliableMovingSpeedBucket() {
        return lastReliableMovingSpeedBucket;
    }

    void clearTurnManeuverCue() {
        activeTurnManeuverCue = null;
        activeTurnManeuver = null;
    }

    private static float normalizeHeading(@Nullable Double headingDegrees) {
        if (headingDegrees == null || !Double.isFinite(headingDegrees)) {
            return 0f;
        }
        double normalized = headingDegrees % 360.0;
        if (normalized < 0.0) {
            normalized += 360.0;
        }
        return (float) normalized;
    }
}
