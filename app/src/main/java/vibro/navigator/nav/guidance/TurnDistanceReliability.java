package vibro.navigator.nav.guidance;

import vibro.navigator.nav.location.NavigationLocationController;

public final class TurnDistanceReliability {
    private static final double MIN_TRUSTED_TURN_DISTANCE_METERS = 5.0;
    private static final double MIN_SLOW_SPEED_TURN_DISTANCE_METERS = 0.75;
    static final double MIN_ACTIONABLE_NOTICE_SECONDS = 2.0;

    private TurnDistanceReliability() {
    }

    static boolean isInitialReliable(double distanceToNextMeters, float accuracyMeters) {
        return distanceToNextMeters > MIN_TRUSTED_TURN_DISTANCE_METERS
                && !isInsideAccuracyRadius(distanceToNextMeters, accuracyMeters);
    }

    public static boolean isInsideAccuracyRadius(double distanceMeters, float accuracyMeters) {
        return !Float.isFinite(accuracyMeters) || accuracyMeters < 0f
                || distanceMeters <= accuracyMeters;
    }

    static boolean isImminentReliable(
            double distanceToNextMeters,
            float speedMps,
            double timeToNextSeconds
    ) {
        return distanceToNextMeters > minimumTrustedImminentDistanceMeters(
                speedMps,
                distanceToNextMeters,
                timeToNextSeconds
        );
    }

    static boolean normalFixCouldMissNoticeDistance(double distanceMeters, float speedMps, double timeSeconds) {
        double noticeFloor = minimumTrustedImminentDistanceMeters(speedMps, distanceMeters, timeSeconds);
        double travelBeforeNextFix = speedMps * (NavigationLocationController.DEFAULT_UPDATE_INTERVAL_MS / 1000.0);
        return distanceMeters > noticeFloor && distanceMeters - travelBeforeNextFix <= noticeFloor;
    }

    private static double minimumTrustedImminentDistanceMeters(
            float speedMps,
            double distanceToNextMeters,
            double timeToNextSeconds
    ) {
        double effectiveSpeedMps = resolveEffectiveSpeedMps(speedMps, distanceToNextMeters, timeToNextSeconds);
        if (effectiveSpeedMps <= 0.0) {
            return MIN_TRUSTED_TURN_DISTANCE_METERS;
        }
        double slowSpeedDistanceMeters = Math.max(
                MIN_SLOW_SPEED_TURN_DISTANCE_METERS,
                effectiveSpeedMps * MIN_ACTIONABLE_NOTICE_SECONDS
        );
        return Math.min(MIN_TRUSTED_TURN_DISTANCE_METERS, slowSpeedDistanceMeters);
    }

    private static double resolveEffectiveSpeedMps(
            float speedMps,
            double distanceToNextMeters,
            double timeToNextSeconds
    ) {
        if (Float.isFinite(speedMps) && speedMps > 0f) {
            return speedMps;
        }
        if (!Double.isFinite(timeToNextSeconds) || timeToNextSeconds <= 0.0) {
            return 0.0;
        }
        return distanceToNextMeters / timeToNextSeconds;
    }
}
