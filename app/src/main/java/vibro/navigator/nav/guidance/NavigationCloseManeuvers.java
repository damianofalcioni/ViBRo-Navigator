package vibro.navigator.nav.guidance;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationLocationController;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.RoundaboutTraversal;
import vibro.navigator.nav.route.VoiceHint;

/** Allows a second instruction to be heard before two nearby turns exhaust its notice window. */
final class NavigationCloseManeuvers {
    private static final double NORMAL_FIX_SECONDS =
            NavigationLocationController.DEFAULT_UPDATE_INTERVAL_MS / 1000.0;
    private static final double FOLLOW_UP_LEAD_SECONDS = 2.0;
    private static final double FOLLOW_UP_MAX_SECONDS = 5.0;
    private static final double SHORT_ROUNDABOUT_FOLLOW_UP_MAX_SECONDS = 10.0;
    private static final long PREVIEW_VALIDITY_MS = (long) (FOLLOW_UP_MAX_SECONDS * 1000);

    private final NavigationCloseManeuverAcquisition acquisition = new NavigationCloseManeuverAcquisition();
    private final NavigationManeuverCadence cadence = new NavigationManeuverCadence();
    @Nullable private Preview preview;

    void reset() {
        preview = null;
        acquisition.reset();
        cadence.reset();
    }

    void onGuidancePaused() {
        acquisition.resetStop();
        cadence.reset();
        if (preview != null) {
            preview = new Preview(preview.hintIndex, preview.hint, Long.MIN_VALUE, false);
        }
    }

    void recordMotion(NavigationLocation location, boolean stationary, boolean moving, long nowMs) {
        acquisition.recordMotion(location, stationary, moving, nowMs);
        cadence.record(location, moving, nowMs);
    }

    float closePairSpeed(NavigationGuidanceHintSequence sequence, Travel travel, boolean canAnnounce) {
        float speed = travel.motion.speedMps;
        if (!canAnnounce || travel.motion.hasUsableSpeed(RouteTimeEstimator.MIN_LIVE_SPEED_METERS_PER_SECOND)
                || cadence.nativeSpeedMps() <= 0f) {
            return speed;
        }
        var measured = new Travel(travel.route, travel.index, travel.along, travel.segment,
                RouteMotionEstimate.speedOnly(cadence.nativeSpeedMps()));
        int next = sequence.nextIndex();
        // Bootstrap alerts while trusted along-route velocity is still being established after route load.
        return measured.isOrdinaryClosePair(sequence, next) || measured.isOrdinaryClosePair(sequence, next - 1)
                ? cadence.nativeSpeedMps() : speed;
    }

    TurnEventPlanner.Progress reconcileProgress(TurnEventPlanner.Progress progress,
            NavigationTurnManeuverCueState cues, boolean singleInstructionMode) {
        // Keep the offer through a yield so expiry cannot trigger another preview for the same turn.
        if (preview != null && progress.nextHintIdx > preview.hintIndex) {
            preview = null;
        }
        Preview current = previewForCurrentHint(progress);
        var resolved = current == null ? progress : notifyVeryCloseTurn(progress, current.hint);
        cues.update(resolved.signals, singleInstructionMode);
        return resolved;
    }

    private static TurnEventPlanner.Progress notifyVeryCloseTurn(TurnEventPlanner.Progress progress,
            VoiceHint previewedHint) {
        var decision = progress.decision;
        if (progress.notified5 || decision.reason != NavigationGuidanceDecision.Reason.DISTANCE_UNRELIABLE
                || !(decision.timeSeconds > 0.0 && decision.timeSeconds <= FOLLOW_UP_MAX_SECONDS)) {
            return progress;
        }
        // The preview already cleared the distance gate. Once this is the current turn, post its alert even
        // if passing the first turn left less than the normal minimum notice distance.
        var result = new ArrayList<>(progress.signals);
        result.add(TurnEventPlanner.TurnSignal.imminent(previewedHint, decision.distanceMeters,
                decision.timeSeconds));
        return new TurnEventPlanner.Progress(progress.nextHintIdx, true, true, progress.advancedPastInstruction,
                result, decision.withTime(decision.timeSeconds, NavigationGuidanceDecision.Reason.CLOSEST_ALERT));
    }

    @Nullable
    private Preview previewForCurrentHint(TurnEventPlanner.Progress progress) {
        return preview != null && progress.nextHintIdx == preview.hintIndex ? preview : null;
    }

    @Nullable
    String fastIntervalReason(NavigationGuidanceHintSequence sequence, GeoJsonRoute route, PolylineIndex index,
            double along, int segment, RouteMotionEstimate motion, TurnEventPlanner.Progress progress,
            double earliestApproachSeconds, boolean approachingIntermediateStop, TurnNotificationPlan notificationPlan) {
        return acquisition.intervalReason(sequence, new Travel(route, index, along, segment, motion), progress,
                earliestApproachSeconds, approachingIntermediateStop, notificationPlan);
    }

    List<NavigationTurnEvent> turnEvents(TurnEventPlanner.Progress progress,
            NavigationGuidanceHintSequence sequence, GeoJsonRoute route, PolylineIndex index,
            double along, int segment, float speed, boolean trustworthyProgress, long nowMs) {
        Preview current = previewForCurrentHint(progress);
        var events = current != null
                ? NavigationTurnSignalEvents.convert(progress.signals, current.hint,
                        current.delivery(nowMs))
                : NavigationTurnSignalEvents.convert(progress.signals, null, NavigationTurnEvent.Delivery.STANDARD);
        if (progress.notified5) {
            if (preview != null && progress.nextHintIdx == preview.hintIndex) {
                preview = null;
            }
            if (trustworthyProgress) {
                appendFollowUpPreview(events, sequence, new Travel(route, index, along, segment,
                        RouteMotionEstimate.speedOnly(speed)), nowMs);
            }
        }
        return events;
    }

    private void appendFollowUpPreview(List<NavigationTurnEvent> events, NavigationGuidanceHintSequence sequence,
            Travel travel, long nowMs) {
        int next = sequence.nextIndex();
        boolean closePair = travel.isClosePair(sequence, next);
        boolean firstAlertDue = NavigationTurnSignalEvents.containsImminent(events);
        boolean useDeliveredCadence = travel.canPreviewForCadence(sequence, next, firstAlertDue);
        if (preview != null || !(closePair || useDeliveredCadence)) {
            return;
        }
        double firstAlong = sequence.hintAlongTrackMeters().get(next);
        double firstSeconds = travel.secondsTo(firstAlong);
        var first = sequence.hints().get(next);
        boolean afterShortRoundabout = RoundaboutTraversal.isShortTraversal(first, travel.index);
        double target = sequence.hintAlongTrackMeters().get(next + 1);
        double distance = target - travel.along;
        double seconds = travel.secondsTo(target);
        boolean inNormalWindow = closePair && isInPreviewWindow(firstSeconds, seconds, afterShortRoundabout);
        boolean previewDue = inNormalWindow;
        previewDue |= useDeliveredCadence && cadence.separateAlertCouldBeLate(firstSeconds, seconds, firstAlertDue);
        if (!previewDue || !TurnDistanceReliability.isImminentReliable(distance, travel.motion.speedMps, seconds)) {
            return;
        }
        var hint = sequence.hints().get(next + 1);
        // Post one ordered notification even when both maneuvers become due on this fix.
        var firstAlert = NavigationTurnSignalEvents.takeVisualAlert(events, first);
        boolean firstPreviewRecent = firstAlert != null
                && firstAlert.delivery == NavigationTurnEvent.Delivery.ALERT_AFTER_PREVIEW;
        var combined = new NavigationTurnPreview(first, firstAlong - travel.along, firstSeconds, hint, seconds,
                firstAlert != null, firstPreviewRecent);
        // A cadence-only preview is insurance against a missed fix, not a replacement for a later alert.
        boolean conveyedDirection = inNormalWindow && combined.conveysFollowUpDirection();
        preview = new Preview(next + 1, hint, nowMs + PREVIEW_VALIDITY_MS, conveyedDirection);
        events.add(NavigationTurnEvent.preview(combined, distance));
    }

    private static boolean isInPreviewWindow(double firstSeconds, double followUpSeconds, boolean afterShortRoundabout) {
        return afterShortRoundabout
                ? firstSeconds <= FOLLOW_UP_MAX_SECONDS && followUpSeconds <= SHORT_ROUNDABOUT_FOLLOW_UP_MAX_SECONDS
                : firstSeconds <= FOLLOW_UP_LEAD_SECONDS && followUpSeconds <= FOLLOW_UP_MAX_SECONDS;
    }

    private record Preview(int hintIndex, VoiceHint hint, long expiresAtMs, boolean conveyedDirection) {
        NavigationTurnEvent.Delivery delivery(long nowMs) {
            if (nowMs < expiresAtMs) {
                return conveyedDirection ? NavigationTurnEvent.Delivery.SPEECH_AFTER_PREVIEW
                        : NavigationTurnEvent.Delivery.ALERT_AFTER_PREVIEW;
            }
            return NavigationTurnEvent.Delivery.STANDARD;
        }
    }

    record Travel(GeoJsonRoute route, PolylineIndex index, double along, int segment, RouteMotionEstimate motion) {
        boolean isClosePair(NavigationGuidanceHintSequence sequence, int first) {
            return pairWithin(sequence, first, NORMAL_FIX_SECONDS);
        }

        boolean needsClosePairAcquisition(NavigationGuidanceHintSequence sequence, int first) {
            return pairWithin(sequence, first, NORMAL_FIX_SECONDS + TurnDistanceReliability.MIN_ACTIONABLE_NOTICE_SECONDS);
        }

        boolean canPreviewForCadence(NavigationGuidanceHintSequence sequence, int first, boolean firstAlertDue) {
            if (!motion.hasUsableSpeed(RouteTimeEstimator.MIN_LIVE_SPEED_METERS_PER_SECOND)) {
                return false;
            }
            // Widen the insurance window only after the first direction has had its own alert.
            return firstAlertDue ? isOrdinaryClosePair(sequence, first)
                    : isOrdinaryPairWithin(sequence, first, NavigationManeuverCadence.previewHorizonSeconds(NORMAL_FIX_SECONDS));
        }

        boolean isOrdinaryClosePair(NavigationGuidanceHintSequence sequence, int first) {
            return isOrdinaryPairWithin(sequence, first,
                    NORMAL_FIX_SECONDS + TurnDistanceReliability.MIN_ACTIONABLE_NOTICE_SECONDS);
        }

        private boolean isOrdinaryPairWithin(NavigationGuidanceHintSequence sequence, int first, double spacing) {
            return pairWithin(sequence, first, spacing) && !sequence.hints().get(first).isRoundabout()
                    && !sequence.hints().get(first + 1).isRoundabout();
        }

        private boolean pairWithin(NavigationGuidanceHintSequence sequence, int first, double spacingSeconds) {
            int second = first + 1;
            if (first < 0 || second >= sequence.hints().size()
                    || !sequence.hints().get(first).isRoadManeuver() || !sequence.hints().get(second).isRoadManeuver()) {
                return false;
            }
            var firstHint = sequence.hints().get(first);
            // A roundabout occupies a stretch of road. The next turn can be close to the exit
            // even when a provider delivers its last approach fix just before the entry.
            double start = firstHint.roundaboutExitTrackIndex != VoiceHint.UNKNOWN_ROUNDABOUT_EXIT
                    ? index.distanceAtPointIndex(firstHint.roundaboutExitTrackIndex)
                    : sequence.hintAlongTrackMeters().get(first);
            double end = sequence.hintAlongTrackMeters().get(second);
            return end > start && secondsBetween(start, end) <= spacingSeconds;
        }

        double secondsTo(double target) {
            if (motion.hasUsableSpeed(RouteTimeEstimator.MIN_LIVE_SPEED_METERS_PER_SECOND)) {
                return Math.max(0.0, target - along) / motion.speedMps;
            }
            return availableSeconds(RouteTimeEstimator.estimateSecondsToAlongTrack(
                    route, index, along, segment, target, motion));
        }

        private double secondsBetween(double start, double end) {
            if (motion.hasUsableSpeed(RouteTimeEstimator.MIN_LIVE_SPEED_METERS_PER_SECOND)) {
                return (end - start) / motion.speedMps;
            }
            return availableSeconds(RouteTimeEstimator.estimateSecondsBetweenAlongTrack(route, index, start, end));
        }

        private static double availableSeconds(@Nullable Double seconds) {
            return seconds != null ? seconds : Double.POSITIVE_INFINITY;
        }
    }
}
