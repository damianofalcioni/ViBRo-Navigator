package vibro.navigator.nav.session;

import androidx.annotation.Nullable;

import vibro.navigator.nav.location.NavigationLocation;

import static vibro.navigator.nav.session.NavigationScheduledTripInterval.supportsScheduledMovement;
import static vibro.navigator.nav.session.NavigationTripSparsePositionCheck.MIN_WALKING_DIRECTNESS;
import static vibro.navigator.nav.session.NavigationTripSparsePositionCheck.isPlausibleWalking;

/** Settles scheduled movement and holds uncertain distance for a follow-up measurement. */
final class NavigationTripSparseTravel {
    private static final double MAX_POSITION_PACE_RATIO = 1.5;

    private enum FollowUp { WALKING_SCATTER, FASTER_WALK, FORWARD_OVERSHOOT }

    private final NavigationTripMotionTotals totals;
    private final NavigationTripSparsePositionCheck positionCheck = new NavigationTripSparsePositionCheck();
    @Nullable private PendingInterval pending;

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
        long startMs = pending.start.getElapsedRealtimeMs();
        long measuredEndMs = pending.end.getElapsedRealtimeMs();
        long endMs = supportsScheduledMovement(pending.supportedDistance, pending.expectedTravel, measuredEndMs - startMs)
                ? measuredEndMs : pending.prefixEndMs;
        return totals.unsettledDurationMs(startMs, endMs);
    }

    boolean completeWithOrdinaryFix(NavigationLocation previous, NavigationLocation current) {
        if (pending == null || !NavigationScheduledTripInterval.hasChronologicalMeasurements(previous, current)) {
            return false;
        }
        if (pending.followUp == FollowUp.FORWARD_OVERSHOOT) {
            return positionCheck.confirmsCorrection(pending.start, pending.end, current, pending.expectedTravel)
                    && settlePair(current, pending.start.distanceTo(current));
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
        FollowUp followUp = followUpFor(previous, current, distance, supportedDistance, expectedTravel, plausibleWalking);
        if (followUp != null) {
            pending = new PendingInterval(previous, new NavigationLocation(current), distance, supportedDistance,
                    expectedTravel, prefixEndMs, followUp);
            return;
        }
        settle(previous, current, supportedDistance, expectedTravel, prefixEndMs);
    }

    @Nullable
    private FollowUp followUpFor(NavigationLocation previous, NavigationLocation current, double distance,
            double supportedDistance, double expectedTravel, boolean plausibleWalking) {
        if (plausibleWalking && NavigationTripSparsePositionCheck.shouldPairWalkingInterval(
                previous, current, expectedTravel)) {
            return FollowUp.WALKING_SCATTER;
        }
        if (supportedDistance > 0 && positionCheck.suspectsForwardOvershoot(previous, current, distance, expectedTravel)) {
            return FollowUp.FORWARD_OVERSHOOT;
        }
        return supportedDistance == 0
                && NavigationScheduledTripInterval.supportsSpeedlessWalkingLeg(previous, current, distance)
                ? FollowUp.FASTER_WALK : null;
    }

    private boolean joinPending(NavigationLocation current, double expectedTravel, double distance) {
        if (pending == null || pending.followUp != FollowUp.WALKING_SCATTER) {
            return false;
        }
        double net = pending.start.distanceTo(current);
        double combinedTravel = pending.expectedTravel + expectedTravel;
        if (!positionCheck.confirmsWalking(pending.start, pending.end, current,
                net, combinedTravel, pending.distance + distance)) {
            return false;
        }
        return settlePair(current, net);
    }

    private boolean settlePair(NavigationLocation current, double net) {
        totals.creditMeasuredInterval(false, pending.start.getElapsedRealtimeMs(), current.getElapsedRealtimeMs(), net);
        reset();
        return true;
    }

    private boolean confirmFasterPositionPace(NavigationLocation previous, NavigationLocation current, double distance) {
        if (pending == null || pending.followUp != FollowUp.FASTER_WALK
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

    private void settle(NavigationLocation start, NavigationLocation end, double distance, double expectedTravel,
            long prefixEndMs) {
        long startMs = start.getElapsedRealtimeMs();
        long endMs = end.getElapsedRealtimeMs();
        if (supportsScheduledMovement(distance, expectedTravel, endMs - startMs)) {
            totals.creditMeasuredInterval(false, startMs, endMs, distance);
        } else {
            // Progress made in another interval cannot distinguish GPS drift from a stop here.
            totals.creditTime(false, startMs, prefixEndMs);
            totals.creditDistance(distance);
        }
    }

    private record PendingInterval(NavigationLocation start, NavigationLocation end, double distance,
            double supportedDistance, double expectedTravel, long prefixEndMs, FollowUp followUp) { }
}
