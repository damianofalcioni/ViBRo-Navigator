package vibro.navigator.nav.guidance;

import androidx.annotation.Nullable;

import vibro.navigator.nav.guidance.NavigationCloseManeuvers.Travel;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.route.VoiceHint;

/** Keeps enough fixes to cover the actionable alert window. */
final class NavigationCloseManeuverAcquisition {
    private static final double APPROACH_SECONDS = 8.0;
    private final NavigationRoundaboutAcquisition roundabouts = new NavigationRoundaboutAcquisition();
    private final NavigationManeuverStop stop = new NavigationManeuverStop();
    private int fastThroughHintIndex = -1;
    private int verifyingHintIndex = -1;

    void reset() {
        roundabouts.reset();
        resetStop();
        fastThroughHintIndex = -1;
        verifyingHintIndex = -1;
    }

    void resetStop() {
        stop.reset();
    }

    void recordMotion(NavigationLocation location, boolean stationary, boolean moving, long nowMs) {
        stop.record(location, stationary, moving, nowMs);
    }

    @Nullable
    String intervalReason(NavigationGuidanceHintSequence sequence, Travel travel, TurnEventPlanner.Progress progress,
            double earliestApproachSeconds, boolean approachingIntermediateStop, TurnNotificationPlan notificationPlan) {
        if (stop.isSustained()) {
            return null;
        }
        boolean closePair = shouldPollFast(sequence, travel);
        String roundabout = roundabouts.intervalReason(travel.route(), travel.index(),
                travel.along(), travel.segment(), travel.motion());
        if (roundabout != null) {
            return roundabout;
        }
        if (closePair) {
            return "close_maneuvers";
        }
        return targetVerificationReason(sequence, progress, earliestApproachSeconds, approachingIntermediateStop,
                notificationPlan);
    }

    @Nullable
    private String targetVerificationReason(NavigationGuidanceHintSequence sequence, TurnEventPlanner.Progress progress,
            double earliestApproachSeconds, boolean approachingIntermediateStop, TurnNotificationPlan notificationPlan) {
        if (approachingIntermediateStop) {
            return "waypoint_approach";
        }
        if (isApproachingTurnAfterPair(sequence, progress, earliestApproachSeconds)) {
            return "post_pair_approach";
        }
        return verifyClosestAlert(sequence, progress, earliestApproachSeconds, notificationPlan)
                ? "turn_notice_window" : null;
    }

    private boolean verifyClosestAlert(NavigationGuidanceHintSequence sequence, TurnEventPlanner.Progress progress,
            double earliestApproachSeconds, TurnNotificationPlan notificationPlan) {
        VoiceHint next = sequence.nextHint();
        if (progress.notified5 || next == null || !next.isRoadManeuver()) {
            verifyingHintIndex = -1;
            return false;
        }
        // A projection just beyond the turn can still need another fix to confirm passage.
        if (progress.decision.distanceMeters > 0.0
                && notificationPlan.shouldVerifyBeforeNextFix(progress.decision.timeSeconds, earliestApproachSeconds)) {
            verifyingHintIndex = sequence.nextIndex();
        }
        return verifyingHintIndex == sequence.nextIndex();
    }

    private boolean shouldPollFast(NavigationGuidanceHintSequence sequence, Travel travel) {
        int next = sequence.nextIndex();
        int last = travel.needsClosePairAcquisition(sequence, next) ? next + 1
                : travel.needsClosePairAcquisition(sequence, next - 1) ? next : -1;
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
