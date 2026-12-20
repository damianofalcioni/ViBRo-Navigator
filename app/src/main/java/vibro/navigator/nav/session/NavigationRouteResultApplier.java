package vibro.navigator.nav.session;

import vibro.navigator.nav.location.NavigationLocation;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.guidance.NavigationTurnEvent;
import vibro.navigator.nav.guidance.NavigationTurnState;
import vibro.navigator.nav.route.NavigationRouteGeometryState;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.RouteStartApproach;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.logging.AppLogger;

final class NavigationRouteResultApplier {
    private static final String TAG = "NavSessionRoute";

    @NonNull
    private final NavigationRouteGeometryState geometryState;
    @NonNull
    private final NavigationSessionRouteDisplayState displayState;
    @NonNull
    private final NavigationTurnState turnState;
    @NonNull
    private final NavigationArrivalDetector arrivalDetector;
    @NonNull
    private final NavigationIntermediateArrivalTracker intermediateArrivalTracker;
    @NonNull
    private final NavigationRouteDirectGuidanceState directGuidanceState;
    @NonNull
    private final NavigationRouteHistory routeHistory;

    NavigationRouteResultApplier(
            @NonNull NavigationRouteGeometryState geometryState,
            @NonNull NavigationSessionRouteDisplayState displayState,
            @NonNull NavigationTurnState turnState,
            @NonNull NavigationArrivalDetector arrivalDetector,
            @NonNull NavigationIntermediateArrivalTracker intermediateArrivalTracker,
            @NonNull NavigationRouteDirectGuidanceState directGuidanceState,
            @NonNull NavigationRouteHistory routeHistory
    ) {
        this.geometryState = geometryState;
        this.displayState = displayState;
        this.turnState = turnState;
        this.arrivalDetector = arrivalDetector;
        this.intermediateArrivalTracker = intermediateArrivalTracker;
        this.directGuidanceState = directGuidanceState;
        this.routeHistory = routeHistory;
    }

    @NonNull
    List<NavigationTurnEvent> applyRouteResult(@NonNull NavigationRouteResultInput input) {
        input.snapshot.timing.applicationStarted();
        float accuracyMeters = accuracyOf(input.lastFiltered);
        RouteStartApproach.Plan approachPlan = RouteStartApproach.plan(
                input.route,
                input.snapshot.start,
                accuracyMeters
        );
        GeoJsonRoute route = input.route;
        directGuidanceState.applyRouteStartApproach(approachPlan, !input.snapshot.isRoundTrip());
        logRouteStartApproachIfNeeded(approachPlan);
        if (approachPlan.active) {
            routeHistory.startApproach(input.lastFiltered);
        }
        boolean replacingRoute = geometryState.hasActiveRoute();
        boolean fixPathPending = routeHistory.hasPendingRerouteFixPath();
        PolylineIndex.Match previousRouteMatch = fixPathPending
                ? routeHistory.lastActiveRouteMatch()
                : previousRouteMatch(input.lastFiltered, accuracyMeters);
        geometryState.loadRoute(route, input.snapshot.isRoundTrip());
        PolylineIndex polylineIndex = requireActivePolylineIndex();
        directGuidanceState.onRouteApplied(route, polylineIndex);
        activateInitialRouteBeelineIfApplicable(
                input.lastFiltered,
                accuracyMeters,
                approachPlan.active
        );
        routeHistory.onRouteApplied(route, polylineIndex, previousRouteMatch, !fixPathPending);
        if (!approachPlan.active && input.lastFiltered != null) {
            routeHistory.initializeRouteStart(input.lastFiltered, geometryState.match(input.lastFiltered, accuracyMeters));
        }
        displayState.onRouteApplied(
                input.textResources,
                route,
                polylineIndex,
                input.snapshot.intermediates
        );
        intermediateArrivalTracker.onRouteApplied(input.snapshot.intermediates, route, polylineIndex);
        float initialSpeedMps = input.likelyStationary ? 0f : input.speedMps;

        List<NavigationTurnEvent> turnEvents = buildRouteAppliedTurnEvents(
                input,
                route,
                initialSpeedMps,
                accuracyMeters,
                directGuidanceState.isRouteStartApproachActive()
                        || directGuidanceState.isRouteBeelineActive(),
                replacingRoute
        );
        AppLogger.i(TAG, "Route recalculation #" + input.snapshot.requestNumber
                + " succeeded " + input.snapshot.timing.applicationCompleted()
                + " elapsedToApplicationMs=" + Math.max(0, input.appliedAtElapsedMs - input.beganAt)
                + " trackPoints=" + route.track.size()
                + " voiceHints=" + route.voiceHints.size()
                + " lengthMeters=" + route.trackLengthMeters);
        return turnEvents;
    }

    private void activateInitialRouteBeelineIfApplicable(
            @Nullable NavigationLocation lastFiltered,
            float accuracyMeters,
            boolean routeStartApproachActive
    ) {
        if (routeStartApproachActive || lastFiltered == null) {
            return;
        }
        PolylineIndex.Match match = geometryState.match(lastFiltered, accuracyMeters);
        if (match != null) {
            directGuidanceState.activateRouteBeelineIfReached(
                    match,
                    lastFiltered,
                    NavigationRouteGeometryState.resolveDestinationReachedRadiusMeters(accuracyMeters)
            );
        }
    }

    @NonNull
    private PolylineIndex requireActivePolylineIndex() {
        PolylineIndex polylineIndex = geometryState.polylineIndex();
        if (polylineIndex == null) {
            throw new IllegalStateException("Route polyline index is unavailable after loading a route");
        }
        return polylineIndex;
    }

    private void logRouteStartApproachIfNeeded(@NonNull RouteStartApproach.Plan approachPlan) {
        if (!approachPlan.active) {
            return;
        }
        AppLogger.i(TAG, "Holding route-start approach target distance="
                + approachPlan.distanceMeters
                + " threshold=" + approachPlan.thresholdMeters);
    }

    @Nullable
    private PolylineIndex.Match previousRouteMatch(
            @Nullable NavigationLocation lastFiltered,
            float accuracyMeters
    ) {
        if (lastFiltered == null || geometryState.isRouteUnavailable()) {
            return null;
        }
        return geometryState.match(lastFiltered, accuracyMeters);
    }

    @NonNull
    private List<NavigationTurnEvent> buildRouteAppliedTurnEvents(
            @NonNull NavigationRouteResultInput input,
            @NonNull GeoJsonRoute route,
            float initialSpeedMps,
            float accuracyMeters,
            boolean suppressInitialTurnEvent,
            boolean replacingRoute
    ) {
        if (input.paused) {
            return deferTurnGuidance(input, route);
        }
        if (!input.snapshot.isRoundTrip()
                && input.lastFiltered != null
                && arrivalDetector.isDestinationReached(input.lastFiltered, accuracyMeters,
                        geometryState.match(input.lastFiltered, accuracyMeters), input.appliedAtElapsedMs)) {
            return turnState.onDestinationReached(route);
        }

        List<NavigationTurnEvent> initialEvents = initializeTurnGuidance(
                input, route, initialSpeedMps, accuracyMeters, suppressInitialTurnEvent);
        if (input.lastFiltered == null) {
            return initialEvents;
        }
        Integer reachedIntermediateTrackIndex = intermediateArrivalTracker.reachedAtRoadBoundary(input.lastFiltered,
                accuracyMeters, input.appliedAtElapsedMs, geometryState.match(input.lastFiltered, accuracyMeters));
        if (reachedIntermediateTrackIndex != null) {
            return turnState.onIntermediateDestinationReached(reachedIntermediateTrackIndex);
        }
        return NavigationInitialTurnEvents.preferDueReplacementTurn(input, geometryState, turnState, initialEvents,
                replacingRoute && !suppressInitialTurnEvent, initialSpeedMps, accuracyMeters);
    }

    private List<NavigationTurnEvent> deferTurnGuidance(NavigationRouteResultInput input, GeoJsonRoute route) {
        var events = turnState.onRouteApplied(route, geometryState.polylineIndex(), input.snapshot.intermediates,
                null, 0f, Float.MAX_VALUE);
        turnState.deferInitialTurn();
        return events;
    }

    private List<NavigationTurnEvent> initializeTurnGuidance(NavigationRouteResultInput input,
            GeoJsonRoute route, float speedMps, float accuracyMeters, boolean suppressInitialTurnEvent) {
        boolean freshLocation = input.hasFreshLocation();
        List<NavigationTurnEvent> events = turnState.onRouteApplied(
                route,
                geometryState.polylineIndex(),
                input.snapshot.intermediates,
                freshLocation ? initialGuidanceLocation(input, route) : null,
                speedMps,
                suppressInitialTurnEvent || !freshLocation ? Float.MAX_VALUE : accuracyMeters
        );
        return NavigationInitialTurnEvents.suppressForSingleInstructionMode(events, input.singleInstructionMode);
    }

    private float accuracyOf(@Nullable NavigationLocation location) {
        return location != null && location.hasAccuracy() ? location.getAccuracy() : Float.MAX_VALUE;
    }

    @Nullable
    private static LatLon toLatLon(@Nullable NavigationLocation location) {
        return location == null ? null : new LatLon(location.getLatitude(), location.getLongitude());
    }

    @Nullable
    private static LatLon initialGuidanceLocation(
            @NonNull NavigationRouteResultInput input,
            @NonNull GeoJsonRoute route
    ) {
        if (input.snapshot.isRoundTrip() && !route.track.isEmpty()) {
            LatLon start = route.track.get(0);
            return new LatLon(start.lat, start.lon);
        }
        return toLatLon(input.lastFiltered);
    }
}
