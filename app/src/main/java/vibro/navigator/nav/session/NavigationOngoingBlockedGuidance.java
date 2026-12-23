package vibro.navigator.nav.session;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.R;
import vibro.navigator.nav.foreground.NavigationNotificationText;
import vibro.navigator.nav.foreground.NavigationOngoingInstructionText;
import vibro.navigator.nav.format.NavigationTextResources;
import vibro.navigator.nav.guidance.NavigationBlockedRouteState;
import vibro.navigator.nav.model.NavGuidanceStatus;
import vibro.navigator.nav.model.NavManeuver;

/** Keeps the ongoing phone notification from directing the user through a reported closure. */
final class NavigationOngoingBlockedGuidance {
    private NavigationOngoingBlockedGuidance() { }

    @NonNull
    static NavigationNotificationText render(NavigationSession session, NavigationTextResources resources,
            NavGuidanceStatus guidance) {
        var text = NavigationOngoingInstructionText.from(resources, guidance);
        if (guidance.roadState.isInterruption() || session.currentRequest.isStraightLine()) {
            return text;
        }
        double blockageMeters = distanceToBlockage(session);
        if (!Double.isFinite(blockageMeters)) {
            return text;
        }
        return session.components.routeState.isBeelineGuidanceActive()
                ? withoutBlockedPreview(text, blockageMeters, 0, guidance.followingPreview)
                : renderRoad(resources, guidance, text, blockageMeters);
    }

    private static NavigationNotificationText renderRoad(NavigationTextResources resources, NavGuidanceStatus guidance,
            NavigationNotificationText text, double blockageMeters) {
        // A projected end has no structured maneuver; it still needs a clear path to its point.
        double primaryMeters = guidance.maneuvers.isEmpty() ? 0 : guidance.maneuvers.get(0).distanceMeters;
        double primaryEnd = primaryMeters + NavigationBlockedRouteState.BLOCKED_ROAD_LOOKAHEAD_METERS;
        var preview = guidance.followingPreview;
        if (preview != null && preview.distanceMeters > 0) {
            primaryEnd = Math.min(primaryEnd, primaryMeters + preview.distanceMeters);
        }
        if (blockageMeters <= primaryEnd) {
            return new NavigationNotificationText(resources.getString(R.string.action_blocked_road));
        }
        return withoutBlockedPreview(text, blockageMeters, primaryMeters, preview);
    }

    private static NavigationNotificationText withoutBlockedPreview(NavigationNotificationText text,
            double blockageMeters, double primaryMeters, @Nullable NavManeuver preview) {
        if (preview != null && blockageMeters <= primaryMeters + preview.distanceMeters
                + NavigationBlockedRouteState.BLOCKED_ROAD_LOOKAHEAD_METERS) {
            return NavigationNotificationText.instructions(text.title(), "");
        }
        return text;
    }

    private static double distanceToBlockage(NavigationSession session) {
        var route = session.components.routeState.components;
        var locationState = session.components.locationState;
        var location = locationState.getLastFilteredLocation();
        var index = route.geometryState.polylineIndex();
        var activeRoute = route.geometryState.route();
        if (!route.blockedRouteState.hasBlockedPoints() || location == null || index == null || activeRoute == null) {
            return Double.POSITIVE_INFINITY;
        }
        var match = route.directGuidance.resolveRouteMatch(location, locationState.accuracyMeters(location));
        return match == null ? Double.POSITIVE_INFINITY
                : route.blockedRouteState.blockedDistanceAhead(index, activeRoute.track, match.alongTrackMeters);
    }
}
