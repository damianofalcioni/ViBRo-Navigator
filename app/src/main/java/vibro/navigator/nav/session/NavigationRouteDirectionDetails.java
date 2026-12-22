package vibro.navigator.nav.session;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.format.NavDirectionDetailsTextFactory;
import vibro.navigator.nav.guidance.NavigationRouteProgressTracker;
import vibro.navigator.nav.guidance.NavigationTurnState;
import vibro.navigator.nav.model.NavTarget;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.NavigationRouteGeometryState;
import vibro.navigator.nav.route.PolylineIndex;

final class NavigationRouteDirectionDetails {
    private NavigationRouteDirectionDetails() {
    }

    @NonNull
    static List<String> build(
            @NonNull NavigationDisplaySnapshot snapshot,
            @NonNull NavigationRouteGeometryState geometryState,
            @NonNull NavigationTurnState turnState,
            @NonNull NavigationRouteProgressTracker progressTracker,
            @Nullable LatLon directGuidanceTarget,
            @Nullable PolylineIndex.Match routeMatchOverride,
            @NonNull List<NavTarget> targets,
            int maxLines
    ) {
        if (snapshot.lastFiltered == null) {
            return new ArrayList<>();
        }
        GeoJsonRoute route = geometryState.route();
        PolylineIndex polylineIndex = geometryState.polylineIndex();
        if (route == null || polylineIndex == null) {
            return new ArrayList<>();
        }
        PolylineIndex.Match match = resolveMatch(snapshot, geometryState, routeMatchOverride);
        if (match == null) {
            return new ArrayList<>();
        }
        List<String> lines = NavDirectionDetailsTextFactory.buildRelativeLines(
                route,
                polylineIndex,
                match.alongTrackMeters,
                turnState.getNextHintIdx(),
                match.segmentIndex,
                progressTracker.etaHistory().resolve(
                        snapshot.lastFiltered,
                        match.alongTrackMeters,
                        snapshot.accuracyMeters,
                        snapshot.motionState.isMoving(),
                        snapshot.nowElapsedMs
                ).speedMps,
                turnState.isDestinationReached(),
                turnState.getIntermediateDestinationReachedTrackIndex(),
                targets,
                snapshot.textResources,
                directGuidanceTarget == null ? maxLines : maxLines - 1
        );
        if (directGuidanceTarget != null) {
            lines.add(0, NavigationRouteStartApproachText.buildLine(snapshot, directGuidanceTarget));
        }
        return lines;
    }

    @Nullable
    private static PolylineIndex.Match resolveMatch(
            @NonNull NavigationDisplaySnapshot snapshot,
            @NonNull NavigationRouteGeometryState geometryState,
            @Nullable PolylineIndex.Match routeMatchOverride
    ) {
        return routeMatchOverride != null ? routeMatchOverride
                : geometryState.match(snapshot.lastFiltered, snapshot.accuracyMeters);
    }
}
