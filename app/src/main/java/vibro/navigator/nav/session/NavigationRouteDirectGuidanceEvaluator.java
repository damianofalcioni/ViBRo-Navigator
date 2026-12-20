package vibro.navigator.nav.session;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.List;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.guidance.NavigationRouteDeviationHandler;
import vibro.navigator.nav.guidance.NavigationRouteProgressTracker;
import vibro.navigator.nav.guidance.NavigationTurnState;
import vibro.navigator.nav.guidance.NavigationTurnEvent;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;
import vibro.navigator.nav.route.NavigationRouteGeometryState;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.RouteStartApproach;
import vibro.navigator.nav.session.NavigationBeelineCompletionPolicy.Completion;

final class NavigationRouteDirectGuidanceEvaluator {
    private static final long DIRECT_GUIDANCE_INTERVAL_MS = 3_000L;

    @NonNull
    private final NavigationRouteGeometryState geometryState;
    @NonNull
    private final NavigationTurnState turnState;
    @NonNull
    private final NavigationRouteProgressTracker progressTracker;
    @NonNull
    private final NavigationRouteDeviationHandler deviationHandler;
    @NonNull
    private final NavigationRouteDirectGuidanceState directGuidanceState;
    @NonNull
    private final NavigationRouteHistory routeHistory;
    private final NavigationBeelineCompletionPolicy completionPolicy;

    NavigationRouteDirectGuidanceEvaluator(
            @NonNull NavigationRouteGeometryState geometryState,
            @NonNull NavigationTurnState turnState,
            @NonNull NavigationRouteProgressTracker progressTracker,
            @NonNull NavigationRouteDeviationHandler deviationHandler,
            @NonNull NavigationBeelineCompletionPolicy completionPolicy,
            @NonNull NavigationRouteDirectGuidanceState directGuidanceState,
            @NonNull NavigationRouteHistory routeHistory
    ) {
        this.geometryState = geometryState;
        this.turnState = turnState;
        this.progressTracker = progressTracker;
        this.deviationHandler = deviationHandler;
        this.directGuidanceState = directGuidanceState;
        this.routeHistory = routeHistory;
        this.completionPolicy = completionPolicy;
    }

    @NonNull
    PolylineIndex.Match constrainRouteMatch(
            @NonNull NavigationLocation location,
            @NonNull PolylineIndex.Match fallbackMatch
    ) {
        return directGuidanceState.constrainRouteMatch(location, fallbackMatch);
    }

    int minimumRouteSegmentIndex() {
        return directGuidanceState.minimumRouteSegmentIndex();
    }

    boolean isRouteBeelineActive() {
        return directGuidanceState.isRouteBeelineActive();
    }

    boolean hasActiveDirectTarget() {
        return directGuidanceState.activeDirectTarget() != null;
    }

    boolean shouldHoldRouteDeviationWhileStationary(boolean likelyStationary) {
        return directGuidanceState.shouldHoldRouteDeviationWhileStationary(likelyStationary);
    }

    @Nullable
    NavigationRouteEvaluation evaluateIfNeeded(
            @NonNull NavigationLocation filtered,
            @NonNull PolylineIndex.Match routeMatch,
            float speedMps,
            boolean likelyStationary,
            float currentAccuracyMeters,
            float trustedAccuracyMeters,
            long nowMs,
            long fastChecksUntilMs,
            boolean singleInstructionMode,
            boolean recoveryEligible
    ) {
        NavigationRouteEvaluation routeStartApproach = evaluateRouteStartApproachIfNeeded(
                filtered,
                routeMatch,
                speedMps,
                likelyStationary,
                currentAccuracyMeters,
                trustedAccuracyMeters,
                nowMs,
                fastChecksUntilMs,
                singleInstructionMode,
                recoveryEligible
        );
        return routeStartApproach != null
                ? routeStartApproach
                : evaluateRouteBeelineIfNeeded(
                        filtered,
                        routeMatch,
                        speedMps,
                        likelyStationary,
                        trustedAccuracyMeters,
                        nowMs,
                        fastChecksUntilMs,
                        singleInstructionMode,
                        recoveryEligible
                );
    }

    @Nullable
    private NavigationRouteEvaluation evaluateRouteStartApproachIfNeeded(
            @NonNull NavigationLocation filtered,
            @NonNull PolylineIndex.Match match,
            float speedMps,
            boolean likelyStationary,
            float currentAccuracyMeters,
            float trustedAccuracyMeters,
            long nowMs,
            long fastChecksUntilMs,
            boolean singleInstructionMode,
            boolean recoveryEligible
    ) {
        if (!directGuidanceState.isRouteStartApproachActive()) {
            return null;
        }
        boolean freshLocation = NavigationMotionState.isFresh(filtered.getElapsedRealtimeOrTimeMs(), nowMs);
        if (directGuidanceState.isRouteStartApproachReached(match, currentAccuracyMeters)) {
            var entry = directGuidanceState.activeDirectTarget();
            float handoffSpeedMps = directGuidanceState.turnRecovery.speedAtHandoff(
                    entry, filtered, speedMps, likelyStationary, recoveryEligible, nowMs);
            directGuidanceState.clearRouteStartApproach();
            directGuidanceState.turnRecovery.clear();
            geometryState.rememberSegment(match);
            routeHistory.recordProgress(match);
            if (directGuidanceState.activateRouteBeelineIfReached(match, filtered,
                    NavigationRouteGeometryState.resolveDestinationReachedRadiusMeters(trustedAccuracyMeters))) {
                // Continue through the native/synthetic beeline evaluator on this same fix,
                // before an initial road-turn event or display state can escape the handoff.
                return null;
            }
            directGuidanceState.beginRoadEntry(entry, match, filtered, currentAccuracyMeters, nowMs);
            return NavigationRouteEvaluation.keepRoute(
                    freshLocation ? routeStartTurnEvents(filtered, match, handoffSpeedMps,
                            currentAccuracyMeters, nowMs, fastChecksUntilMs, singleInstructionMode)
                            : Collections.emptyList(),
                    DIRECT_GUIDANCE_INTERVAL_MS,
                    freshLocation
            );
        }
        deviationHandler.clearDeviationEvidence();
        return evaluateActiveBeeline(filtered, speedMps, likelyStationary, nowMs);
    }

    private List<NavigationTurnEvent> routeStartTurnEvents(NavigationLocation filtered, PolylineIndex.Match match,
            float speedMps, float accuracyMeters, long nowMs, long fastChecksUntilMs, boolean singleInstructionMode) {
        var route = geometryState.route();
        var index = geometryState.polylineIndex();
        if (!turnState.hasDeferredInitialTurn()) {
            return NavigationInitialTurnEvents.suppressForSingleInstructionMode(turnState.buildInitialTurnEventIfNeeded(
                    route, index, new LatLon(filtered.getLatitude(), filtered.getLongitude()), speedMps, accuracyMeters),
                    singleInstructionMode);
        }
        var progress = turnState.evaluate(route, index, match.alongTrackMeters, match.segmentIndex, speedMps, Float.NaN,
                true, nowMs, fastChecksUntilMs, singleInstructionMode);
        return turnState.resolveDeferredInitialTurn(route, index, match, speedMps, accuracyMeters, progress.turnEvents,
                singleInstructionMode);
    }

    @Nullable
    private NavigationRouteEvaluation evaluateRouteBeelineIfNeeded(
            @NonNull NavigationLocation filtered,
            @NonNull PolylineIndex.Match routeMatch,
            float speedMps,
            boolean likelyStationary,
            float trustedAccuracyMeters,
            long nowMs,
            long fastChecksUntilMs,
            boolean singleInstructionMode,
            boolean recoveryEligible
    ) {
        double reachedRadiusMeters =
                NavigationRouteGeometryState.resolveDestinationReachedRadiusMeters(trustedAccuracyMeters);
        boolean wasActive = directGuidanceState.isRouteBeelineActive();
        directGuidanceState.activateRouteBeelineIfReached(
                routeMatch,
                filtered,
                reachedRadiusMeters
        );
        if (!directGuidanceState.isRouteBeelineActive()) {
            return null;
        }
        PolylineIndex.Match routeBoundary =
                directGuidanceState.activeRouteBeelineProgressMatch();
        if (!wasActive || !routeHistory.hasPendingRerouteFixPath()) {
            Completion immediatelyCompleted = completionPolicy.completeReachable(
                    filtered,
                    reachedRadiusMeters,
                    trustedAccuracyMeters,
                    nowMs
            );
            if (immediatelyCompleted.match != null) {
                rememberCompletedBeelineProgress(immediatelyCompleted.match, nowMs);
                routeHistory.skipDirectLegs(
                        NavigationBeelineCompletionPolicy.travelledMatch(routeMatch, routeBoundary),
                        immediatelyCompleted.match
                );
                startFollowingDirectLegFromCurrentFix(filtered);
                deviationHandler.clearDeviationEvidence();
                return evaluateAfterCompletedBeeline(
                        immediatelyCompleted,
                        filtered,
                        speedMps,
                        likelyStationary,
                        trustedAccuracyMeters,
                        nowMs,
                        fastChecksUntilMs,
                        singleInstructionMode,
                        recoveryEligible
                );
            }
        }
        if (NavigationBeelineCompletionPolicy.shouldHoldUntravelled(
                directGuidanceState, routeHistory, filtered, reachedRadiusMeters)) {
            return NavigationRouteEvaluation.keepRoute(Collections.emptyList(), DIRECT_GUIDANCE_INTERVAL_MS,
                    NavigationMotionState.isFresh(filtered.getElapsedRealtimeOrTimeMs(), nowMs));
        }
        routeHistory.startDirectLeg(
                filtered,
                routeBoundary,
                directGuidanceState.activeRouteBeelineTargetMatch(),
                reachedRadiusMeters
        );
        Completion completed = completionPolicy.completeReachable(
                filtered,
                reachedRadiusMeters,
                trustedAccuracyMeters,
                nowMs
        );
        deviationHandler.clearDeviationEvidence();
        if (completed.match == null) {
            return evaluateActiveBeeline(filtered, speedMps, likelyStationary, nowMs);
        }
        rememberCompletedBeeline(completed.match, nowMs);
        startFollowingDirectLeg(filtered, reachedRadiusMeters);
        return evaluateAfterCompletedBeeline(
                completed,
                filtered,
                speedMps,
                likelyStationary,
                trustedAccuracyMeters,
                nowMs,
                fastChecksUntilMs,
                singleInstructionMode,
                recoveryEligible
        );
    }

    @NonNull
    private NavigationRouteEvaluation evaluateActiveBeeline(
            @NonNull NavigationLocation filtered,
            float speedMps,
            boolean likelyStationary,
            long nowMs
    ) {
        LatLon target = directGuidanceState.activeDirectTarget();
        boolean requestRecovery = directGuidanceState.recovery.shouldRequest(
                target,
                filtered,
                likelyStationary,
                nowMs
        );
        if (target == null) {
            return NavigationRouteEvaluation.beelineRecovery(
                    requestRecovery,
                    Collections.emptyList()
            );
        }
        double distanceMeters = RouteStartApproach.distanceMeters(
                new LatLon(filtered.getLatitude(), filtered.getLongitude()),
                target
        );
        if (!directGuidanceState.notifications.shouldNotify(target, distanceMeters, nowMs)) {
            return NavigationRouteEvaluation.beelineRecovery(
                    requestRecovery,
                    Collections.emptyList()
            );
        }
        double timeSeconds = NavigationMotionState.isFresh(filtered.getElapsedRealtimeOrTimeMs(), nowMs)
                ? RouteStartApproach.estimateApproachTimeSeconds(
                distanceMeters,
                speedMps,
                likelyStationary
        ) : Double.NaN;
        NavigationTurnEvent event = NavigationTurnEvent.beeline(distanceMeters, timeSeconds);
        return NavigationRouteEvaluation.beelineRecovery(
                requestRecovery,
                Collections.singletonList(event)
        );
    }

    private void startFollowingDirectLegFromCurrentFix(
            @NonNull NavigationLocation filtered
    ) {
        PolylineIndex.Match target = directGuidanceState.activeRouteBeelineTargetMatch();
        if (target != null) {
            routeHistory.startDirectLegFromCurrentFix(filtered, target);
        }
    }

    private void startFollowingDirectLeg(
            @NonNull NavigationLocation filtered,
            double reachedRadiusMeters
    ) {
        PolylineIndex.Match progress = directGuidanceState.activeRouteBeelineProgressMatch();
        PolylineIndex.Match target = directGuidanceState.activeRouteBeelineTargetMatch();
        if (progress != null && target != null) {
            routeHistory.startDirectLeg(filtered, progress, target, reachedRadiusMeters);
        }
    }

    @NonNull
    private NavigationRouteEvaluation evaluateAfterCompletedBeeline(
            @NonNull Completion completed,
            @NonNull NavigationLocation filtered,
            float speedMps,
            boolean likelyStationary,
            float trustedAccuracyMeters,
            long nowMs,
            long fastChecksUntilMs,
            boolean singleInstructionMode,
            boolean recoveryEligible
    ) {
        var target = geometryState.route().track.get(completed.match.segmentIndex);
        directGuidanceState.beginRoadEntry(target, completed.match, filtered, trustedAccuracyMeters, nowMs);
        float handoffSpeedMps = directGuidanceState.turnRecovery.speedAtHandoff(target, filtered, speedMps,
                likelyStationary, recoveryEligible, nowMs);
        directGuidanceState.turnRecovery.clear();
        NavigationRouteEvaluation arrival = completionPolicy.arrivalEvaluation(
                completed, filtered, trustedAccuracyMeters, nowMs, geometryState.route());
        if (arrival != null) {
            return arrival;
        }
        return keepCurrentRouteAfterCompletedBeeline(
                filtered,
                completed.match,
                handoffSpeedMps,
                trustedAccuracyMeters,
                nowMs,
                fastChecksUntilMs,
                singleInstructionMode,
                true
        );
    }

    @Nullable
    NavigationRouteEvaluation continueRoadEntry(NavigationLocation filtered, NavigationLocation entryFix,
            float speed, float accuracy, @Nullable Double course, long nowMs, long fastUntil, boolean singleInstruction) {
        var boundary = directGuidanceState.roadEntry.approachBoundary(entryFix, accuracy, course, nowMs);
        if (boundary == null) {
            return null;
        }
        deviationHandler.clearDeviationEvidence();
        progressTracker.etaHistory().reset();
        return keepCurrentRouteAfterCompletedBeeline(filtered, boundary, speed, accuracy, nowMs, fastUntil,
                singleInstruction, false);
    }

    private void rememberCompletedBeeline(@NonNull PolylineIndex.Match completedMatch, long nowMs) {
        rememberCompletedBeelineProgress(completedMatch, nowMs);
        routeHistory.recordProgress(completedMatch);
    }

    private void rememberCompletedBeelineProgress(
            @NonNull PolylineIndex.Match completedMatch,
            long nowMs
    ) {
        geometryState.rememberSegment(completedMatch);
        progressTracker.rememberAlongTrackSample(completedMatch.alongTrackMeters, nowMs);
    }

    @NonNull
    private NavigationRouteEvaluation keepCurrentRouteAfterCompletedBeeline(
            @NonNull NavigationLocation filtered,
            @NonNull PolylineIndex.Match match,
            float speedMps,
            float accuracyMeters,
            long nowMs,
            long fastChecksUntilMs,
            boolean singleInstructionMode,
            boolean onRoad
    ) {
        boolean trustworthyProgress = directGuidanceState.guidesRoadOn(filtered, nowMs);
        var route = geometryState.route();
        var index = geometryState.polylineIndex();
        NavigationTurnState.Progress progress = turnState.evaluate(
                route,
                index,
                match.alongTrackMeters,
                match.segmentIndex,
                speedMps,
                Float.NaN,
                trustworthyProgress,
                nowMs,
                fastChecksUntilMs,
                singleInstructionMode
        );
        var turnEvents = trustworthyProgress
                ? turnState.resolveDeferredInitialTurn(route, index, match, speedMps, accuracyMeters,
                        progress.turnEvents, singleInstructionMode)
                : progress.turnEvents;
        return NavigationRouteEvaluation.keepRoute(
                turnEvents,
                progress.suggestedUpdateIntervalMs,
                trustworthyProgress && onRoad
        );
    }
}
