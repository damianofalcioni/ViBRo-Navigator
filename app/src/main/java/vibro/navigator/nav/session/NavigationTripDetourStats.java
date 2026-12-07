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
            case CONFIRMED_OFF_ROUTE, RETURNED_TO_ROUTE -> closeVerification(location, nowMs, stationary,
                    motionKnown, verification == PositionVerification.RETURNED_TO_ROUTE);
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
        boolean corroborates = recordMovement(location, nowMs, motionKnown && !stationary, false);
        buffer(location, nowMs, stationary, motionKnown);
        if (!corroborates) {
            return FixUse.UNVERIFIED;
        }
        // Once corroborated, credit the buffer once and let the main trip keep the live anchor.
        trip.creditDetour(provisional);
        provisional = null;
        corroboratedTravel = true;
        return FixUse.ANCHOR;
    }

    private FixUse closeVerification(NavigationLocation location, long nowMs, boolean stationary,
            boolean motionKnown, boolean returning) {
        if (corroboratedTravel) {
            return finish(corroboratedFixUse(location));
        }
        if (provisional != null && (!returning || recordMovement(location, nowMs, motionKnown && !stationary, true))) {
            buffer(location, nowMs, stationary, motionKnown);
            trip.creditDetour(provisional);
        }
        return finish(FixUse.ANCHOR);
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
        provisional.record(location, nowMs, stationary, newSegment, -1L, motionKnown, 0L);
    }

    private boolean recordMovement(NavigationLocation location, long nowMs, boolean moving, boolean returning) {
        if (!moving || !NavigationMotionState.isFresh(location.getElapsedRealtimeMs(), nowMs)) {
            evidence.breakMovement();
            return false;
        }
        boolean contiguous = provisional.motion().isMoving() && nowMs <= provisional.expiresAtMs();
        if (!contiguous) {
            evidence.breakMovement();
        }
        return evidence.record(contiguous ? provisional.lastFix() : null, location, returning);
    }

    private static boolean fitsPositionChange(@Nullable NavigationLocation previous, NavigationLocation location) {
        return previous == null || NavigationScheduledTripInterval.fitsEndpointSpeeds(previous, location,
                previous.distanceTo(location) - previous.getProviderAccuracy() - location.getProviderAccuracy());
    }
}
