package vibro.navigator.nav.session;

/** Settled trip timeline and the distance and duration paired for the moving average. */
final class NavigationTripMotionTotals {
    private long settledThroughMs;
    private double distanceMeters;
    private double movingAverageDistanceMeters;
    private long trackedMs;
    private long movingAverageMs;
    private long stationaryMs;
    private long pausedMs;

    void reset(long startMs) {
        settledThroughMs = startMs;
        distanceMeters = 0;
        movingAverageDistanceMeters = 0;
        trackedMs = 0;
        movingAverageMs = 0;
        stationaryMs = 0;
        pausedMs = 0;
    }

    void addDetour(NavigationTripMotionTotals detour) {
        settledThroughMs = Math.max(settledThroughMs, detour.settledThroughMs);
        distanceMeters += detour.distanceMeters;
        movingAverageDistanceMeters += detour.movingAverageDistanceMeters;
        trackedMs += detour.trackedMs;
        movingAverageMs += detour.movingAverageMs;
        stationaryMs += detour.stationaryMs;
    }

    void creditMeasuredInterval(boolean stopped, long startMs, long endMs, double distance) {
        long creditedMs = creditTime(stopped, startMs, endMs);
        if (!stopped && distance > 0) {
            creditMeasuredTravel(distance, creditedMs, endMs - startMs);
        }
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
        long intervalMs = advance(startMs, endMs);
        trackedMs += intervalMs;
        if (stopped) {
            stationaryMs += intervalMs;
        }
        return intervalMs;
    }

    void creditPause(long startMs, long endMs) {
        pausedMs += advance(startMs, endMs);
    }

    private long advance(long startMs, long endMs) {
        long intervalMs = unsettledDurationMs(startMs, endMs);
        settledThroughMs = Math.max(settledThroughMs, endMs);
        return intervalMs;
    }

    long unsettledDurationMs(long startMs, long endMs) {
        return Math.max(0L, endMs - Math.max(startMs, settledThroughMs));
    }

    long settledThroughMs() { return settledThroughMs; }
    double distanceMeters() { return distanceMeters; }
    double movingAverageDistanceMeters() { return movingAverageDistanceMeters; }
    long movingMs() { return trackedMs - stationaryMs; }
    long stationaryMs() { return stationaryMs; }
    long pausedMs() { return pausedMs; }
    long timeExcludedFromMovingAverageMs() { return movingMs() - movingAverageMs; }
}
