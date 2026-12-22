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
        @NonNull NavGuidanceStatus.RoadState roadState
) {
    @Nullable
    static NavigationRouteDirectionDetails match(@NonNull NavigationDisplaySnapshot snapshot,
            @NonNull NavigationRouteGeometryState geometryState, @NonNull NavigationTurnState turnState,
            @NonNull NavigationRouteProgressTracker progressTracker, @Nullable LatLon directTarget,
            @Nullable PolylineIndex.Match matchOverride, @NonNull List<NavTarget> targets, float corridorAccuracyMeters,
            boolean wrongDirection) {
        GeoJsonRoute route = geometryState.route();
        PolylineIndex index = geometryState.polylineIndex();
        if (snapshot.lastFiltered == null || route == null || index == null) {
            return null;
        }
        var match = matchOverride != null ? matchOverride : geometryState.match(snapshot.lastFiltered, snapshot.accuracyMeters);
        if (match == null) {
            return null;
        }
        return new NavigationRouteDirectionDetails(snapshot, route, index, match, turnState, targets, directTarget,
                etaSpeed(snapshot, match, progressTracker), roadState(match, corridorAccuracyMeters, wrongDirection));
    }

    private static NavGuidanceStatus.RoadState roadState(PolylineIndex.Match match, float accuracy, boolean wrongDirection) {
        if (!(match.distanceToTrackMeters <= RouteDeviationPolicy.resolveOffTrackThresholdMeters(accuracy))) {
            return NavGuidanceStatus.RoadState.OFF_ROUTE;
        }
        return wrongDirection ? NavGuidanceStatus.RoadState.WRONG_DIRECTION : NavGuidanceStatus.RoadState.NORMAL;
    }

    private static float etaSpeed(@NonNull NavigationDisplaySnapshot snapshot, @NonNull PolylineIndex.Match match,
            @NonNull NavigationRouteProgressTracker progressTracker) {
        return progressTracker.etaHistory().resolve(snapshot.lastFiltered, match.alongTrackMeters,
                snapshot.accuracyMeters, snapshot.motionState.isMoving(), snapshot.nowElapsedMs).speedMps;
    }

    @NonNull
    NavGuidanceStatus upcoming() {
        if (holdsRoadGuidance()) {
            return NavGuidanceStatus.roadStatus(statusLine(), roadState);
        }
        NavGuidanceStatus road = NavStateTextFactory.buildGuidanceStatus(route, index, match.alongTrackMeters,
                turnState.getNextHintIdx(), match.segmentIndex, etaSpeedMps, snapshot.accuracyMeters,
                turnState.isDestinationReached(), turnState.getIntermediateDestinationReachedTrackIndex(),
                targets, snapshot.textResources);
        if (directTarget != null && !turnState.isDestinationReached()) {
            return road.withDirectGuidance(
                    NavigationRouteStartApproachText.buildLine(snapshot, directTarget),
                    NavigationRouteStartApproachText.maneuver(snapshot, directTarget));
        }
        if (road.nextLine.isEmpty() && match.alongTrackMeters >= index.totalLengthMeters()
                && !turnState.isDestinationReached()) {
            return NavGuidanceStatus.roadStatus("", NavGuidanceStatus.RoadState.PROJECTED_END);
        }
        return road;
    }

    @NonNull
    List<String> allLines() {
        if (holdsRoadGuidance()) {
            return Collections.singletonList(statusLine());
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

    boolean holdsRoadGuidance() {
        return roadState.isInterruption() && directTarget == null && !turnState.isDestinationReached();
    }

    private String statusLine() {
        return snapshot.textResources.getString(roadState == NavGuidanceStatus.RoadState.WRONG_DIRECTION
                ? R.string.notification_wrong_direction_title : R.string.notification_off_route_title);
    }
}
