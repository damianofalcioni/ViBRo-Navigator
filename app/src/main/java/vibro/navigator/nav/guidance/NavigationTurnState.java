package vibro.navigator.nav.guidance;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.VoiceHint;
import vibro.navigator.nav.location.NavigationLocation;

import java.util.List;

public final class NavigationTurnState {
    private final NavigationUpdateScheduler updateScheduler = new NavigationUpdateScheduler();
    private final TurnEventPlanner turnEventPlanner = new TurnEventPlanner();
    private final NavigationGuidanceHintSequence guidanceHints = new NavigationGuidanceHintSequence();
    private final NavigationTurnManeuverCueState maneuverCueState = new NavigationTurnManeuverCueState();
    private final NavigationGuidanceDiagnostics diagnostics = new NavigationGuidanceDiagnostics();
    private final NavigationCloseManeuvers closeManeuvers = new NavigationCloseManeuvers();

    private int nextHintIdx;
    private int routeHintCount;
    private boolean notified20;
    private boolean notified5;
    private boolean initialTurnNotificationSent;
    private boolean initialTurnDeferred;
    private boolean destinationReached;
    private int intermediateDestinationReachedTrackIndex = -1;
    private boolean startupIntervalRampPending;

    public void reset() {
        diagnostics.reset();
        guidanceHints.reset();
        nextHintIdx = 0;
        routeHintCount = 0;
        notified20 = false;
        notified5 = false;
        initialTurnNotificationSent = false;
        initialTurnDeferred = false;
        destinationReached = false;
        intermediateDestinationReachedTrackIndex = -1;
        startupIntervalRampPending = false;
        updateScheduler.resetPostManeuverIntervalRamp();
        maneuverCueState.clear();
        closeManeuvers.reset();
    }

    public int getNextHintIdx() {
        return nextHintIdx;
    }

    public void recordLocation(NavigationLocation location, float accuracy, boolean stationary, boolean moving, long nowMs) {
        updateScheduler.recordLocationQuality(location, accuracy);
        closeManeuvers.recordMotion(location, stationary, moving, nowMs);
    }

    public void onGuidancePaused() {
        closeManeuvers.onGuidancePaused();
    }

    public boolean isDestinationReached() {
        return destinationReached;
    }

    public int getIntermediateDestinationReachedTrackIndex() {
        return intermediateDestinationReachedTrackIndex;
    }

    @Nullable
    public VoiceHint maneuverCueHint(boolean showNextManeuverCue, @NonNull PolylineIndex index, double alongTrack) {
        VoiceHint active = maneuverCueState.activeHint();
        return active != null || !showNextManeuverCue ? active : guidanceHints.nextTurnManeuverHint(index, alongTrack);
    }

    @NonNull
    public Progress evaluate(
            @NonNull GeoJsonRoute route,
            @NonNull PolylineIndex polylineIndex,
            double alongTrackMeters,
            int currentSegmentIndex,
            float speedMps,
            long nowMs,
            long fastChecksUntilMs
    ) {
        return evaluate(
                route,
                polylineIndex,
                alongTrackMeters,
                currentSegmentIndex,
                speedMps,
                nowMs,
                fastChecksUntilMs,
                false
        );
    }

    @NonNull
    public Progress evaluate(
            @NonNull GeoJsonRoute route,
            @NonNull PolylineIndex polylineIndex,
            double alongTrackMeters,
            int currentSegmentIndex,
            float speedMps,
            long nowMs,
            long fastChecksUntilMs,
            boolean singleInstructionMode
    ) {
        return evaluate(
                route,
                polylineIndex,
                alongTrackMeters,
                currentSegmentIndex,
                speedMps,
                Float.NaN,
                true,
                nowMs,
                fastChecksUntilMs,
                singleInstructionMode
        );
    }

    @NonNull
    public Progress evaluate(@NonNull GeoJsonRoute route, @NonNull PolylineIndex polylineIndex,
            double alongTrackMeters, int currentSegmentIndex, float speedMps, float accelerationMps2,
            boolean trustworthyProgress, long nowMs, long fastChecksUntilMs, boolean singleInstructionMode) {
        return evaluate(route, polylineIndex, alongTrackMeters, currentSegmentIndex, speedMps, accelerationMps2,
                trustworthyProgress, trustworthyProgress, nowMs, fastChecksUntilMs, singleInstructionMode);
    }

    @NonNull
    public Progress evaluate(
            @NonNull GeoJsonRoute route,
            @NonNull PolylineIndex polylineIndex,
            double alongTrackMeters,
            int currentSegmentIndex,
            float speedMps,
            float accelerationMps2,
            boolean canAdvance,
            boolean canAnnounce,
            long nowMs,
            long fastChecksUntilMs,
            boolean singleInstructionMode
    ) {
        var notificationPlan = TurnNotificationPlan.from(singleInstructionMode);
        var travel = new NavigationCloseManeuvers.Travel(route, polylineIndex, alongTrackMeters, currentSegmentIndex,
                RouteMotionEstimate.withAcceleration(speedMps, accelerationMps2));
        float alertSpeedMps = closeManeuvers.closePairSpeed(guidanceHints, travel, canAnnounce);
        var progress = turnEventPlanner.advance(
                route,
                polylineIndex,
                guidanceHints.hints(),
                guidanceHints.hintAlongTrackMeters(),
                guidanceHints.nextIndex(),
                notified20,
                notified5,
                alongTrackMeters,
                currentSegmentIndex,
                alertSpeedMps,
                accelerationMps2,
                canAdvance,
                canAnnounce,
                notificationPlan
        );
        guidanceHints.advanceTo(progress.nextHintIdx);
        syncNextRouteHintIndex(route);
        progress = closeManeuvers.reconcileProgress(progress, maneuverCueState, singleInstructionMode);
        notified20 = progress.notified20;
        notified5 = progress.notified5;
        if (canAdvance) {
            maneuverCueState.clearIfPassed(polylineIndex, alongTrackMeters);
            clearIntermediateDestinationReachedIfPassed(polylineIndex, alongTrackMeters);
        }
        VoiceHint nextHint = guidanceHints.nextHint();
        long naturalUpdateIntervalMs = updateScheduler.suggestUpdateInterval(
                nowMs,
                fastChecksUntilMs,
                route,
                polylineIndex,
                nextHint,
                guidanceHints.nextAlongTrackMeters(),
                alongTrackMeters,
                currentSegmentIndex,
                speedMps,
                accelerationMps2
        );
        boolean startupIntervalRampTriggered = startupIntervalRampPending
                & fastChecksUntilMs > 0L
                & nowMs > fastChecksUntilMs;
        startupIntervalRampPending = startupIntervalRampPending
                & fastChecksUntilMs > 0L
                & !startupIntervalRampTriggered
                & !progress.advancedPastInstruction;
        boolean restartIntervalRamp = progress.advancedPastInstruction | startupIntervalRampTriggered;
        long suggestedUpdateIntervalMs = updateScheduler.resolveRouteInterval(
                naturalUpdateIntervalMs,
                restartIntervalRamp,
                nowMs,
                closeManeuvers.fastIntervalReason(guidanceHints, route, polylineIndex, alongTrackMeters,
                        currentSegmentIndex, RouteMotionEstimate.withAcceleration(speedMps, accelerationMps2), progress,
                        updateScheduler.earliestApproachSeconds(progress.decision.distanceMeters, speedMps, nowMs),
                        NavigationAcquisitionQuality.approachingIntermediateStop(guidanceHints, alongTrackMeters,
                                distance -> updateScheduler.earliestApproachSeconds(distance, speedMps, nowMs)),
                        notificationPlan)
        );
        var events = closeManeuvers.turnEvents(progress, guidanceHints, route, polylineIndex, alongTrackMeters,
                currentSegmentIndex, alertSpeedMps, canAdvance && canAnnounce, nowMs);
        diagnostics.record(progress.decision, suggestedUpdateIntervalMs, updateScheduler.intervalReason(),
                canAnnounce, events.size(), nowMs);
        return new Progress(events, suggestedUpdateIntervalMs);
    }

    @NonNull
    public List<NavigationTurnEvent> onRouteApplied(
            @NonNull GeoJsonRoute route,
            @NonNull PolylineIndex polylineIndex,
            @NonNull List<LatLon> intermediateStops,
            @Nullable LatLon lastFiltered,
            float speedMps,
            float accuracyMeters
    ) {
        routeHintCount = route.voiceHints.size();
        diagnostics.reset();
        guidanceHints.onRouteApplied(route, polylineIndex, intermediateStops, lastFiltered);
        syncNextRouteHintIndex(route);
        notified20 = false;
        notified5 = false;
        initialTurnNotificationSent = false;
        initialTurnDeferred = false;
        destinationReached = false;
        intermediateDestinationReachedTrackIndex = -1;
        startupIntervalRampPending = true;
        updateScheduler.resetPostManeuverIntervalRamp();
        maneuverCueState.clear();
        closeManeuvers.reset();
        return buildInitialTurnEventIfNeeded(
                route,
                polylineIndex,
                lastFiltered,
                speedMps,
                accuracyMeters
        );
    }

    @NonNull
    public List<NavigationTurnEvent> onDestinationReached(@NonNull GeoJsonRoute route) {
        if (destinationReached || route.track.isEmpty()) {
            return noTurnEvents();
        }
        nextHintIdx = route.voiceHints.size();
        routeHintCount = route.voiceHints.size();
        guidanceHints.advanceToEnd();
        notified20 = false;
        notified5 = false;
        initialTurnNotificationSent = true;
        initialTurnDeferred = false;
        destinationReached = true;
        intermediateDestinationReachedTrackIndex = -1;
        startupIntervalRampPending = false;
        updateScheduler.resetPostManeuverIntervalRamp();
        maneuverCueState.clear();
        closeManeuvers.reset();
        return NavigationTurnManeuverCueState.destinationArrival(route.track.size() - 1);
    }

    @NonNull
    public List<NavigationTurnEvent> onIntermediateDestinationReached(int trackIndex) {
        initialTurnNotificationSent = true;
        initialTurnDeferred = false;
        notified20 = false;
        notified5 = false;
        intermediateDestinationReachedTrackIndex = trackIndex;
        startupIntervalRampPending = false;
        updateScheduler.resetPostManeuverIntervalRamp();
        maneuverCueState.clear();
        closeManeuvers.reset();
        guidanceHints.advancePastIntermediateDestination(trackIndex);
        syncNextRouteHintIndex();
        return NavigationTurnManeuverCueState.intermediateArrival(trackIndex);
    }

    private void clearIntermediateDestinationReachedIfPassed(
            @NonNull PolylineIndex polylineIndex,
            double alongTrackMeters
    ) {
        if (intermediateDestinationReachedTrackIndex < 0) {
            return;
        }
        double reachedDistanceMeters = polylineIndex.distanceAtPointIndex(intermediateDestinationReachedTrackIndex);
        if (alongTrackMeters > reachedDistanceMeters + 5.0) {
            intermediateDestinationReachedTrackIndex = -1;
        }
    }

    @NonNull
    public List<NavigationTurnEvent> buildInitialTurnEventIfNeeded(
            @NonNull GeoJsonRoute route,
            @NonNull PolylineIndex polylineIndex,
            @Nullable LatLon lastFiltered,
            float speedMps,
            float accuracyMeters
    ) {
        PolylineIndex.Match match = lastFiltered == null ? null : polylineIndex.match(lastFiltered, -1);
        if (match == null) {
            return buildInitialTurn(route, polylineIndex, 0.0, -1, speedMps, accuracyMeters);
        }
        return buildInitialTurn(route, polylineIndex, match.alongTrackMeters, match.segmentIndex, speedMps, accuracyMeters);
    }

    /** On a replacement, a fresh position on the incoming road can have just one chance for the due turn. */
    public List<NavigationTurnEvent> announceDueTurnAtRouteHandoff(GeoJsonRoute route, PolylineIndex index,
            PolylineIndex.Match match, float speedMps, float accuracyMeters, boolean singleInstructionMode) {
        var signal = TurnNotificationPlan.from(singleInstructionMode).buildDueHandoffSignal(
                guidanceHints, route, index, match, speedMps, accuracyMeters, notified5);
        if (signal == null) {
            return noTurnEvents();
        }
        notified20 = true;
        notified5 = true;
        maneuverCueState.update(java.util.Collections.singletonList(signal), singleInstructionMode);
        return recordInitialEvents(NavigationTurnSignalEvents.single(signal));
    }

    public void deferInitialTurn() {
        initialTurnDeferred = true;
    }

    public boolean hasDeferredInitialTurn() {
        return initialTurnDeferred;
    }

    public List<NavigationTurnEvent> resolveDeferredInitialTurn(GeoJsonRoute route, PolylineIndex index,
            PolylineIndex.Match match, float speedMps, float accuracyMeters, List<NavigationTurnEvent> progressEvents,
            boolean singleInstructionMode) {
        if (!initialTurnDeferred) {
            return progressEvents;
        }
        if (!progressEvents.isEmpty()) {
            initialTurnNotificationSent = NavigationTurnSignalEvents.containsImminent(progressEvents);
            initialTurnDeferred = !initialTurnNotificationSent;
            return progressEvents;
        }
        return singleInstructionMode ? progressEvents
                : buildInitialTurn(route, index, match.alongTrackMeters, match.segmentIndex, speedMps, accuracyMeters);
    }

    private List<NavigationTurnEvent> buildInitialTurn(GeoJsonRoute route, PolylineIndex polylineIndex,
            double alongTrackMeters, int segmentIndex, float speedMps, float accuracyMeters) {
        var initialSignal = turnEventPlanner.buildInitialSignal(
                route,
                polylineIndex,
                guidanceHints.hints(),
                guidanceHints.hintAlongTrackMeters(),
                guidanceHints.nextIndex(),
                initialTurnNotificationSent,
                alongTrackMeters,
                segmentIndex,
                speedMps,
                accuracyMeters
        );
        return recordInitialEvents(NavigationTurnSignalEvents.single(initialSignal));
    }

    private List<NavigationTurnEvent> recordInitialEvents(List<NavigationTurnEvent> events) {
        if (!events.isEmpty()) {
            initialTurnNotificationSent = true;
            initialTurnDeferred = false;
        }
        return events;
    }

    private void syncNextRouteHintIndex(@NonNull GeoJsonRoute route) {
        nextHintIdx = guidanceHints.nextRouteHintIndex(route.voiceHints.size());
    }

    private void syncNextRouteHintIndex() {
        nextHintIdx = guidanceHints.nextRouteHintIndex(routeHintCount);
    }

    @NonNull
    private static List<NavigationTurnEvent> noTurnEvents() {
        return NavigationTurnSignalEvents.empty();
    }

    public static final class Progress {
        @NonNull
        public final List<NavigationTurnEvent> turnEvents;
        public final long suggestedUpdateIntervalMs;

        private Progress(@NonNull List<NavigationTurnEvent> turnEvents, long suggestedUpdateIntervalMs) {
            this.turnEvents = turnEvents;
            this.suggestedUpdateIntervalMs = suggestedUpdateIntervalMs;
        }
    }
}
