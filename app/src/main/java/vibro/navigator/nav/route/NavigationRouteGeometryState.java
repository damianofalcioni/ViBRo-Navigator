package vibro.navigator.nav.route;


import vibro.navigator.nav.orientation.NavigationExpectedBearingResolver;
import vibro.navigator.nav.orientation.NavigationRouteDisplayHeadingResolver;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.guidance.NavigationArrivalConfirmation;
import vibro.navigator.nav.location.NavigationMotionState;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.guidance.RouteDeviationPolicy;

public final class NavigationRouteGeometryState {
    private final NavigationArrivalConfirmation arrivalConfirmation = new NavigationArrivalConfirmation();
    private final NavigationRoundTripFinishApproach finishApproach = new NavigationRoundTripFinishApproach();
    private NavigationRouteMatchContinuity matchContinuity = new NavigationRouteMatchContinuity(false);

    @Nullable
    private GeoJsonRoute route;
    @Nullable
    private PolylineIndex polylineIndex;
    @Nullable
    private NavigationRouteDisplayHeadingResolver displayHeadingResolver;
    private int lastSegmentIndex = -1;
    private boolean roundTripRoute;
    private boolean roundTripDepartureObserved;

    public void reset() {
        clearArrivalEvidence();
        route = null;
        polylineIndex = null;
        displayHeadingResolver = null;
        lastSegmentIndex = -1;
        roundTripRoute = false;
        roundTripDepartureObserved = false;
    }

    public void clearArrivalEvidence() {
        arrivalConfirmation.reset();
        matchContinuity.reset();
        finishApproach.reset();
    }

    public boolean hasActiveRoute() {
        return route != null;
    }

    public boolean isRouteUnavailable() {
        return route == null || route.track.isEmpty();
    }

    public void loadRoute(@NonNull GeoJsonRoute newRoute, boolean roundTripRoute) {
        clearArrivalEvidence();
        route = newRoute;
        polylineIndex = new PolylineIndex(newRoute.track);
        displayHeadingResolver = new NavigationRouteDisplayHeadingResolver(newRoute, polylineIndex);
        lastSegmentIndex = -1;
        this.roundTripRoute = roundTripRoute;
        roundTripDepartureObserved = false;
        matchContinuity = new NavigationRouteMatchContinuity(roundTripRoute);
    }

    @Nullable
    public GeoJsonRoute route() {
        return route;
    }

    @Nullable
    public PolylineIndex polylineIndex() {
        return polylineIndex;
    }

    public void rememberSegment(@NonNull PolylineIndex.Match match) {
        lastSegmentIndex = match.segmentIndex;
    }

    @NonNull
    public NavigationRouteMatchContinuity matchContinuity() {
        return matchContinuity;
    }

    @Nullable
    public PolylineIndex.Match match(@NonNull NavigationLocation location, float accuracyMeters) {
        if (polylineIndex == null) {
            return null;
        }
        LatLon point = new LatLon(location.getLatitude(), location.getLongitude());
        PolylineIndex.Match match = polylineIndex.match(point, lastSegmentIndex);
        if (match == null || !shouldUseRoundTripStartMatch()) {
            return match;
        }
        PolylineIndex.Match startMatch = polylineIndex.matchBeforeDistance(
                point,
                NavigationRouteGeometryMetrics.routeStartAnchorWindowMeters(route, polylineIndex, accuracyMeters)
        );
        // Prefer the outbound leg near the shared start/finish. After sparse or
        // poor fixes, the next usable observation may already be beyond these
        // short segments; a distant start projection must not hide that departure.
        // A finish match cannot establish departure or bypass the initial approach.
        return startMatch != null && (startMatch.distanceToTrackMeters
                <= RouteDeviationPolicy.resolveOffTrackThresholdMeters(accuracyMeters)
                || isNearRouteEnd(match, resolveDestinationReachedRadiusMeters(accuracyMeters))) ? startMatch : match;
    }

    @Nullable
    public PolylineIndex.Match matchInitialRoutePart(@NonNull NavigationLocation location, float accuracyMeters) {
        if (polylineIndex == null) {
            return null;
        }
        LatLon point = new LatLon(location.getLatitude(), location.getLongitude());
        PolylineIndex.Match startMatch = polylineIndex.matchBeforeDistance(
                point,
                NavigationRouteGeometryMetrics.routeStartAnchorWindowMeters(route, polylineIndex, accuracyMeters)
        );
        return startMatch != null ? startMatch : polylineIndex.match(point, lastSegmentIndex);
    }

    public double expectedBearingDegrees(@NonNull PolylineIndex.Match match) {
        return NavigationExpectedBearingResolver.resolve(polylineIndex, match);
    }

    public double displayBearingDegrees(@NonNull PolylineIndex.Match match) {
        return displayHeadingResolver == null ? match.segmentBearingDegrees : displayHeadingResolver.resolve(match);
    }

    public static double resolveDestinationReachedRadiusMeters(float accuracyMeters) {
        return NavigationArrivalConfirmation.radiusMeters(accuracyMeters);
    }

    public PolylineIndex.Match matchForRoadArrival(NavigationLocation location, PolylineIndex.Match nearest,
            PolylineIndex.Match roadMatch, float accuracyMeters, long nowMs) {
        if (!roundTripDepartureObserved) {
            return nearest;
        }
        double finishStart = NavigationRouteGeometryMetrics.roundTripFinishStartMeters(
                route, polylineIndex, resolveDestinationReachedRadiusMeters(accuracyMeters));
        double departureWindow = NavigationRouteGeometryMetrics.routeStartAnchorWindowMeters(
                route, polylineIndex, accuracyMeters);
        return finishApproach.arrivalMatch(polylineIndex, matchContinuity, location, nearest, roadMatch, accuracyMeters, nowMs,
                finishStart, departureWindow);
    }

    public boolean isWithinDestinationReachedRadius(
            @NonNull NavigationLocation location,
            float accuracyMeters,
            @Nullable PolylineIndex.Match match,
            long nowMs
    ) {
        if (!NavigationMotionState.isFresh(location.getElapsedRealtimeOrTimeMs(), nowMs)
                || !NavigationArrivalConfirmation.hasUsableAccuracy(location, accuracyMeters)) {
            arrivalConfirmation.reset();
            return false;
        }
        if (route == null || route.track.isEmpty()) {
            return false;
        }
        double destinationReachedRadiusMeters = resolveDestinationReachedRadiusMeters(accuracyMeters);
        if (!NavigationRouteGeometryMetrics.isInsideDestinationReachedRadius(route, location, accuracyMeters)) {
            arrivalConfirmation.reset();
            rememberRoundTripDeparture(match, accuracyMeters, destinationReachedRadiusMeters);
            return false;
        }
        boolean endEligible = !roundTripRoute
                || (roundTripDepartureObserved && isNearRouteEnd(match, destinationReachedRadiusMeters));
        if (!endEligible) {
            arrivalConfirmation.reset();
            return false;
        }
        return arrivalConfirmation.observe(location, accuracyMeters,
                route.track.get(route.track.size() - 1), nowMs);
    }

    private boolean isNearRouteEnd(@Nullable PolylineIndex.Match match, double destinationReachedRadiusMeters) {
        return match != null && match.alongTrackMeters >= NavigationRouteGeometryMetrics.roundTripFinishStartMeters(
                route, polylineIndex, destinationReachedRadiusMeters);
    }

    private boolean shouldUseRoundTripStartMatch() {
        return roundTripRoute && !roundTripDepartureObserved;
    }

    private void rememberRoundTripDeparture(
            @Nullable PolylineIndex.Match match,
            float accuracyMeters,
            double destinationReachedRadiusMeters
    ) {
        if (!shouldUseRoundTripStartMatch() || match == null) {
            return;
        }
        double routeStartAnchorWindowMeters =
                NavigationRouteGeometryMetrics.routeStartAnchorWindowMeters(route, polylineIndex, accuracyMeters);
        if (match.alongTrackMeters > routeStartAnchorWindowMeters
                && match.distanceToTrackMeters <= destinationReachedRadiusMeters) {
            roundTripDepartureObserved = true;
        }
    }
}
