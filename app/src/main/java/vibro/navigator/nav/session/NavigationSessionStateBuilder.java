package vibro.navigator.nav.session;

import vibro.navigator.nav.time.NavigationDisplayTime;
import vibro.navigator.nav.location.NavigationLocation;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.nav.compass.CompassOrientationCue;
import vibro.navigator.nav.format.NavigationTextResources;
import vibro.navigator.nav.model.NavState;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.presentation.NavStateComposer;
import vibro.navigator.nav.presentation.NavStateCompassHeadingComposer;
import vibro.navigator.nav.presentation.NavStateResourceComposer;
import vibro.navigator.nav.routing.NavigationRouteRequestManager;

final class NavigationSessionStateBuilder {
    @NonNull
    private final NavigationSessionLocationState locationState;
    @NonNull
    private final NavigationSessionHeadingResolver headingResolver;
    @NonNull
    private final NavigationSessionRouteState routeState;
    @NonNull
    private final StraightLineNavigationState straightLineState;
    @NonNull
    private final NavigationRouteRequestManager routeRequestManager;
    @NonNull
    private final NavigationTripStatsTracker tripStatsTracker;
    @NonNull
    private final NavigationAcceptedFixHistory acceptedFixHistory;

    NavigationSessionStateBuilder(
            @NonNull NavigationSessionLocationState locationState,
            @NonNull NavigationSessionHeadingResolver headingResolver,
            @NonNull NavigationSessionRouteState routeState,
            @NonNull StraightLineNavigationState straightLineState,
            @NonNull NavigationRouteRequestManager routeRequestManager,
            @NonNull NavigationTripStatsTracker tripStatsTracker,
            @NonNull NavigationAcceptedFixHistory acceptedFixHistory
    ) {
        this.locationState = locationState;
        this.headingResolver = headingResolver;
        this.routeState = routeState;
        this.straightLineState = straightLineState;
        this.routeRequestManager = routeRequestManager;
        this.tripStatsTracker = tripStatsTracker;
        this.acceptedFixHistory = acceptedFixHistory;
    }

    @NonNull
    NavState build(
            @NonNull NavigationTextResources textResources,
            @NonNull NavigationRequest currentRequest,
            long nextEvaluationDeadlineElapsedMs,
            long nowMs,
            @Nullable Integer fixedSatelliteCount,
            @Nullable Double displayHeadingDegrees,
            @Nullable Float displayHeadingAccuracyDegrees,
            @Nullable CompassOrientationCue orientationCue,
            int acquiredFixCount,
            boolean paused
    ) {
        return build(
                textResources,
                currentRequest,
                nextEvaluationDeadlineElapsedMs,
                nowMs,
                fixedSatelliteCount,
                displayHeadingDegrees,
                displayHeadingAccuracyDegrees,
                orientationCue,
                acquiredFixCount,
                paused,
                true
        );
    }

    @NonNull
    NavState build(
            @NonNull NavigationTextResources textResources,
            @NonNull NavigationRequest currentRequest,
            long nextEvaluationDeadlineElapsedMs,
            long nowMs,
            @Nullable Integer fixedSatelliteCount,
            @Nullable Double displayHeadingDegrees,
            @Nullable Float displayHeadingAccuracyDegrees,
            @Nullable CompassOrientationCue orientationCue,
            int acquiredFixCount,
            boolean paused,
            boolean compassZoomAnimationEnabled
    ) {
        return build(
                textResources,
                currentRequest,
                nextEvaluationDeadlineElapsedMs,
                nowMs,
                fixedSatelliteCount,
                displayHeadingDegrees,
                displayHeadingAccuracyDegrees,
                orientationCue,
                acquiredFixCount,
                paused,
                compassZoomAnimationEnabled,
                true
        );
    }

    @NonNull
    NavState build(
            @NonNull NavigationTextResources textResources,
            @NonNull NavigationRequest currentRequest,
            long nextEvaluationDeadlineElapsedMs,
            long nowMs,
            @Nullable Integer fixedSatelliteCount,
            @Nullable Double displayHeadingDegrees,
            @Nullable Float displayHeadingAccuracyDegrees,
            @Nullable CompassOrientationCue orientationCue,
            int acquiredFixCount,
            boolean paused,
            boolean compassZoomAnimationEnabled,
            boolean stationaryFullRouteZoomEnabled
    ) {
        return build(
                textResources,
                currentRequest,
                nextEvaluationDeadlineElapsedMs,
                new NavigationDisplayTime(nowMs, nowMs),
                fixedSatelliteCount,
                displayHeadingDegrees,
                displayHeadingAccuracyDegrees,
                orientationCue,
                acquiredFixCount,
                paused,
                compassZoomAnimationEnabled,
                stationaryFullRouteZoomEnabled
        );
    }

    @NonNull
    NavState build(
            @NonNull NavigationTextResources textResources,
            @NonNull NavigationRequest currentRequest,
            long nextEvaluationDeadlineElapsedMs,
            @NonNull NavigationDisplayTime time,
            @Nullable Integer fixedSatelliteCount,
            @Nullable Double displayHeadingDegrees,
            @Nullable Float displayHeadingAccuracyDegrees,
            @Nullable CompassOrientationCue orientationCue,
            int acquiredFixCount,
            boolean paused,
            boolean compassZoomAnimationEnabled,
            boolean stationaryFullRouteZoomEnabled
    ) {
        NavigationDisplaySnapshot snapshot = buildSnapshot(
                textResources,
                currentRequest,
                nextEvaluationDeadlineElapsedMs,
                time,
                fixedSatelliteCount,
                displayHeadingDegrees,
                displayHeadingAccuracyDegrees,
                orientationCue,
                acquiredFixCount,
                compassZoomAnimationEnabled,
                stationaryFullRouteZoomEnabled
        );
        if (currentRequest.isStraightLine()) {
            NavState baseState = NavStateResourceComposer.withPauseState(
                    textResources,
                    straightLineState.buildState(currentRequest, snapshot, acceptedFixHistory.snapshot()),
                    paused
            );
            baseState = NavStateCompassHeadingComposer.withHeading(baseState, snapshot.headingDegrees,
                    snapshot.headingAccuracyDegrees, snapshot.headingSource);
            return NavStateComposer.withTripStatus(baseState, tripStatsTracker.snapshot());
        }
        NavState baseState = routeState.advanceDisplayState(snapshot, currentRequest.isRoundTrip());
        if (currentRequest.isRoundTrip()) {
            baseState = NavStateComposer.withBlockedRoadActionAvailable(baseState, false);
        }
        baseState = NavStateResourceComposer.withPauseState(textResources, baseState, paused);
        baseState = NavStateCompassHeadingComposer.withHeading(baseState, snapshot.headingDegrees,
                snapshot.headingAccuracyDegrees, snapshot.headingSource);
        rememberDisplayedRouteHeading(baseState);
        return NavStateComposer.withTripStatus(baseState, tripStatsTracker.snapshot());
    }

    @NonNull
    NavState withDisplayHeading(
            @NonNull NavState base,
            @NonNull NavigationRequest currentRequest,
            @Nullable Double displayHeadingDegrees,
            @Nullable Float displayHeadingAccuracyDegrees,
            long nowMs
    ) {
        NavigationLocation lastFiltered = locationState.getLastFilteredLocation();
        NavigationSessionHeadingResolver.Selection heading = selectHeading(
                currentRequest,
                lastFiltered,
                locationState.isLikelyStationary(nowMs),
                displayHeadingDegrees,
                displayHeadingAccuracyDegrees,
                nowMs
        );
        NavState display = NavStateCompassHeadingComposer.withHeading(
                base,
                heading.headingDegrees,
                heading.headingAccuracyDegrees,
                heading.headingSource
        );
        rememberDisplayedRouteHeading(display);
        return display;
    }

    private void rememberDisplayedRouteHeading(@NonNull NavState display) {
        var compass = display.routeStatus.compassState;
        if (compass == null) {
            return;
        }
        Float localHeading = NavStateCompassHeadingComposer.localRouteReference(compass, compass.displayMode.headingSource);
        if (localHeading != null) {
            // Hold the heading the rider was seeing when they stop.
            headingResolver.rememberDisplayedRouteHeading(localHeading);
        }
    }

    @NonNull
    private NavigationDisplaySnapshot buildSnapshot(
            @NonNull NavigationTextResources textResources,
            @NonNull NavigationRequest currentRequest,
            long nextEvaluationDeadlineElapsedMs,
            @NonNull NavigationDisplayTime time,
            @Nullable Integer fixedSatelliteCount,
            @Nullable Double displayHeadingDegrees,
            @Nullable Float displayHeadingAccuracyDegrees,
            @Nullable CompassOrientationCue orientationCue,
            int acquiredFixCount,
            boolean compassZoomAnimationEnabled,
            boolean stationaryFullRouteZoomEnabled
    ) {
        NavigationLocation lastFiltered = locationState.getLastFilteredLocation();
        float speedMps = lastFiltered != null ? locationState.speedMps(lastFiltered) : 0f;
        float displaySpeedMps = lastFiltered != null ? locationState.displaySpeedMps(lastFiltered) : 0f;
        boolean likelyStationary = locationState.isLikelyStationary(time.elapsedRealtimeMs);
        float accuracyMeters = lastFiltered != null
                ? locationState.accuracyMeters(lastFiltered)
                : Float.MAX_VALUE;
        NavigationSessionHeadingResolver.Selection heading = selectHeading(
                currentRequest,
                lastFiltered,
                likelyStationary,
                displayHeadingDegrees,
                displayHeadingAccuracyDegrees,
                time.elapsedRealtimeMs
        );
        return NavigationDisplaySnapshot.builder(textResources)
                .location(lastFiltered, speedMps, displaySpeedMps, likelyStationary, accuracyMeters)
                .motionState(locationState.motionState(time.elapsedRealtimeMs))
                .gps(fixedSatelliteCount, acquiredFixCount)
                .heading(heading.headingDegrees, heading.headingAccuracyDegrees, heading.headingSource)
                .orientationCue(likelyStationary ? orientationCue : null)
                .blockedPoints(routeState.copyBlockedPoints())
                .timing(nextEvaluationDeadlineElapsedMs, time)
                .routeCalculation(
                        routeRequestManager.isVisibleRouteCalculationInProgress(),
                        routeRequestManager.getInProgressNotice(),
                        routeRequestManager.getLastRouteFailure()
                )
                .compassZoomAnimationEnabled(compassZoomAnimationEnabled)
                .stationaryFullRouteZoomEnabled(stationaryFullRouteZoomEnabled)
                .build();
    }

    @NonNull
    private NavigationSessionHeadingResolver.Selection selectHeading(
            @NonNull NavigationRequest currentRequest,
            @Nullable NavigationLocation lastFiltered,
            boolean likelyStationary,
            @Nullable Double displayHeadingDegrees,
            @Nullable Float displayHeadingAccuracyDegrees,
            long nowMs
    ) {
        boolean locationHeading = currentRequest.isStraightLine() || routeState.usesLocationHeading();
        headingResolver.synchronizeRoute(locationHeading ? null : routeState.currentRoute());
        return headingResolver.selectHeading(
                lastFiltered,
                likelyStationary,
                displayHeadingDegrees,
                displayHeadingAccuracyDegrees,
                nowMs,
                locationHeading ? null : routeState.currentDisplayBearingDegrees(lastFiltered),
                locationHeading
        );
    }
}
