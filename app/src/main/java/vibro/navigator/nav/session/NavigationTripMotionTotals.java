package vibro.navigator.nav.session;

/** Settled trip motion and the distance and duration paired for the moving average. */
final class NavigationTripMotionTotals {
    private long settledThroughMs;
    private double distanceMeters;
    private double movingAverageDistanceMeters;
    private long movingMs;
    private long movingAverageMs;
    private long stationaryMs;

    void reset(long startMs) {
        settledThroughMs = startMs;
        distanceMeters = 0;
        movingAverageDistanceMeters = 0;
        movingMs = 0;
        movingAverageMs = 0;
        stationaryMs = 0;
    }

    void addDetour(NavigationTripMotionTotals detour) {
        settledThroughMs = Math.max(settledThroughMs, detour.settledThroughMs);
        distanceMeters += detour.distanceMeters;
        movingAverageDistanceMeters += detour.movingAverageDistanceMeters;
        movingMs += detour.movingMs;
        movingAverageMs += detour.movingAverageMs;
        stationaryMs += detour.stationaryMs;
    }

    void creditMeasuredInterval(boolean stopped, long startMs, long endMs, double distance) {
        long creditedMs = creditTime(stopped, startMs, endMs);
        if (!stopped && distance > 0) {
            creditMeasuredTravel(distance, creditedMs, endMs - startMs);
        }
    }

    void creditCorroboratedTravel(long startMs, long endMs, double distance, long creditedPrefixMs) {
        long coveredMs = creditTime(false, startMs, endMs) + creditedPrefixMs;
        creditMeasuredTravel(distance, coveredMs, endMs - startMs);
    }

    private void creditMeasuredTravel(double distance, long coveredMs, long measuredMs) {
        // Clip distance when part of the observation lies outside the credited trip time.
        double creditedDistance = distance * coveredMs / measuredMs;
        distanceMeters += creditedDistance;
        movingAverageDistanceMeters += creditedDistance;
        movingAverageMs += coveredMs;
    }

    void creditDistance(double distance) {
        distanceMeters += distance;
    }

    long creditTime(boolean stopped, long startMs, long endMs) {
        long intervalMs = Math.max(0L, endMs - Math.max(startMs, settledThroughMs));
        settledThroughMs = Math.max(settledThroughMs, endMs);
        if (stopped) {
            stationaryMs += intervalMs;
        } else {
            movingMs += intervalMs;
        }
        return intervalMs;
    }

    double distanceMeters() { return distanceMeters; }
    double movingAverageDistanceMeters() { return movingAverageDistanceMeters; }
    long movingMs() { return movingMs; }
    long stationaryMs() { return stationaryMs; }
    long timeExcludedFromMovingAverageMs() { return movingMs - movingAverageMs; }
}
