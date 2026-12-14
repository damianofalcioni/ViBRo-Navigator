package vibro.navigator.nav.guidance;

import vibro.navigator.nav.location.NavigationLocationController;
import vibro.navigator.nav.route.VoiceHint;

final class TurnNotificationPlan {
    private static final double PREPARATORY_IMMINENT_THRESHOLD_SECONDS = 20.0;
    private static final double SINGLE_INSTRUCTION_THRESHOLD_SECONDS = 10.0;
    private static final double VERY_IMMINENT_THRESHOLD_SECONDS = 5.0;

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
        double normalFixSeconds = NavigationLocationController.DEFAULT_UPDATE_INTERVAL_MS / 1000.0;
        return timeToNextSeconds <= closestAlertThresholdSeconds
                || (hint.isRoadManeuver() && timeToNextSeconds <= closestAlertThresholdSeconds + normalFixSeconds
                        && TurnDistanceReliability.normalFixCouldMissNoticeDistance(distanceMeters, liveSpeedMps,
                                timeToNextSeconds));
    }

    boolean isPreparatoryAlertDue(double timeToNextSeconds) {
        return timeToNextSeconds <= preparatoryAlertThresholdSeconds;
    }

}
