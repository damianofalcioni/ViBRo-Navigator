package vibro.navigator.nav.session;

import vibro.navigator.nav.guidance.NavigationTurnEvent;
import vibro.navigator.nav.model.NavState;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.presentation.NavStateComposer;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.brouter.NogoPoint;
import vibro.navigator.nav.format.NavigationTextResources;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.routing.NavigationRouteRequestSnapshot;

import java.util.List;

// Route coordinator: route safety policies stay split across named helpers even though they meet in this class.
public final class NavigationSessionRouteState {

    final NavigationSessionRouteComponents components = new NavigationSessionRouteComponents();
    private boolean singleInstructionMode;
    private long displayedHistoryRevision = -1;

    public void reset() {
        components.reset();
        displayedHistoryRevision = -1;
    }

    void clearMotionEvidence(boolean preserveRecoveryAnchor) {
        if (preserveRecoveryAnchor) {
            components.turnState.onGuidancePaused();
            components.progressTracker.etaHistory().preserveRecoveryAnchor();
        }
        components.deviationHandler.resetMotionEvidence();
        components.progressTracker.reset();
        components.geometryState.clearArrivalEvidence();
        components.intermediateArrivalTracker.clearArrivalEvidence();
        components.directGuidance.state().clearMotionEvidence(preserveRecoveryAnchor);
    }

    void setSingleInstructionMode(boolean singleInstructionMode) {
        this.singleInstructionMode = singleInstructionMode;
    }

    public boolean hasActiveRoute() {
        return components.geometryState.hasActiveRoute();
    }

    boolean isBeelineGuidanceActive() {
        return components.directGuidance.activeTarget() != null;
    }

    boolean usesLocationHeading() {
        return components.headingHandoff.usesLocationHeading();
    }

    boolean isDestinationReached() {
        return components.turnState.isDestinationReached();
    }

    @Nullable
    NavigationRouteDirectionDetails directionDetails(@NonNull NavigationDisplaySnapshot snapshot) {
        return NavigationRouteDirectionDetails.match(
                snapshot,
                components.geometryState,
                components.turnState,
                components.progressTracker,
                components.directGuidance.activeTarget(),
                components.directGuidance.resolveRouteMatch(
                        snapshot.lastFiltered,
                        snapshot.accuracyMeters
                ),
                components.displayState.targetsForDetails(components.intermediateArrivalTracker.completedCount()),
                components.displayState.corridorAccuracyMeters(snapshot),
                components.deviationHandler.isWrongDirectionConfirmed()
        );
    }

    @NonNull
    NavigationRouteHistory historyForExport() {
        return components.routeHistory;
    }

    NavigationBeelineRecoveryState beelineRecovery() {
        return components.directGuidance.state().recovery;
    }

    @Nullable
    public GeoJsonRoute currentRoute() {
        return components.geometryState.route();
    }

    @NonNull
    public List<LatLon> remainingIntermediateStops(@NonNull List<LatLon> fallbackStops) {
        return components.intermediateArrivalTracker.remainingStops(fallbackStops);
    }

    @NonNull
    public List<NogoPoint> copyBlockedPoints() {
        return components.blockedRouteState.copyBlockedPoints();
    }

    @NonNull
    public NavigationRouteEvaluation evaluateLocation(
            @NonNull NavigationLocation filtered,
            float speedMps,
            float accuracyMeters,
            @Nullable Double actualBearingDegrees,
            long nowMs,
            long fastChecksUntilMs
    ) {
        return evaluateLocation(
                filtered,
                speedMps,
                false,
                accuracyMeters,
                actualBearingDegrees,
                nowMs,
                fastChecksUntilMs
        );
    }

    @NonNull
    public NavigationRouteEvaluation evaluateLocation(
            @NonNull NavigationLocation filtered,
            float speedMps,
            boolean likelyStationary,
            float accuracyMeters,
            @Nullable Double actualBearingDegrees,
            long nowMs,
            long fastChecksUntilMs
    ) {
        return evaluateLocation(
                filtered,
                speedMps,
                likelyStationary,
                !likelyStationary,
                accuracyMeters,
                actualBearingDegrees,
                nowMs,
                fastChecksUntilMs,
                false
        );
    }

    @NonNull
    public NavigationRouteEvaluation evaluateLocation(
            @NonNull NavigationLocation filtered,
            float speedMps,
            boolean likelyStationary,
            boolean confirmedMoving,
            float accuracyMeters,
            @Nullable Double actualBearingDegrees,
            long nowMs,
            long fastChecksUntilMs,
            boolean verifyReacquiredPosition
    ) {
        return evaluateLocation(filtered, speedMps, likelyStationary, confirmedMoving, accuracyMeters,
                actualBearingDegrees, nowMs, fastChecksUntilMs, verifyReacquiredPosition, false, false, null);
    }

    @NonNull
    NavigationRouteEvaluation evaluateLocation(
            @NonNull NavigationLocation filtered,
            float speedMps,
            boolean likelyStationary,
            boolean confirmedMoving,
            float accuracyMeters,
            @Nullable Double actualBearingDegrees,
            long nowMs,
            long fastChecksUntilMs,
            boolean verifyReacquiredPosition,
            boolean recoveryTurnTiming,
            boolean scheduledTripGap,
            @Nullable NavigationLocation selectedLocation
    ) {
        boolean wasBeeline = isBeelineGuidanceActive();
        NavigationRouteEvaluation evaluation = components.routeEvaluator.evaluateLocation(
                filtered,
                speedMps,
                likelyStationary,
                confirmedMoving,
                accuracyMeters,
                actualBearingDegrees,
                nowMs,
                fastChecksUntilMs,
                verifyReacquiredPosition,
                recoveryTurnTiming,
                singleInstructionMode,
                scheduledTripGap,
                selectedLocation
        );
        components.headingHandoff.onLocationEvaluated(wasBeeline, filtered,
                likelyStationary, evaluation, nowMs);
        var directTarget = components.directGuidance.activeTarget();
        beelineRecovery().setTarget(directTarget);
        components.directGuidance.state().turnRecovery.record(directTarget, filtered, confirmedMoving, nowMs);
        return evaluation;
    }

    @Nullable
    public Double currentSegmentBearingDegrees(@Nullable NavigationLocation lastFiltered) {
        if (lastFiltered == null || components.geometryState.isRouteUnavailable()) {
            return null;
        }
        float accuracyMeters = lastFiltered.hasAccuracy()
                ? lastFiltered.getAccuracy()
                : Float.MAX_VALUE;
        return components.directGuidance.expectedRouteBearingDegrees(
                lastFiltered,
                accuracyMeters
        );
    }

    @Nullable
    Double currentDisplayBearingDegrees(@Nullable NavigationLocation location) {
        if (location == null || components.geometryState.isRouteUnavailable()) {
            return null;
        }
        float accuracy = location.hasAccuracy() ? location.getAccuracy() : Float.MAX_VALUE;
        return components.directGuidance.displayRouteBearingDegrees(location, accuracy);
    }

    void recordRecalculationFixPath(
            @NonNull NavigationLocation filtered,
            @NonNull NavigationRouteEvaluation evaluation,
            boolean routeCalculationInProgress
    ) {
        components.routeHistory.recordRerouteFixPath(
                filtered,
                evaluation,
                routeCalculationInProgress
        );
    }

    @Nullable
    public Double currentRouteBearingDegrees(@Nullable NavigationLocation lastFiltered) {
        Double directGuidanceBearingDegrees =
                components.directGuidance.bearingDegreesFrom(lastFiltered);
        return directGuidanceBearingDegrees != null
                ? directGuidanceBearingDegrees
                : currentSegmentBearingDegrees(lastFiltered);
    }

    @NonNull
    NavigationBlockedRoadActionResult performBlockedRoadAction(
            @Nullable NavigationLocation lastFiltered,
            long nowMs
    ) {
        return components.blockedRoadAction.perform(lastFiltered, nowMs);
    }

    /** Synchronous policy convenience; asynchronous handoffs must supply their actual elapsed application time. */
    @NonNull
    public List<NavigationTurnEvent> applyRouteResult(
            @NonNull NavigationTextResources textResources,
            @NonNull NavigationRouteRequestSnapshot snapshot,
            @NonNull GeoJsonRoute newRoute,
            @Nullable NavigationLocation lastFiltered,
            float speedMps,
            long beganAt
    ) {
        return applyRouteResult(
                textResources,
                snapshot,
                newRoute,
                lastFiltered,
                speedMps,
                false,
                beganAt,
                lastFiltered != null ? lastFiltered.getElapsedRealtimeOrTimeMs() : 0L
        );
    }

    @NonNull
    public List<NavigationTurnEvent> applyRouteResult(
            @NonNull NavigationTextResources textResources,
            @NonNull NavigationRouteRequestSnapshot snapshot,
            @NonNull GeoJsonRoute newRoute,
            @Nullable NavigationLocation lastFiltered,
            float speedMps,
            boolean likelyStationary,
            long beganAt,
            long appliedAtElapsedMs
    ) {
        return applyRouteResult(textResources, snapshot, newRoute, lastFiltered, speedMps, likelyStationary,
                beganAt, appliedAtElapsedMs, false);
    }

    @NonNull
    List<NavigationTurnEvent> applyRouteResult(NavigationTextResources textResources,
            NavigationRouteRequestSnapshot snapshot, GeoJsonRoute newRoute, @Nullable NavigationLocation lastFiltered,
            float speedMps, boolean likelyStationary, long beganAt, long appliedAtElapsedMs, boolean paused) {
        components.progressTracker.etaHistory().clearRecoveryAnchor();
        components.deviationHandler.reset();
        components.progressTracker.reset();
        boolean wasBeeline = isBeelineGuidanceActive();
        List<NavigationTurnEvent> events = components.routeResultApplier.applyRouteResult(new NavigationRouteResultInput(
                textResources,
                snapshot,
                newRoute,
                lastFiltered,
                speedMps,
                likelyStationary,
                beganAt,
                appliedAtElapsedMs,
                singleInstructionMode,
                paused
        ));
        components.headingHandoff.onRouteApplied(wasBeeline);
        return events;
    }

    @NonNull
    public NavState advanceDisplayState(@NonNull NavigationDisplaySnapshot snapshot) {
        return advanceDisplayState(snapshot, false);
    }

    @NonNull
    public NavState advanceDisplayState(
            @NonNull NavigationDisplaySnapshot snapshot,
            boolean showNextManeuverCue
    ) {
        if (displayedHistoryRevision != components.routeHistory.revision()) {
            components.displayState.compassMemory.synchronizeHistory(components.routeHistory.entryMeters(),
                    components.routeHistory.archivedSegmentsSnapshot(),
                    components.routeHistory.recalculationBridgeSegmentsSnapshot());
            displayedHistoryRevision = components.routeHistory.revision();
        }
        NavState state = components.displayState.buildState(
                snapshot,
                components.geometryState,
                components.turnState,
                components.progressTracker,
                components.directGuidance.activeTarget(),
                components.directGuidance.resolveRouteMatch(
                        snapshot.lastFiltered,
                        snapshot.accuracyMeters
                ),
                showNextManeuverCue,
                components.intermediateArrivalTracker.completedCount(),
                components.deviationHandler.isWrongDirectionConfirmed()
        );
        if (components.turnState.isDestinationReached()) {
            state = NavStateComposer.withBlockedRoadActionAvailable(state, false);
        }
        components.displayState.rememberRenderedState(state, snapshot);
        return state;
    }

    @NonNull
    NavState buildState(
            @NonNull NavigationTextResources textResources,
            @Nullable NavigationLocation lastFiltered,
            float speedMps,
            boolean likelyStationary,
            float accuracyMeters,
            @Nullable Integer fixedSatelliteCount,
            @Nullable Double headingDegrees,
            @Nullable Float headingAccuracyDegrees,
            long nextEvaluationDeadlineElapsedMs,
            long nowMs,
            boolean routeCalculationInProgress,
            @Nullable String routeCalculationNotice,
            @Nullable Throwable lastRouteFailure
    ) {
        return advanceDisplayState(NavigationDisplaySnapshot.builder(textResources)
                .location(lastFiltered, speedMps, likelyStationary, accuracyMeters)
                .gps(fixedSatelliteCount, 0)
                .heading(headingDegrees, headingAccuracyDegrees)
                .blockedPoints(copyBlockedPoints())
                .timing(nextEvaluationDeadlineElapsedMs, nowMs)
                .routeCalculation(routeCalculationInProgress, routeCalculationNotice, lastRouteFailure)
                .build());
    }

}
