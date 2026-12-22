package vibro.navigator.nav.session;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.List;

import vibro.navigator.R;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.format.NavDirectionDetailsTextFactory;
import vibro.navigator.nav.format.NavStateTextFactory;
import vibro.navigator.nav.guidance.NavigationRouteProgressTracker;
import vibro.navigator.nav.guidance.NavigationTurnState;
import vibro.navigator.nav.guidance.RouteDeviationPolicy;
import vibro.navigator.nav.model.NavGuidanceStatus;
import vibro.navigator.nav.model.NavTarget;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.NavigationRouteGeometryState;
import vibro.navigator.nav.route.PolylineIndex;

/** A matched route's text guidance, independent of the compass and trip presentation. */
record NavigationRouteDirectionDetails(
        @NonNull NavigationDisplaySnapshot snapshot,
        @NonNull GeoJsonRoute route,
        @NonNull PolylineIndex index,
        @NonNull PolylineIndex.Match match,
        @NonNull NavigationTurnState turnState,
        @NonNull List<NavTarget> targets,
        @Nullable LatLon directTarget,
        float etaSpeedMps,
        boolean outsideCorridor
) {
    @Nullable
    static NavigationRouteDirectionDetails match(@NonNull NavigationDisplaySnapshot snapshot,
            @NonNull NavigationRouteGeometryState geometryState, @NonNull NavigationTurnState turnState,
            @NonNull NavigationRouteProgressTracker progressTracker, @Nullable LatLon directTarget,
            @Nullable PolylineIndex.Match matchOverride, @NonNull List<NavTarget> targets, float corridorAccuracyMeters) {
        GeoJsonRoute route = geometryState.route();
        PolylineIndex index = geometryState.polylineIndex();
        if (snapshot.lastFiltered == null || route == null || index == null) {
            return null;
        }
        var match = matchOverride != null ? matchOverride : geometryState.match(snapshot.lastFiltered, snapshot.accuracyMeters);
        if (match == null) {
            return null;
        }
        boolean outside = !(match.distanceToTrackMeters <= RouteDeviationPolicy.resolveOffTrackThresholdMeters(corridorAccuracyMeters));
        return new NavigationRouteDirectionDetails(snapshot, route, index, match, turnState, targets, directTarget,
                etaSpeed(snapshot, match, progressTracker), outside);
    }

    private static float etaSpeed(@NonNull NavigationDisplaySnapshot snapshot, @NonNull PolylineIndex.Match match,
            @NonNull NavigationRouteProgressTracker progressTracker) {
        return progressTracker.etaHistory().resolve(snapshot.lastFiltered, match.alongTrackMeters,
                snapshot.accuracyMeters, snapshot.motionState.isMoving(), snapshot.nowElapsedMs).speedMps;
    }

    @NonNull
    NavGuidanceStatus upcoming() {
        if (suppressRoadGuidance()) {
            return new NavGuidanceStatus(offRouteLine(), "");
        }
        NavGuidanceStatus road = NavStateTextFactory.buildGuidanceStatus(route, index, match.alongTrackMeters,
                turnState.getNextHintIdx(), match.segmentIndex, etaSpeedMps, snapshot.accuracyMeters,
                turnState.isDestinationReached(), turnState.getIntermediateDestinationReachedTrackIndex(),
                targets, snapshot.textResources);
        return directTarget == null || turnState.isDestinationReached() ? road : road.withDirectGuidance(
                NavigationRouteStartApproachText.buildLine(snapshot, directTarget),
                NavigationRouteStartApproachText.maneuver(snapshot, directTarget));
    }

    @NonNull
    List<String> allLines() {
        if (suppressRoadGuidance()) {
            return Collections.singletonList(offRouteLine());
        }
        List<String> lines = NavDirectionDetailsTextFactory.buildRelativeLines(
                route, index, match.alongTrackMeters, turnState.getNextHintIdx(), match.segmentIndex,
                etaSpeedMps, turnState.isDestinationReached(), turnState.getIntermediateDestinationReachedTrackIndex(),
                targets, snapshot.textResources, Integer.MAX_VALUE);
        if (directTarget != null && !turnState.isDestinationReached()) {
            lines.add(0, NavigationRouteStartApproachText.buildLine(snapshot, directTarget));
        }
        return lines;
    }

    private boolean suppressRoadGuidance() {
        return outsideCorridor && directTarget == null && !turnState.isDestinationReached();
    }

    private String offRouteLine() {
        return snapshot.textResources.getString(R.string.notification_off_route_title);
    }
}
