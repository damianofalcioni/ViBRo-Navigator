package vibro.navigator.nav.session;

import java.util.Objects;

import androidx.annotation.Nullable;

import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.route.RouteStartApproach;
import vibro.navigator.nav.session.NavigationRouteBeelineLegs.Leg;

/** A verified stop on an out-and-back beeline does not prove that the return leg has started. */
final class NavigationBeelineReturnApproach {
    private static final double ROAD_REACHED_METERS = 1.0;
    private static final double RETURN_PROGRESS_METERS = 2.0;
    private final double legLength;
    private String provider;
    private long timeMs;
    private double farthestDistance;

    @Nullable
    static NavigationBeelineReturnApproach after(Leg completed, Leg next, NavigationLocation fix, double distance) {
        return RouteStartApproach.distanceMeters(completed.start, next.target) <= ROAD_REACHED_METERS
                ? new NavigationBeelineReturnApproach(next, fix, distance) : null;
    }

    private NavigationBeelineReturnApproach(Leg leg, NavigationLocation fix, double distance) {
        legLength = RouteStartApproach.distanceMeters(leg.start, leg.target);
        timeMs = fix.getElapsedRealtimeOrTimeMs();
        provider = fix.getProvider();
        farthestDistance = distance;
    }

    static boolean allowsCompletion(@Nullable NavigationBeelineReturnApproach approach, NavigationLocation fix,
            double distance, double radius) {
        boolean returning = approach == null || approach.approaching(fix, distance, radius);
        return returning && distance <= radius;
    }

    private boolean approaching(NavigationLocation fix, double distance, double radius) {
        if (distance <= ROAD_REACHED_METERS || legLength <= radius) {
            // Preserve a chained short return whose start already lies inside the road reach.
            return true;
        }
        long measuredMs = fix.getElapsedRealtimeOrTimeMs();
        if (measuredMs <= timeMs) {
            return false;
        }
        if (!Objects.equals(provider, fix.getProvider())) {
            provider = fix.getProvider();
            farthestDistance = distance;
        }
        timeMs = measuredMs;
        farthestDistance = Math.max(farthestDistance, distance);
        return farthestDistance - distance >= RETURN_PROGRESS_METERS;
    }
}
