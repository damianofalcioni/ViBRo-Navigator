package vibro.navigator.nav.session;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.guidance.NavigationBeelineTurnRecovery;
import vibro.navigator.nav.guidance.BeelineNotificationTracker;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.RouteStartApproach;

final class NavigationRouteDirectGuidanceState {
    final NavigationBeelineRecoveryState recovery = new NavigationBeelineRecoveryState();
    final BeelineNotificationTracker notifications = new BeelineNotificationTracker();
    final NavigationBeelineTurnRecovery turnRecovery = new NavigationBeelineTurnRecovery();
    final NavigationRoadEntryEvidence roadEntry = new NavigationRoadEntryEvidence();
    @NonNull
    private final RouteStartApproachState routeStartApproachState = new RouteStartApproachState();
    @NonNull
    private final NavigationRouteBeelineState routeBeelineState = new NavigationRouteBeelineState();
    private boolean routeStartApproachCompletionPending;

    void reset() {
        routeStartApproachState.reset();
        routeBeelineState.reset();
        recovery.reset();
        notifications.reset();
        turnRecovery.clear();
        roadEntry.clear();
        routeStartApproachCompletionPending = false;
    }

    void applyRouteStartApproach(
            @NonNull RouteStartApproach.Plan plan,
            boolean allowRecovery
    ) {
        routeStartApproachState.apply(plan);
        routeStartApproachCompletionPending = false;
        roadEntry.clear();
        recovery.onRouteApplied(allowRecovery);
        notifications.reset();
        turnRecovery.clear();
    }

    boolean isRouteStartApproachActive() {
        return routeStartApproachState.isActive();
    }

    boolean isRouteStartApproachReached(
            @NonNull PolylineIndex.Match match,
            double accuracyMeters
    ) {
        return routeStartApproachState.isReached(match, accuracyMeters);
    }

    void clearMotionEvidence(boolean preserveRecoveryAnchor) {
        if (preserveRecoveryAnchor) {
            turnRecovery.preserve();
        }
        recovery.clearEvidence();
        notifications.reset();
    }

    void clearRouteStartApproach() {
        if (!routeStartApproachState.isActive()) {
            return;
        }
        routeStartApproachState.reset();
        routeStartApproachCompletionPending = true;
        // Invalidate a recovery result that may already be in flight.  The
        // route-start corridor has just been accepted, so it must not be
        // allowed to replace the route after this transition.
        recovery.clearEvidence();
    }

    boolean skipRouteStartApproach() {
        if (!routeStartApproachState.isActive()) {
            return false;
        }
        routeStartApproachState.reset();
        routeStartApproachCompletionPending = false;
        recovery.clearEvidence();
        notifications.reset();
        return true;
    }

    boolean shouldHoldRouteDeviationWhileStationary(boolean likelyStationary) {
        if (!routeStartApproachCompletionPending) {
            return false;
        }
        if (!likelyStationary) {
            routeStartApproachCompletionPending = false;
            return false;
        }
        return true;
    }

    void onRouteApplied(@NonNull GeoJsonRoute route, @NonNull PolylineIndex polylineIndex) {
        routeBeelineState.onRouteApplied(route, polylineIndex);
    }

    boolean activateRouteBeelineIfReached(
            @NonNull PolylineIndex.Match routeMatch,
            @NonNull NavigationLocation location,
            double reachedRadiusMeters
    ) {
        return routeBeelineState.activateIfReached(routeMatch, location, reachedRadiusMeters);
    }

    void beginRoadEntry(LatLon target, PolylineIndex.Match match, NavigationLocation fix, float accuracy, long nowMs) {
        if (!isRouteBeelineActive()) {
            roadEntry.begin(target, match, fix, accuracy, nowMs);
        }
    }

    boolean guidesRoadOn(NavigationLocation fix, long nowMs) {
        return !isRouteBeelineActive() && NavigationMotionState.isFresh(fix.getElapsedRealtimeOrTimeMs(), nowMs);
    }

    boolean isRouteBeelineActive() {
        return routeBeelineState.isActive();
    }

    int minimumRouteSegmentIndex() {
        return routeBeelineState.minimumRouteSegmentIndex();
    }

    @Nullable
    PolylineIndex.Match completeRouteBeelineIfReached(
            @NonNull NavigationLocation location,
            double reachedRadiusMeters
    ) {
        return routeBeelineState.completeIfReached(location, reachedRadiusMeters);
    }

    @Nullable
    PolylineIndex.Match skipActiveRouteBeelineTarget(@Nullable NavigationLocation location) {
        return location == null
                ? null
                : routeBeelineState.completeIfReached(location, Double.POSITIVE_INFINITY);
    }

    @NonNull
    PolylineIndex.Match constrainRouteMatch(
            @NonNull NavigationLocation location,
            @NonNull PolylineIndex.Match fallbackMatch
    ) {
        return routeBeelineState.constrainRouteMatch(location, fallbackMatch);
    }

    @Nullable
    LatLon activeDirectTarget() {
        LatLon routeStartTarget = routeStartApproachState.target();
        return routeStartTarget != null ? routeStartTarget : routeBeelineState.target();
    }

    @Nullable
    PolylineIndex.Match activeRouteBeelineProgressMatch() {
        return routeBeelineState.progressMatch();
    }

    @Nullable
    PolylineIndex.Match activeRouteBeelineTargetMatch() {
        return routeBeelineState.targetMatch();
    }

    @Nullable
    Double bearingDegreesFrom(@Nullable NavigationLocation location) {
        Double routeStartBearing = routeStartApproachState.bearingDegreesFrom(location);
        return routeStartBearing != null
                ? routeStartBearing
                : routeBeelineState.bearingDegreesFrom(location);
    }
}
