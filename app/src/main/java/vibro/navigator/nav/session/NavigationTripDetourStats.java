package vibro.navigator.nav.session;

import androidx.annotation.Nullable;

import vibro.navigator.nav.guidance.NavigationRouteDeviationHandler.PositionVerification;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;
import vibro.navigator.nav.location.NavigationMovementEvidence;

/** Holds short trip intervals while routed guidance verifies an off-route position. */
final class NavigationTripDetourStats {
    private final NavigationTripMotionStats trip;
    private final NavigationMovementEvidence movement = new NavigationMovementEvidence();
    @Nullable private NavigationTripMotionStats provisional;
    private boolean corroboratedTravel;
    private boolean pendingConnectorsFitSpeed = true;

    NavigationTripDetourStats(NavigationTripMotionStats trip) {
        this.trip = trip;
    }

    void reset() {
        provisional = null;
        corroboratedTravel = false;
        pendingConnectorsFitSpeed = true;
        movement.reset();
    }

    /** Returns whether the current fix can anchor the main trip history. */
    boolean record(NavigationLocation location, long nowMs, boolean stationary, boolean newSegment,
            boolean motionKnown, PositionVerification verification) {
        updateWindow(newSegment, verification);
        return switch (verification) {
            case NONE -> true;
            case STARTED, PENDING -> {
                recordPending(location, nowMs, stationary, motionKnown);
                yield false;
            }
            case CONFIRMED_OFF_ROUTE -> settle(location, nowMs, stationary, motionKnown, false);
            case RETURNED_TO_ROUTE -> settleReturn(location, nowMs, stationary, motionKnown);
        };
    }

    private void updateWindow(boolean newSegment, PositionVerification verification) {
        if (newSegment || verification == PositionVerification.STARTED || verification == PositionVerification.NONE) {
            reset();
        }
        if (verification == PositionVerification.STARTED) {
            provisional = new NavigationTripMotionStats();
        }
    }

    private void recordPending(NavigationLocation location, long nowMs, boolean stationary, boolean motionKnown) {
        if (provisional == null) {
            return;
        }
        var previous = provisional.lastFix();
        if (previous != null) {
            pendingConnectorsFitSpeed &= NavigationScheduledTripInterval.supportsDetourConnector(previous, location);
        }
        // Provisional intervals never bridge an expired fix or claim the explicit hardware sleep.
        provisional.record(location, nowMs, stationary, false, -1L, motionKnown, 0L);
        recordOffRouteMovement(location, nowMs, motionKnown && !stationary);
    }

    private boolean settleReturn(NavigationLocation location, long nowMs, boolean stationary, boolean motionKnown) {
        corroborateWithReturn(location, nowMs, motionKnown && !stationary);
        if (provisional == null || !corroboratedTravel) {
            reset();
            // The on-route fix can start a new interval even when the detour is discarded.
            return true;
        }
        var previous = provisional.lastFix();
        return settle(location, nowMs, stationary, motionKnown,
                previous != null && !NavigationScheduledTripInterval.fitsEndpointSpeeds(previous, location,
                        previous.distanceTo(location) - previous.getProviderAccuracy() - location.getProviderAccuracy()));
    }

    private void corroborateWithReturn(NavigationLocation location, long nowMs, boolean moving) {
        if (provisional == null || corroboratedTravel || !pendingConnectorsFitSpeed) {
            return;
        }
        var previous = provisional.lastFix();
        if (previous != null && nowMs <= provisional.expiresAtMs()
                && NavigationScheduledTripInterval.supportsDetourConnector(previous, location)) {
            // Count the rejoin as the third observation when both connectors agree with measured travel.
            recordOffRouteMovement(location, nowMs, moving);
        }
    }

    private boolean settle(NavigationLocation location, long nowMs, boolean stationary, boolean motionKnown,
            boolean newSegment) {
        if (provisional != null) {
            provisional.record(location, nowMs, stationary, newSegment, -1L, motionKnown, 0L);
            trip.creditDetour(provisional);
        }
        reset();
        return true;
    }

    private void recordOffRouteMovement(NavigationLocation location, long nowMs, boolean moving) {
        if (corroboratedTravel) {
            return;
        }
        if (moving && NavigationMotionState.isFresh(location.getElapsedRealtimeMs(), nowMs)) {
            corroboratedTravel = movement.record(location);
        } else {
            movement.reset();
        }
    }
}
