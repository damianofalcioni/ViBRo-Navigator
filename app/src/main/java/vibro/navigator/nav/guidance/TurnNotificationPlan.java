package vibro.navigator.nav.guidance;

import androidx.annotation.Nullable;

import vibro.navigator.nav.location.NavigationLocationController;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.VoiceHint;

final class TurnNotificationPlan {
    private static final double MAX_INCOMING_OFFSET_METERS = 3.0;
    private static final double MIN_HANDOFF_NOTICE_METERS = 2.0;
    private static final double PREPARATORY_IMMINENT_THRESHOLD_SECONDS = 20.0;
    private static final double SINGLE_INSTRUCTION_THRESHOLD_SECONDS = 10.0;
    private static final double VERY_IMMINENT_THRESHOLD_SECONDS = 5.0;
    private static final double NORMAL_FIX_SECONDS = NavigationLocationController.DEFAULT_UPDATE_INTERVAL_MS / 1000.0;

    private static final TurnNotificationPlan DEFAULT = new TurnNotificationPlan(
            VERY_IMMINENT_THRESHOLD_SECONDS,
            PREPARATORY_IMMINENT_THRESHOLD_SECONDS
    );
    private static final TurnNotificationPlan SINGLE_INSTRUCTION = new TurnNotificationPlan(
            SINGLE_INSTRUCTION_THRESHOLD_SECONDS,
            Double.NEGATIVE_INFINITY
    );

    private final double closestAlertThresholdSeconds;
    private final double preparatoryAlertThresholdSeconds;

    private TurnNotificationPlan(double closestAlertThresholdSeconds, double preparatoryAlertThresholdSeconds) {
        this.closestAlertThresholdSeconds = closestAlertThresholdSeconds;
        this.preparatoryAlertThresholdSeconds = preparatoryAlertThresholdSeconds;
    }

    static TurnNotificationPlan from(boolean singleInstructionMode) {
        return singleInstructionMode ? SINGLE_INSTRUCTION : DEFAULT;
    }

    boolean isClosestAlertDue(VoiceHint hint, double timeToNextSeconds, double distanceMeters, float liveSpeedMps) {
        return timeToNextSeconds <= closestAlertThresholdSeconds
                || (hint.isRoadManeuver() && canVerifyClosestAlert(timeToNextSeconds)
                        && TurnDistanceReliability.normalFixCouldMissNoticeDistance(distanceMeters, liveSpeedMps,
                                timeToNextSeconds));
    }

    boolean shouldVerifyBeforeNextFix(double timeToNextSeconds, double earliestApproachSeconds) {
        return canVerifyClosestAlert(timeToNextSeconds)
                && earliestApproachSeconds <= NORMAL_FIX_SECONDS + TurnDistanceReliability.MIN_ACTIONABLE_NOTICE_SECONDS;
    }

    private boolean canVerifyClosestAlert(double timeToNextSeconds) {
        return timeToNextSeconds <= closestAlertThresholdSeconds + NORMAL_FIX_SECONDS;
    }

    boolean isPreparatoryAlertDue(double timeToNextSeconds) {
        return timeToNextSeconds <= preparatoryAlertThresholdSeconds;
    }

    /** A confirmed replacement may offer the last usable observation before a new junction. */
    @Nullable
    TurnEventPlanner.TurnSignal buildDueHandoffSignal(NavigationGuidanceHintSequence sequence, GeoJsonRoute route,
            PolylineIndex index, PolylineIndex.Match match, float speedMps, float accuracyMeters,
            boolean notified) {
        var hint = sequence.nextHint();
        if (notified || !matchesIncomingRoad(hint, match)) {
            return null;
        }
        double target = sequence.nextAlongTrackMeters();
        double distance = target - match.alongTrackMeters;
        if (distance <= MIN_HANDOFF_NOTICE_METERS || TurnDistanceReliability.isInitialReliable(distance, accuracyMeters)) {
            return null;
        }
        Double seconds = RouteTimeEstimator.estimateSecondsToAlongTrack(route, index, match.alongTrackMeters,
                match.segmentIndex, target, speedMps);
        return seconds != null && isClosestAlertDue(hint, seconds, distance, speedMps)
                ? TurnEventPlanner.TurnSignal.imminent(hint, distance, seconds) : null;
    }

    private static boolean matchesIncomingRoad(@Nullable VoiceHint hint, PolylineIndex.Match match) {
        return hint != null && hint.isRoadManeuver() && match.segmentIndex < hint.indexInTrack
                && match.distanceToTrackMeters <= MAX_INCOMING_OFFSET_METERS;
    }
}
