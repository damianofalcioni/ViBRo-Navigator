package vibro.navigator.nav.guidance;

import androidx.annotation.Nullable;

import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.route.RouteStartApproach;

/** Heuristic approach margin, not a confidence guarantee from a provider's 68% radius. */
public final class NavigationAcquisitionQuality {
    private static final float MAX_STOPPED_SPEED_WITH_UNCERTAINTY_MPS = 0.35f;
    private static final double WAYPOINT_APPROACH_SECONDS = 5.0;

    private NavigationAcquisitionQuality() { }

    public static long limit(long suggestedMs, double distanceMeters, float speedMps,
            NavigationLocation location, long nowMs) {
        if (suggestedMs <= 3_000L || location == null) {
            return suggestedMs;
        }
        if (!hasUsableAccuracy(location)) {
            return 3_000L;
        }
        double earliestSeconds = earliestApproachSeconds(distanceMeters, speedMps, location, nowMs);
        long capMs = earliestSeconds <= 30 ? 3_000L : (long) (earliestSeconds * 250);
        return Math.min(suggestedMs, floorBucket(capMs));
    }

    static double earliestApproachSeconds(double distanceMeters, float speedMps,
            @Nullable NavigationLocation location, long nowMs) {
        if (location == null) {
            return Double.POSITIVE_INFINITY;
        }
        long ageMs = Math.max(0, nowMs - location.getElapsedRealtimeOrTimeMs());
        double speed = Math.max(Float.isFinite(speedMps) ? Math.max(1.5, speedMps) : 1.5,
                trustworthyNativeSpeedMps(location));
        double accuracyMargin = hasUsableAccuracy(location) ? 2 * location.getAccuracy() : 0;
        return Math.max(0, distanceMeters - accuracyMargin - speed * ageMs / 1_000.0) / speed;
    }

    static boolean approachingIntermediateStop(NavigationGuidanceHintSequence sequence, double alongTrackMeters,
            ApproachTime earliestApproach) {
        // Begin verification even if a bend immediately before the waypoint is still current.
        for (int i = sequence.nextIndex(); i < sequence.hints().size(); i++) {
            int command = sequence.hints().get(i).command;
            double distance = sequence.hintAlongTrackMeters().get(i) - alongTrackMeters;
            if (command == RouteStartApproach.BEELINE_COMMAND
                    || earliestApproach.secondsTo(distance) > WAYPOINT_APPROACH_SECONDS) {
                return false;
            }
            if (command == NavigationArrivalTurnEvents.INTERMEDIATE_ARRIVAL_COMMAND) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasUsableAccuracy(NavigationLocation location) {
        return location.hasAccuracy() && Float.isFinite(location.getAccuracy()) && location.getAccuracy() >= 0;
    }

    public static float trustworthyNativeSpeedMps(NavigationLocation location) {
        if (!location.hasSpeed() || !location.hasSpeedAccuracy()) {
            return 0;
        }
        float speed = location.getSpeed();
        float uncertainty = location.getSpeedAccuracyMetersPerSecond();
        return Float.isFinite(speed) && Float.isFinite(uncertainty)
                && uncertainty >= 0 && speed > 2.0 * uncertainty ? speed : 0;
    }

    static boolean hasReliableStoppedSpeed(NavigationLocation location) {
        float speed = location.getSpeed();
        float uncertainty = location.getSpeedAccuracyMetersPerSecond();
        return location.hasSpeed() && location.hasSpeedAccuracy() && speed >= 0 && uncertainty >= 0
                && speed + uncertainty <= MAX_STOPPED_SPEED_WITH_UNCERTAINTY_MPS
                && trustworthyNativeSpeedMps(location) == 0f;
    }

    @FunctionalInterface
    interface ApproachTime {
        double secondsTo(double distanceMeters);
    }

    private static long floorBucket(long maximumMs) {
        long result = 3_000L;
        for (long bucket : new long[] {5_000L, 8_000L, 12_000L, 20_000L, 30_000L, 60_000L}) {
            if (bucket <= maximumMs) {
                result = bucket;
            }
        }
        return result;
    }
}
