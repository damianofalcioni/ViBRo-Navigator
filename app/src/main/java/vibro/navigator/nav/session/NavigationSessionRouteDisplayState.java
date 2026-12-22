package vibro.navigator.nav.session;

import vibro.navigator.nav.compass.CompassOrientationCue;
import vibro.navigator.nav.guidance.NavigationRouteProgressTracker;
import vibro.navigator.nav.guidance.NavigationTurnState;
import vibro.navigator.nav.model.NavState;
import vibro.navigator.nav.presentation.NavStateBuildInput;
import vibro.navigator.nav.presentation.NavStateComposer;
import vibro.navigator.nav.model.NavTarget;
import vibro.navigator.nav.compass.NavCompassStateInput;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.R;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.format.NavigationTextResources;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.NavigationRouteGeometryState;
import vibro.navigator.nav.route.PolylineIndex;

import java.util.ArrayList;
import java.util.List;

public final class NavigationSessionRouteDisplayState {
    private static final double TRACK_INDEX_TOLERANCE_METERS = 1.0;

    @NonNull
    private List<NavTarget> targets = new ArrayList<>();
    @NonNull
    final CompassDisplayMemory compassMemory = new CompassDisplayMemory();

    public void reset() {
        targets = new ArrayList<>();
        compassMemory.reset();
    }

    public void rememberSmoothedAccuracyMeters(float smoothedAccuracyMeters) {
        compassMemory.rememberSmoothedAccuracyMeters(smoothedAccuracyMeters);
    }

    public void onRouteApplied(
            @NonNull NavigationTextResources textResources,
            @NonNull GeoJsonRoute route,
            @NonNull PolylineIndex polylineIndex,
            @NonNull List<LatLon> intermediateStops
    ) {
        compassMemory.onRouteApplied(
                route,
                polylineIndex,
                intermediateStops
        );
        targets = buildTargets(textResources, intermediateStops, polylineIndex);
    }

    @NonNull
    public NavState buildState(
            @NonNull NavigationDisplaySnapshot snapshot,
            @NonNull NavigationRouteGeometryState geometryState,
            @NonNull NavigationTurnState turnState,
            @NonNull NavigationRouteProgressTracker progressTracker
    ) {
        return buildState(
                snapshot,
                geometryState,
                turnState,
                progressTracker,
                null,
                null,
                false,
                0,
                false
        );
    }

    @NonNull
    NavState buildState(
            @NonNull NavigationDisplaySnapshot snapshot,
            @NonNull NavigationRouteGeometryState geometryState,
            @NonNull NavigationTurnState turnState,
            @NonNull NavigationRouteProgressTracker progressTracker,
            @Nullable LatLon directGuidanceTarget,
            @Nullable PolylineIndex.Match routeMatchOverride,
            boolean showNextManeuverCue,
            int completedStops,
            boolean wrongDirection
    ) {
        if (snapshot.lastFiltered == null) {
            return NavigationNoRouteDisplayState.waitingForLocation(snapshot);
        }
        if (snapshot.routeCalculationInProgress) {
            return NavigationNoRouteDisplayState.calculating(snapshot);
        }
        if (!geometryState.hasActiveRoute()) {
            return NavigationNoRouteDisplayState.build(snapshot);
        }

        float compassAccuracyMeters = corridorAccuracyMeters(snapshot);
        var directions = NavigationRouteDirectionDetails.match(snapshot, geometryState, turnState, progressTracker,
                directGuidanceTarget, routeMatchOverride, targetsForDetails(completedStops), compassAccuracyMeters,
                wrongDirection);
        if (directions == null) {
            return NavigationNoRouteDisplayState.unmatched(snapshot);
        }

        var route = directions.route();
        var polylineIndex = directions.index();
        var match = directions.match();
        CompassOrientationCue orientationCue = resolveOrientationCue(
                snapshot,
                turnState,
                route,
                polylineIndex,
                match,
                (float) geometryState.displayBearingDegrees(match),
                showNextManeuverCue,
                directGuidanceTarget,
                directions.holdsRoadGuidance()
        );
        NavCompassStateInput compassInput = NavCompassStateInput.builder(route, polylineIndex, snapshot.lastFiltered)
                .routeProgress(match.alongTrackMeters)
                .motion(
                        snapshot.displaySpeedMps,
                        snapshot.likelyStationary,
                        compassAccuracyMeters
                )
                .destinationReachedRadiusMeters((float)
                        NavigationRouteGeometryState.resolveDestinationReachedRadiusMeters(compassAccuracyMeters))
                .heading(snapshot.headingDegrees, snapshot.headingAccuracyDegrees)
                .radiusMemory(
                        CompassZoomAnimationPolicy.previousVisibleRadius(
                                snapshot.compassZoomAnimationEnabled,
                                compassMemory.lastVisibleRadiusMeters()
                        ),
                        compassMemory.lastReliableMovingVisibleRadiusMeters(),
                        CompassZoomAnimationPolicy.updateDeltaMs(
                                snapshot.compassZoomAnimationEnabled,
                                compassMemory.resolveRadiusUpdateDeltaMs(snapshot.nowElapsedMs)
                        )
                )
                .speedBucketMemory(compassMemory.lastReliableMovingSpeedBucket())
                .geometry(
                        compassMemory.routeGeometry(),
                        CompassZoomAnimationPolicy.transition(
                                snapshot.compassZoomAnimationEnabled,
                                compassMemory.radiusTransition
                        )
                )
                .stationaryFullRouteZoomEnabled(snapshot.stationaryFullRouteZoomEnabled)
                .routeStartApproachTarget(directGuidanceTarget)
                .orientationCue(orientationCue)
                .blockedAreas(NavigationBlockedCompassAreas.project(snapshot.lastFiltered, snapshot.blockedPoints))
                .nowMs(snapshot.nowElapsedMs)
                .build();
        NavState state = NavStateComposer.from(NavStateBuildInput
                .builder(snapshot.textResources, route, polylineIndex, snapshot.lastFiltered)
                .routeProgress(match.alongTrackMeters, turnState.getNextHintIdx(), match.segmentIndex)
                .motion(
                        snapshot.displaySpeedMps,
                        directions.etaSpeedMps(),
                        snapshot.likelyStationary,
                        snapshot.accuracyMeters,
                        compassAccuracyMeters
                )
                .gps(snapshot.fixedSatelliteCount, snapshot.acquiredFixCount)
                .heading(snapshot.headingDegrees, snapshot.headingAccuracyDegrees)
                .compass(compassInput)
                .timing(snapshot.nextEvaluationDeadlineElapsedMs, snapshot.nowMs)
                .destinationReached(turnState.isDestinationReached())
                .intermediateDestinationReachedTrackIndex(turnState.getIntermediateDestinationReachedTrackIndex())
                .targets(directions.targets())
                .build(), directions.upcoming());
        return NavigationNoRouteDisplayState.withLastRouteFailureNotice(snapshot, state);
    }

    float corridorAccuracyMeters(@NonNull NavigationDisplaySnapshot snapshot) {
        return compassMemory.resolveAccuracyMeters(snapshot.accuracyMeters);
    }

    @NonNull
    public void rememberRenderedState(@NonNull NavState state, @NonNull NavigationDisplaySnapshot snapshot) {
        if (snapshot.lastFiltered != null) {
            compassMemory.rememberCompassState(
                    state,
                    snapshot.nowElapsedMs,
                    snapshot.lastFiltered,
                    snapshot.displaySpeedMps,
                    snapshot.likelyStationary
            );
        }
    }

    @NonNull
    List<NavTarget> targetsForDetails(int completedStops) {
        // A position re-anchor must never put a consumed stop back in the itinerary.
        int first = Math.min(completedStops, targets.size());
        return targets.subList(first, targets.size());
    }

    @NonNull
    private List<NavTarget> buildTargets(
            @NonNull NavigationTextResources textResources,
            @NonNull List<LatLon> intermediates,
            @NonNull PolylineIndex index
    ) {
        List<NavTarget> out = new ArrayList<>();
        var stopDistances = index.matchStopDistancesInOrder(intermediates);
        for (int i = 0; i < stopDistances.size(); i++) {
            double alongTrackMeters = stopDistances.get(i);
            out.add(new NavTarget(
                    textResources.getString(R.string.format_stop_label, i + 1),
                    alongTrackMeters,
                    index.firstPointAtOrAfterDistance(alongTrackMeters - TRACK_INDEX_TOLERANCE_METERS)
            ));
        }
        out.add(new NavTarget(
                textResources.getString(R.string.nav_destination_label),
                index.totalLengthMeters(),
                -1
        ));
        return out;
    }

    @Nullable
    private CompassOrientationCue resolveOrientationCue(
            @NonNull NavigationDisplaySnapshot snapshot,
            @NonNull NavigationTurnState turnState,
            @NonNull GeoJsonRoute route,
            @NonNull PolylineIndex polylineIndex,
            @NonNull PolylineIndex.Match match,
            float routeDisplayBearing,
            boolean showNextManeuverCue,
            @Nullable LatLon directGuidanceTarget,
            boolean holdRoadGuidance
    ) {
        if (directGuidanceTarget != null && snapshot.lastFiltered != null) {
            return compassMemory.resolveDirectGuidanceCue(snapshot.lastFiltered, directGuidanceTarget);
        }
        if (holdRoadGuidance) {
            // A projected turn is misleading outside the corridor or while traveling in reverse.
            compassMemory.clearTurnManeuverCue();
            return null;
        }
        return compassMemory.resolveOrientationCue(
                snapshot,
                turnState.maneuverCueHint(showNextManeuverCue, polylineIndex, match.alongTrackMeters),
                polylineIndex,
                match,
                route.voiceHints,
                routeDisplayBearing
        );
    }

}
