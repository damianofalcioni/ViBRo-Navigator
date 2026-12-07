package vibro.navigator.nav.session;

/** Settled trip motion and the distance and duration paired for the moving average. */
final class NavigationTripMotionTotals {
    private long settledThroughMs;
    private double distanceMeters;
    private double distanceExcludedFromMovingAverageMeters;
    private long movingMs;
    private long timeExcludedFromMovingAverageMs;
    private long stationaryMs;

    void reset(long startMs) {
        settledThroughMs = startMs;
        distanceMeters = 0;
        distanceExcludedFromMovingAverageMeters = 0;
        movingMs = 0;
        timeExcludedFromMovingAverageMs = 0;
        stationaryMs = 0;
    }

    void addDetour(NavigationTripMotionTotals detour) {
        settledThroughMs = Math.max(settledThroughMs, detour.settledThroughMs);
        distanceMeters += detour.distanceMeters;
        distanceExcludedFromMovingAverageMeters += detour.distanceExcludedFromMovingAverageMeters;
        movingMs += detour.movingMs;
        timeExcludedFromMovingAverageMs += detour.timeExcludedFromMovingAverageMs;
        stationaryMs += detour.stationaryMs;
    }

    void creditMeasuredInterval(boolean stopped, long startMs, long endMs, double distance) {
        // Clip both time and distance if part of the measured span was already settled.
        long creditedMs = creditTime(stopped, startMs, endMs);
        distanceMeters += distance * creditedMs / (endMs - startMs);
    }

    void creditDistance(double distance) {
        distanceMeters += distance;
    }

    void excludeFromMovingAverage(double distance, long movingPrefixMs) {
        distanceExcludedFromMovingAverageMeters += distance;
        timeExcludedFromMovingAverageMs += movingPrefixMs;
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
    double movingAverageDistanceMeters() { return distanceMeters - distanceExcludedFromMovingAverageMeters; }
    long movingMs() { return movingMs; }
    long stationaryMs() { return stationaryMs; }
    long timeExcludedFromMovingAverageMs() { return timeExcludedFromMovingAverageMs; }
}
