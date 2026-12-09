package vibro.navigator.nav.session;

import androidx.annotation.Nullable;

import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMovementEvidence;

/** Corroborates short detours that can turn before routed guidance settles their position. */
final class NavigationTripDetourEvidence {
    private static final long MIN_LEG_MS = 2_000L;
    private static final long MIN_TURN_SPAN_MS = 6_000L;

    private final NavigationMovementEvidence movement = new NavigationMovementEvidence();
    private final NavigationTripRejoinEvidence rejoin = new NavigationTripRejoinEvidence();
    @Nullable private NavigationLocation firstLegStart;
    private boolean connectorsFitSpeed = true;

    void reset() {
        breakMovement();
        connectorsFitSpeed = true;
    }

    void breakMovement() {
        movement.reset();
        rejoin.reset();
        firstLegStart = null;
    }

    boolean record(@Nullable NavigationLocation previous, NavigationLocation location, boolean returning) {
        boolean fitsSpeed = recordConnectorSpeed(previous, location);
        if (returning && (!fitsSpeed || !connectorsFitSpeed)) {
            return false;
        }
        recordRapidLeg(previous, location, fitsSpeed);
        boolean supportedTurn = fitsSpeed && confirmsTurn(previous, location);
        firstLegStart = fitsSpeed ? previous : null;
        return movement.record(location) || supportedTurn || (returning && rejoin.confirms(location));
    }

    private boolean recordConnectorSpeed(@Nullable NavigationLocation previous, NavigationLocation location) {
        boolean fitsSpeed = previous != null && NavigationScheduledTripInterval.supportsDetourConnector(previous, location);
        connectorsFitSpeed &= previous == null || fitsSpeed;
        return fitsSpeed;
    }

    private void recordRapidLeg(@Nullable NavigationLocation previous, NavigationLocation location, boolean fitsSpeed) {
        if (fitsSpeed) {
            rejoin.record(previous, location);
        } else {
            rejoin.reset();
        }
    }

    boolean confirmsReturnByPosition(NavigationLocation middle, NavigationLocation last) {
        return confirmsTurn(middle, last)
                && NavigationScheduledTripInterval.supportsDetourReturnByPosition(middle, last);
    }

    private boolean confirmsTurn(NavigationLocation middle, NavigationLocation last) {
        return connectorsFitSpeed && firstLegStart != null && supportsTurn(firstLegStart, middle, last);
    }

    private static boolean supportsTurn(NavigationLocation first, NavigationLocation middle, NavigationLocation last) {
        long firstLegMs = middle.getElapsedRealtimeMs() - first.getElapsedRealtimeMs();
        long secondLegMs = last.getElapsedRealtimeMs() - middle.getElapsedRealtimeMs();
        double firstLeg = first.distanceTo(middle);
        double secondLeg = middle.distanceTo(last);
        // A corner can have much less net displacement than its path length. A correction backtracks.
        return firstLegMs >= MIN_LEG_MS && secondLegMs >= MIN_LEG_MS
                && firstLegMs + secondLegMs >= MIN_TURN_SPAN_MS
                && firstLeg > first.getProviderAccuracy() + middle.getProviderAccuracy()
                && secondLeg > middle.getProviderAccuracy() + last.getProviderAccuracy()
                && first.distanceTo(last) >= Math.max(firstLeg, secondLeg);
    }
}
