package vibro.navigator.nav.guidance;

import java.util.Objects;

import androidx.annotation.Nullable;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.startup.NavigationStartupLocationSelector;

/** A recent pre-pause sample can corroborate progress for turn timing during brief recovery. */
final class NavigationTurnRecoveryTiming {
    static final long MIN_POSITIONAL_INTERVAL_MS = 2_000L;
    private static final double DEFAULT_POSITION_ONLY_SPEED_LIMIT_MPS = 3;
    private static final double RECENT_SPEED_MULTIPLIER = 2;
    private static final double INCOMING_BEARING_TOLERANCE_DEGREES = 30;
    private static final double MIN_INCOMING_MISMATCH_DEGREES = 60;
    private static final double MAX_INCOMING_MISMATCH_DEGREES = 135;

    record Anchor(String provider, double progressMeters, long timeMs, float accuracy, float speedMps,
            double segmentBearingDegrees) {
        Anchor(String provider, double progressMeters, long timeMs, float accuracy) {
            this(provider, progressMeters, timeMs, accuracy, 0f, Double.NaN);
        }
    }

    @Nullable private Anchor anchor;

    void preserve(@Nullable Anchor sample) {
        anchor = sample;
    }

    void clear() {
        anchor = null;
    }

    boolean movingAway(NavigationLocation location, PolylineIndex.Match match,
            @Nullable Double actualBearingDegrees, long nowMs) {
        if (actualBearingDegrees != null
                && GeoMath.angularDiffDegrees(actualBearingDegrees, match.segmentBearingDegrees) >= 90) {
            return true;
        }
        return hasRecentAnchor(anchor, location, nowMs)
                && anchor.progressMeters() - match.alongTrackMeters > combinedAccuracy(anchor, location);
    }

    boolean confirmsForwardProgress(NavigationLocation location, double alongMeters, long nowMs) {
        return hasRecentAnchor(anchor, location, nowMs)
                && alongMeters - anchor.progressMeters() > combinedAccuracy(anchor, location);
    }

    boolean matchesIncomingBearing(NavigationLocation location, PolylineIndex.Match match,
            @Nullable Double actualBearingDegrees, long nowMs) {
        if (anchor == null || actualBearingDegrees == null) {
            return false;
        }
        double mismatch = GeoMath.angularDiffDegrees(actualBearingDegrees, match.segmentBearingDegrees);
        // A course near the old segment can lag a turn. A course close to reverse is still a hold.
        return mismatch > MIN_INCOMING_MISMATCH_DEGREES && mismatch < MAX_INCOMING_MISMATCH_DEGREES
                && GeoMath.angularDiffDegrees(actualBearingDegrees, anchor.segmentBearingDegrees())
                        <= INCOMING_BEARING_TOLERANCE_DEGREES
                && hasPlausibleTurnPassage(anchor, location, match.alongTrackMeters, nowMs);
    }

    private static boolean hasPlausibleTurnPassage(Anchor anchor, NavigationLocation location,
            double alongMeters, long nowMs) {
        double reportedSpeedLimit = NavigationAcquisitionQuality.trustworthyNativeSpeedMps(location)
                * RECENT_SPEED_MULTIPLIER;
        return positionalSpeed(anchor, location, alongMeters, nowMs,
                Math.max(maximumSpeed(anchor, location), reportedSpeedLimit)) > 0;
    }

    RouteMotionEstimate resolve(NavigationLocation location, double alongMeters, long nowMs) {
        if (!NavigationMotionState.isFresh(location.getElapsedRealtimeOrTimeMs(), nowMs)) {
            return RouteMotionEstimate.unavailable();
        }
        float speed = NavigationAcquisitionQuality.trustworthyNativeSpeedMps(location);
        return RouteMotionEstimate.speedOnly(speed > 0 ? speed : positionalSpeed(anchor, location, alongMeters, nowMs));
    }

    static float positionalSpeed(@Nullable Anchor anchor, NavigationLocation location, double alongMeters, long nowMs) {
        return anchor == null ? 0f
                : positionalSpeed(anchor, location, alongMeters, nowMs, maximumSpeed(anchor, location));
    }

    static float positionalSpeed(Anchor anchor, NavigationLocation location, double alongMeters,
            long nowMs, double maximum) {
        if (!hasRecentAnchor(anchor, location, nowMs)) {
            return 0f;
        }
        long elapsedMs = location.getElapsedRealtimeOrTimeMs() - anchor.timeMs();
        double progressMeters = alongMeters - anchor.progressMeters();
        double minimumProgressMeters = progressMeters - combinedAccuracy(anchor, location);
        if (elapsedMs < MIN_POSITIONAL_INTERVAL_MS || minimumProgressMeters <= 0) {
            return 0f;
        }
        double seconds = elapsedMs / 1_000.0;
        // A re-anchored fix may move ahead of the old filtered center within its uncertainty.
        if (minimumProgressMeters / seconds > maximum) {
            return 0f;
        }
        double speed = Math.min(progressMeters / seconds, maximum);
        return speed >= RouteTimeEstimator.MIN_LIVE_SPEED_METERS_PER_SECOND ? (float) speed : 0f;
    }

    private static boolean hasRecentAnchor(@Nullable Anchor anchor, NavigationLocation location, long nowMs) {
        return anchor != null && Objects.equals(anchor.provider(), location.getProvider())
                && anchor.timeMs() >= 0 && anchor.timeMs() <= nowMs
                && nowMs - anchor.timeMs() < NavigationRouteEtaHistory.TURN_RECOVERY_WINDOW_MS
                && anchor.timeMs() < location.getElapsedRealtimeOrTimeMs()
                && anchor.accuracy() >= 0
                && anchor.accuracy() <= NavigationStartupLocationSelector.MAX_ROUTE_START_ACCURACY_METERS;
    }

    static double combinedAccuracy(Anchor anchor, NavigationLocation location) {
        return (double) anchor.accuracy() + location.getAccuracy();
    }

    private static double maximumSpeed(Anchor anchor, NavigationLocation location) {
        if (!location.hasSpeed()) {
            return Math.max(DEFAULT_POSITION_ONLY_SPEED_LIMIT_MPS, anchor.speedMps() * RECENT_SPEED_MULTIPLIER);
        }
        float speed = location.getSpeed();
        return !location.hasSpeedAccuracy() && Float.isFinite(speed) && speed > 0
                ? Math.max(DEFAULT_POSITION_ONLY_SPEED_LIMIT_MPS, speed * 3.0) : 0;
    }
}
