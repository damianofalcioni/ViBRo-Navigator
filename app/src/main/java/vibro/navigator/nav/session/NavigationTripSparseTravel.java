package vibro.navigator.nav.session;

import androidx.annotation.Nullable;

import vibro.navigator.nav.location.NavigationLocation;

import static vibro.navigator.nav.session.NavigationScheduledTripInterval.supportsContinuousMovement;

/** Settles scheduled movement and pairs short, noisy walking intervals before measuring their progress. */
final class NavigationTripSparseTravel {
    private static final long WALKING_MAX_INTERVAL_MS = 15_000L;
    private static final double WALKING_UNCERTAINTY_FACTOR = 1.2;
    private static final double MIN_WALKING_LEG_FRACTION = 0.5;
    private static final double MIN_WALKING_DIRECTNESS = 0.9;
    private static final double MAX_WALKING_PROGRESS_FRACTION = 1.2;

    private final NavigationTripMotionTotals totals;
    @Nullable private WalkingInterval pending;

    NavigationTripSparseTravel(NavigationTripMotionTotals totals) {
        this.totals = totals;
    }

    void reset() {
        pending = null;
    }

    void finish() {
        if (pending != null) {
            settle(pending.start, pending.end, pending.supportedDistance, pending.expectedTravel, pending.creditedPrefixMs);
            pending = null;
        }
    }

    boolean completeWithOrdinaryFix(NavigationLocation previous, NavigationLocation current) {
        if (pending == null || !NavigationScheduledTripInterval.hasChronologicalMeasurements(previous, current)) {
            return false;
        }
        double distance = previous.distanceTo(current);
        double expectedTravel = NavigationScheduledTripInterval.expectedTravelMeters(previous, current);
        return isPlausibleWalking(previous, current, expectedTravel, distance)
                && joinPending(current, expectedTravel, distance);
    }

    void record(NavigationLocation previous, NavigationLocation current, float priorPositionSpeedMps,
            long prefixStartMs, long prefixEndMs) {
        double distance = previous.distanceTo(current);
        double expectedTravel = NavigationScheduledTripInterval.expectedTravelMeters(previous, current);
        boolean plausibleWalking = isPlausibleWalking(previous, current, expectedTravel, distance);
        if (plausibleWalking && joinPending(current, expectedTravel, distance)) {
            return;
        }
        finish();
        double supportedDistance = NavigationScheduledTripInterval.supportedDistance(
                previous, current, distance, priorPositionSpeedMps);
        if (plausibleWalking && expectedTravel <= WALKING_UNCERTAINTY_FACTOR
                * NavigationScheduledTripInterval.positionUncertainty(previous, current)) {
            long prefixMs = totals.creditTime(false, prefixStartMs, prefixEndMs);
            pending = new WalkingInterval(previous, new NavigationLocation(current), distance, supportedDistance,
                    expectedTravel, prefixMs);
            return;
        }
        if (!supportsContinuousMovement(supportedDistance, expectedTravel)) {
            totals.creditTime(false, prefixStartMs, prefixEndMs);
        }
        settle(previous, current, supportedDistance, expectedTravel, 0L);
    }

    private boolean joinPending(NavigationLocation current, double expectedTravel, double distance) {
        if (pending == null) {
            return false;
        }
        double net = pending.start.distanceTo(current);
        double combinedTravel = pending.expectedTravel + expectedTravel;
        double uncertainty = NavigationScheduledTripInterval.positionUncertainty(pending.start, current);
        if (!confirmsWalking(net, combinedTravel, pending.distance + distance, uncertainty)) {
            return false;
        }
        totals.creditCorroboratedTravel(pending.start.getElapsedRealtimeMs(), current.getElapsedRealtimeMs(),
                net, pending.creditedPrefixMs);
        pending = null;
        return true;
    }

    private static boolean confirmsWalking(double net, double expectedTravel, double path, double uncertainty) {
        return net > uncertainty
                && net >= MIN_WALKING_DIRECTNESS * path
                && net <= MAX_WALKING_PROGRESS_FRACTION * expectedTravel
                && supportsContinuousMovement(net, expectedTravel);
    }

    private static boolean isPlausibleWalking(NavigationLocation previous, NavigationLocation current,
            double expectedTravel, double distance) {
        return expectedTravel > 0
                && Math.max(previous.getSpeed(), current.getSpeed()) <= NavigationScheduledTripInterval.MAX_WALKING_SPEED_MPS
                && current.getElapsedRealtimeMs() - previous.getElapsedRealtimeMs() <= WALKING_MAX_INTERVAL_MS
                && distance >= expectedTravel * MIN_WALKING_LEG_FRACTION
                && NavigationScheduledTripInterval.fitsEndpointSpeeds(previous, current, distance);
    }

    private void settle(NavigationLocation previous, NavigationLocation current, double distance, double expectedTravel,
            long creditedPrefixMs) {
        if (supportsContinuousMovement(distance, expectedTravel)) {
            totals.creditCorroboratedTravel(previous.getElapsedRealtimeMs(), current.getElapsedRealtimeMs(),
                    distance, creditedPrefixMs);
        } else {
            totals.creditDistance(distance);
        }
    }

    private record WalkingInterval(NavigationLocation start, NavigationLocation end, double distance,
            double supportedDistance, double expectedTravel, long creditedPrefixMs) { }
}
