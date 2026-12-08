package vibro.navigator.nav.session;

import androidx.annotation.Nullable;

import vibro.navigator.nav.guidance.NavigationRouteDeviationHandler.PositionVerification;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;

/** Holds short trip intervals while routed guidance verifies an off-route position. */
final class NavigationTripDetourStats {
    enum FixUse { UNVERIFIED, ANCHOR, CONNECT }

    private final NavigationTripMotionStats trip;
    private final NavigationTripDetourEvidence evidence = new NavigationTripDetourEvidence();
    @Nullable private NavigationTripMotionStats provisional;
    private boolean corroboratedTravel;

    NavigationTripDetourStats(NavigationTripMotionStats trip) {
        this.trip = trip;
    }

    void reset() {
        provisional = null;
        corroboratedTravel = false;
        evidence.reset();
    }

    FixUse record(NavigationLocation location, long nowMs, boolean stationary, boolean newSegment,
            boolean motionKnown, PositionVerification verification) {
        if (newSegment) {
            reset();
        }
        return switch (verification) {
            case NONE -> finish(FixUse.CONNECT);
            case STARTED -> startVerification(location, nowMs, stationary, motionKnown);
            case PENDING -> recordPending(location, nowMs, stationary, motionKnown);
            case CONFIRMED_OFF_ROUTE -> confirmOffRoute(location, nowMs, stationary, motionKnown);
            case RETURNED_TO_ROUTE -> returnToRoute(location, nowMs, stationary, motionKnown);
        };
    }

    private FixUse startVerification(NavigationLocation location, long nowMs, boolean stationary, boolean motionKnown) {
        reset();
        provisional = new NavigationTripMotionStats();
        return recordPending(location, nowMs, stationary, motionKnown);
    }

    private FixUse recordPending(NavigationLocation location, long nowMs, boolean stationary, boolean motionKnown) {
        if (corroboratedTravel) {
            return corroboratedFixUse(location);
        }
        if (provisional == null) {
            return FixUse.UNVERIFIED;
        }
        boolean corroborates = recordMovement(location, nowMs, motionKnown && !stationary);
        buffer(location, nowMs, stationary, motionKnown);
        if (!corroborates) {
            return FixUse.UNVERIFIED;
        }
        return commitDetour();
    }

    private FixUse confirmOffRoute(NavigationLocation location, long nowMs, boolean stationary, boolean motionKnown) {
        if (corroboratedTravel) {
            return corroboratedFixUse(location);
        }
        if (provisional != null) {
            buffer(location, nowMs, stationary, motionKnown);
        }
        return commitDetour();
    }

    private FixUse returnToRoute(NavigationLocation location, long nowMs, boolean stationary, boolean motionKnown) {
        if (corroboratedTravel) {
            return finish(corroboratedFixUse(location));
        }
        if (provisional != null && confirmsReturn(location, nowMs, motionKnown && !stationary)) {
            buffer(location, nowMs, stationary, motionKnown);
            commitDetour();
        }
        return finish(FixUse.ANCHOR);
    }

    private FixUse commitDetour() {
        if (provisional != null) {
            trip.creditDetour(provisional);
        }
        provisional = null;
        corroboratedTravel = true;
        return FixUse.ANCHOR;
    }

    private boolean confirmsReturn(NavigationLocation location, long nowMs, boolean moving) {
        long measuredMs = location.getElapsedRealtimeMs();
        if (!NavigationMotionState.isFresh(measuredMs, nowMs) || !canConnectMovement(measuredMs)) {
            return false;
        }
        NavigationLocation previous = provisional.lastFix();
        // Position can corroborate an earlier leg even if the return slows down or stops.
        return evidence.confirmsReturnByPosition(previous, location)
                || (moving && evidence.record(previous, location, true));
    }

    private FixUse corroboratedFixUse(NavigationLocation location) {
        return fitsPositionChange(trip.lastFix(), location) ? FixUse.CONNECT : FixUse.ANCHOR;
    }

    private FixUse finish(FixUse use) {
        reset();
        return use;
    }

    private void buffer(NavigationLocation location, long nowMs, boolean stationary, boolean motionKnown) {
        // Provisional intervals cannot claim hardware sleep or bridge a sparse gap.
        boolean newSegment = !fitsPositionChange(provisional.lastFix(), location);
        provisional.record(location, nowMs, stationary, newSegment, -1L, motionKnown, 0L, Float.NaN);
    }

    private boolean recordMovement(NavigationLocation location, long nowMs, boolean moving) {
        if (!moving || !NavigationMotionState.isFresh(location.getElapsedRealtimeMs(), nowMs)) {
            evidence.breakMovement();
            return false;
        }
        boolean contiguous = canConnectMovement(location.getElapsedRealtimeMs());
        if (!contiguous) {
            evidence.breakMovement();
        }
        return evidence.record(contiguous ? provisional.lastFix() : null, location, false);
    }

    private boolean canConnectMovement(long measuredMs) {
        return provisional.motion().isMoving() && measuredMs <= provisional.expiresAtMs();
    }

    private static boolean fitsPositionChange(@Nullable NavigationLocation previous, NavigationLocation location) {
        return previous == null || NavigationScheduledTripInterval.fitsEndpointSpeeds(previous, location,
                previous.distanceTo(location) - previous.getProviderAccuracy() - location.getProviderAccuracy());
    }
}
