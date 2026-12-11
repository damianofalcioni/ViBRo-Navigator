package vibro.navigator.nav.guidance;

import androidx.annotation.Nullable;

import vibro.navigator.nav.guidance.NavigationCloseManeuvers.Travel;
import vibro.navigator.nav.route.VoiceHint;

/** Keeps enough fixes to deliver alerts through a close pair and its immediate follow-up. */
final class NavigationCloseManeuverAcquisition {
    private static final double APPROACH_SECONDS = 8.0;
    private int fastThroughHintIndex = -1;

    void reset() {
        fastThroughHintIndex = -1;
    }

    @Nullable
    String intervalReason(NavigationGuidanceHintSequence sequence, Travel travel, TurnEventPlanner.Progress progress,
            double earliestApproachSeconds) {
        boolean closePair = shouldPollFast(sequence, travel);
        if (NavigationRoundaboutAcquisition.shouldPollFast(travel.route(), travel.index(), travel.along(),
                travel.segment(), travel.motion().speedMps, travel.motion().accelerationMps2)) {
            return "short_roundabout";
        }
        if (closePair) {
            return "close_maneuvers";
        }
        return isApproachingTurnAfterPair(sequence, progress, earliestApproachSeconds) ? "post_pair_approach" : null;
    }

    private boolean shouldPollFast(NavigationGuidanceHintSequence sequence, Travel travel) {
        int next = sequence.nextIndex();
        int last = travel.isClosePair(sequence, next) ? next + 1
                : travel.isClosePair(sequence, next - 1) ? next : -1;
        if (last >= 0 && travel.secondsTo(sequence.hintAlongTrackMeters().get(next)) <= APPROACH_SECONDS) {
            fastThroughHintIndex = Math.max(last, fastThroughHintIndex);
        }
        return next <= fastThroughHintIndex;
    }

    private boolean isApproachingTurnAfterPair(NavigationGuidanceHintSequence sequence,
            TurnEventPlanner.Progress progress, double earliestApproachSeconds) {
        VoiceHint next = sequence.nextHint();
        return fastThroughHintIndex >= 0 && sequence.nextIndex() == fastThroughHintIndex + 1
                && !progress.notified5 && next != null && next.isRoadManeuver()
                && progress.decision.distanceMeters > 0.0
                && (progress.decision.timeSeconds <= APPROACH_SECONDS || earliestApproachSeconds <= APPROACH_SECONDS);
    }
}
