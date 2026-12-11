package vibro.navigator.nav.guidance;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;

/** Allows a second instruction to be heard before two nearby turns exhaust its notice window. */
final class NavigationCloseManeuvers {
    private static final double APPROACH_SECONDS = 8.0;
    private static final double NORMAL_FIX_SECONDS = 3.0;
    private static final double FOLLOW_UP_LEAD_SECONDS = 2.0;
    private static final double FOLLOW_UP_MAX_SECONDS = 5.0;
    private static final long PREVIEW_VALIDITY_MS = (long) (FOLLOW_UP_MAX_SECONDS * 1000);

    @Nullable private Preview preview;
    private int fastThroughHintIndex = -1;

    void reset() {
        preview = null;
        fastThroughHintIndex = -1;
    }

    TurnEventPlanner.Progress reconcileProgress(TurnEventPlanner.Progress progress,
            NavigationTurnManeuverCueState cues) {
        // Keep the offer through a yield so expiry cannot trigger another preview for the same turn.
        if (preview != null && progress.nextHintIdx > preview.hintIndex) {
            preview = null;
        }
        Preview current = previewForCurrentHint(progress);
        var resolved = current == null ? progress : notifyVeryCloseTurn(progress, current.signal);
        cues.update(resolved.signals);
        return resolved;
    }

    private static TurnEventPlanner.Progress notifyVeryCloseTurn(TurnEventPlanner.Progress progress,
            TurnEventPlanner.TurnSignal previewSignal) {
        var decision = progress.decision;
        if (progress.notified5 || decision.reason != NavigationGuidanceDecision.Reason.DISTANCE_UNRELIABLE
                || !(decision.timeSeconds > 0.0 && decision.timeSeconds <= FOLLOW_UP_MAX_SECONDS)) {
            return progress;
        }
        // The preview already cleared the distance gate. Once this is the current turn, post its alert even
        // if passing the first turn left less than the normal minimum notice distance.
        var result = new ArrayList<>(progress.signals);
        result.add(TurnEventPlanner.TurnSignal.imminent(previewSignal.hint, decision.distanceMeters,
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
            double along, int segment, float speed, float acceleration) {
        var travel = new Travel(route, index, along, segment, RouteMotionEstimate.withAcceleration(speed, acceleration));
        boolean closePair = shouldPollFast(sequence, travel);
        if (NavigationRoundaboutAcquisition.shouldPollFast(route, index, along, segment, speed, acceleration)) {
            return "short_roundabout";
        }
        return closePair ? "close_maneuvers" : null;
    }

    private boolean shouldPollFast(NavigationGuidanceHintSequence sequence, Travel travel) {
        int next = sequence.nextIndex();
        int last = isClosePair(sequence, next, travel) ? next + 1
                : isClosePair(sequence, next - 1, travel) ? next : -1;
        if (last >= 0 && travel.secondsTo(sequence.hintAlongTrackMeters().get(next)) <= APPROACH_SECONDS) {
            fastThroughHintIndex = Math.max(last, fastThroughHintIndex);
        }
        return next <= fastThroughHintIndex;
    }

    List<NavigationTurnEvent> turnEvents(TurnEventPlanner.Progress progress,
            NavigationGuidanceHintSequence sequence, GeoJsonRoute route, PolylineIndex index,
            double along, int segment, float speed, boolean trustworthyProgress, long nowMs) {
        Preview current = previewForCurrentHint(progress);
        var events = NavigationTurnSignalEvents.convert(progress.signals,
                current != null && nowMs < current.expiresAtMs ? current.signal.hint : null);
        if (progress.notified5) {
            if (preview != null && progress.nextHintIdx == preview.hintIndex) {
                preview = null;
            }
            if (trustworthyProgress) {
                appendSpokenPreview(events, sequence, new Travel(route, index, along, segment,
                        RouteMotionEstimate.speedOnly(speed)), nowMs);
            }
        }
        return events;
    }

    private void appendSpokenPreview(List<NavigationTurnEvent> events, NavigationGuidanceHintSequence sequence,
            Travel travel, long nowMs) {
        int next = sequence.nextIndex();
        if (preview != null || !isClosePair(sequence, next, travel)
                || travel.secondsTo(sequence.hintAlongTrackMeters().get(next)) > FOLLOW_UP_LEAD_SECONDS) {
            return;
        }
        double target = sequence.hintAlongTrackMeters().get(next + 1);
        double distance = target - travel.along;
        double seconds = travel.secondsTo(target);
        if (seconds > FOLLOW_UP_MAX_SECONDS
                || !TurnDistanceReliability.isImminentReliable(distance, travel.motion.speedMps, seconds)) {
            return;
        }
        var hint = sequence.hints().get(next + 1);
        preview = new Preview(next + 1, TurnEventPlanner.TurnSignal.imminent(hint, distance, seconds),
                nowMs + PREVIEW_VALIDITY_MS);
        events.add(NavigationTurnEvent.imminent(hint, distance, seconds, false,
                NavigationTurnEvent.Delivery.SPEECH_ONLY));
    }

    private static boolean isClosePair(NavigationGuidanceHintSequence sequence, int first, Travel travel) {
        int second = first + 1;
        if (first < 0 || second >= sequence.hints().size()
                || !sequence.hints().get(first).isRoadManeuver() || !sequence.hints().get(second).isRoadManeuver()) {
            return false;
        }
        double start = sequence.hintAlongTrackMeters().get(first);
        double end = sequence.hintAlongTrackMeters().get(second);
        return end > start && travel.secondsBetween(start, end) <= NORMAL_FIX_SECONDS;
    }

    private record Preview(int hintIndex, TurnEventPlanner.TurnSignal signal, long expiresAtMs) {}

    private record Travel(GeoJsonRoute route, PolylineIndex index, double along, int segment, RouteMotionEstimate motion) {
        double secondsTo(double target) {
            if (motion.hasUsableSpeed(RouteTimeEstimator.MIN_LIVE_SPEED_METERS_PER_SECOND)) {
                return Math.max(0.0, target - along) / motion.speedMps;
            }
            return availableSeconds(RouteTimeEstimator.estimateSecondsToAlongTrack(
                    route, index, along, segment, target, motion));
        }

        double secondsBetween(double start, double end) {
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
