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
    private static final double MAX_POSITION_PACE_RATIO = 1.5;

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
            settle(pending.start, pending.end, pending.supportedDistance, pending.expectedTravel, pending.prefixEndMs);
            pending = null;
        }
    }

    long pendingMovingMs() {
        if (pending == null) {
            return 0L;
        }
        long endMs = supportsContinuousMovement(pending.supportedDistance, pending.expectedTravel)
                ? pending.end.getElapsedRealtimeMs() : pending.prefixEndMs;
        return totals.unsettledDurationMs(pending.start.getElapsedRealtimeMs(), endMs);
    }

    boolean completeWithOrdinaryFix(NavigationLocation previous, NavigationLocation current) {
        if (pending == null || !NavigationScheduledTripInterval.hasChronologicalMeasurements(previous, current)) {
            return false;
        }
        double distance = previous.distanceTo(current);
        if (confirmFasterPositionPace(previous, current, distance)) {
            return false; // The ordinary interval is still settled by its caller.
        }
        double expectedTravel = NavigationScheduledTripInterval.expectedTravelMeters(previous, current);
        return isPlausibleWalking(previous, current, expectedTravel, distance)
                && joinPending(current, expectedTravel, distance);
    }

    void record(NavigationLocation previous, NavigationLocation current, float priorPositionSpeedMps,
            long prefixEndMs) {
        double distance = previous.distanceTo(current);
        if (confirmFasterPositionPace(previous, current, distance)) {
            settle(previous, current, distance, 0, prefixEndMs);
            return;
        }
        double expectedTravel = NavigationScheduledTripInterval.expectedTravelMeters(previous, current);
        boolean plausibleWalking = isPlausibleWalking(previous, current, expectedTravel, distance);
        if (plausibleWalking && joinPending(current, expectedTravel, distance)) {
            return;
        }
        finish();
        double supportedDistance = NavigationScheduledTripInterval.supportedDistance(
                previous, current, distance, priorPositionSpeedMps);
        boolean nearUncertainty = plausibleWalking && expectedTravel <= WALKING_UNCERTAINTY_FACTOR
                * NavigationScheduledTripInterval.positionUncertainty(previous, current);
        boolean needsPositionCorroboration = supportedDistance == 0
                && NavigationScheduledTripInterval.supportsSpeedlessWalkingLeg(previous, current, distance);
        if (nearUncertainty || needsPositionCorroboration) {
            pending = new WalkingInterval(previous, new NavigationLocation(current), distance, supportedDistance,
                    expectedTravel, prefixEndMs, needsPositionCorroboration);
            return;
        }
        settle(previous, current, supportedDistance, expectedTravel, prefixEndMs);
    }

    private boolean joinPending(NavigationLocation current, double expectedTravel, double distance) {
        if (pending == null || pending.needsPositionCorroboration) {
            return false;
        }
        double net = pending.start.distanceTo(current);
        double combinedTravel = pending.expectedTravel + expectedTravel;
        double uncertainty = NavigationScheduledTripInterval.positionUncertainty(pending.start, current);
        if (!confirmsWalking(net, combinedTravel, pending.distance + distance, uncertainty)) {
            return false;
        }
        totals.creditMeasuredInterval(false, pending.start.getElapsedRealtimeMs(), current.getElapsedRealtimeMs(), net);
        pending = null;
        return true;
    }

    private boolean confirmFasterPositionPace(NavigationLocation previous, NavigationLocation current, double distance) {
        if (pending == null || !pending.needsPositionCorroboration
                || !NavigationScheduledTripInterval.supportsSpeedlessWalkingLeg(previous, current, distance)) {
            return false;
        }
        long lastLegMs = current.getElapsedRealtimeMs() - previous.getElapsedRealtimeMs();
        long firstLegMs = previous.getElapsedRealtimeMs() - pending.start.getElapsedRealtimeMs();
        double paceRatio = distance * firstLegMs / (pending.distance * lastLegMs);
        double net = pending.start.distanceTo(current);
        if (paceRatio < 1 / MAX_POSITION_PACE_RATIO || paceRatio > MAX_POSITION_PACE_RATIO
                || net < MIN_WALKING_DIRECTNESS * (pending.distance + distance)) {
            return false;
        }
        // The extra fix confirms both displacements. Without speed evidence it still cannot rule out a stop.
        settle(pending.start, pending.end, pending.distance, 0, pending.prefixEndMs);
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
            long prefixEndMs) {
        long startMs = previous.getElapsedRealtimeMs();
        if (supportsContinuousMovement(distance, expectedTravel)) {
            totals.creditMeasuredInterval(false, startMs, current.getElapsedRealtimeMs(), distance);
        } else {
            totals.creditTime(false, startMs, prefixEndMs);
            totals.creditDistance(distance);
        }
    }

    private record WalkingInterval(NavigationLocation start, NavigationLocation end, double distance,
            double supportedDistance, double expectedTravel, long prefixEndMs, boolean needsPositionCorroboration) { }
}
