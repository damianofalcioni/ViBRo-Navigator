package vibro.navigator.nav.route;

import java.util.Objects;

import androidx.annotation.Nullable;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.guidance.NavigationArrivalConfirmation;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.route.NavigationRouteMatchContinuity.ProgressWindow;
import vibro.navigator.nav.route.NavigationRouteMatchContinuity.SegmentBounds;

/** Preserves route reachability when a planned U-turn uses the same road in both directions. */
final class NavigationRouteRetraceContinuity {
    private static final long MAX_RETRACE_GAP_MS = 65_000L;
    private static final long MAX_FORWARD_ANCHOR_AGE_MS = 20_000L;
    private static final double MIN_HANDOVER_JUMP_METERS = 80.0;
    @Nullable private NavigationLocation forwardFix;
    @Nullable private PolylineIndex.Match forwardMatch;
    private boolean provisionalHandover;
    private boolean paused;

    void reset() {
        forwardFix = null;
        forwardMatch = null;
        provisionalHandover = false;
        paused = false;
    }

    void pause() {
        paused = true;
    }

    void remember(NavigationLocation fix, PolylineIndex.Match match) {
        // After the apex, slow departure can take several seconds to produce a usable course.
        if (forwardFix == null || provisionalHandover || !Objects.equals(forwardFix.getProvider(), fix.getProvider())
                || fix.getElapsedRealtimeOrTimeMs() - forwardFix.getElapsedRealtimeOrTimeMs() > MAX_FORWARD_ANCHOR_AGE_MS
                || match.alongTrackMeters >= forwardMatch.alongTrackMeters - 1.0) {
            forwardFix = fix;
            forwardMatch = match;
            provisionalHandover = false;
            paused = false;
        }
    }

    void observeProviderHandover(NavigationLocation fix, PolylineIndex.Match match, float accuracyMeters) {
        if (forwardFix == null || Objects.equals(forwardFix.getProvider(), fix.getProvider())
                || !isAccurateRoadPosition(fix, match, accuracyMeters)) {
            return;
        }
        // The first usable position after a handover may arrive before ordinary progress is trusted.
        // Seed the retrace search only if its position remains reachable from the earlier route match.
        var window = ProgressWindow.betweenPositions(forwardFix, forwardMatch, fix, accuracyMeters + 3.0,
                MAX_RETRACE_GAP_MS, 0.0);
        if (window != null && window.contains(match)) {
            forwardFix = new NavigationLocation(fix);
            forwardMatch = match;
            provisionalHandover = true;
            paused = false;
        }
    }

    void seedReacquisition(NavigationLocation fix, PolylineIndex.Match match, float accuracyMeters) {
        if (isAccurateRoadPosition(fix, match, accuracyMeters)) {
            forwardFix = new NavigationLocation(fix);
            forwardMatch = match;
            provisionalHandover = false;
            paused = false;
        }
    }

    private static boolean isAccurateRoadPosition(NavigationLocation fix, PolylineIndex.Match match, float accuracyMeters) {
        return NavigationArrivalConfirmation.hasUsableAccuracy(fix, accuracyMeters) && accuracyMeters <= 12f
                && match.distanceToTrackMeters <= accuracyMeters + 3.0;
    }

    PolylineIndex.Match resolve(GeoJsonRoute route, PolylineIndex index, NavigationLocation fix,
            PolylineIndex.Match nearest, PolylineIndex.Match local, SegmentBounds bounds, float accuracyMeters,
            double nearbyMeters, boolean sparse, @Nullable Double course, NavigationRouteMatchContinuity continuity) {
        var position = new LatLon(fix.getLatitude(), fix.getLongitude());
        double allowance = nearbyMeters + Math.min(nearbyMeters, accuracyMeters);
        double speed = continuity.previousProgressSpeedMps();
        var recent = continuity.recentProgressWindow(fix, allowance, MAX_RETRACE_GAP_MS, speed);
        var forward = forwardWindow(fix, allowance, speed);
        var candidate = NavigationRouteRetraceMatch.find(route, index, position, nearest, recent, bounds, course);
        if (candidate == null) {
            candidate = NavigationRouteRetraceMatch.find(route, index, position, nearest, forward, bounds, course);
        }
        if (candidate != null) {
            return candidate;
        }
        if (sparse) {
            return retainRetracedRoad(route, index, position, nearest, bounds, nearbyMeters,
                    recent != null ? recent : sparseForwardWindow(nearest, fix, allowance, speed));
        }
        return NavigationRouteRetraceMatch.prefersNearest(route, index, nearest, local, recent, course)
                || NavigationRouteRetraceMatch.prefersNearest(route, index, nearest, local, forward, course)
                ? nearest : local;
    }

    @Nullable
    private ProgressWindow forwardWindow(NavigationLocation fix, double allowance, double speed) {
        return provisionalHandover || paused ? null
                : ProgressWindow.between(forwardFix, forwardMatch, fix, allowance, MAX_FORWARD_ANCHOR_AGE_MS, speed);
    }

    @Nullable
    private ProgressWindow sparseForwardWindow(PolylineIndex.Match nearest, NavigationLocation fix, double allowance,
            double speed) {
        if (paused) {
            return ProgressWindow.afterPause(forwardFix, forwardMatch, fix, allowance, MAX_RETRACE_GAP_MS);
        }
        return provisionalHandover ? provisionalWindow(nearest, fix, allowance, speed)
                : ProgressWindow.between(forwardFix, forwardMatch, fix, allowance, MAX_RETRACE_GAP_MS, speed);
    }

    @Nullable
    private ProgressWindow provisionalWindow(PolylineIndex.Match nearest, NavigationLocation fix, double allowance, double speed) {
        // A provider change can occur in the middle of the turnaround itself. A provisional
        // match may guard a distant jump but cannot establish which side of that nearby apex won.
        if (Math.abs(nearest.alongTrackMeters - forwardMatch.alongTrackMeters) < MIN_HANDOVER_JUMP_METERS) {
            return null;
        }
        return ProgressWindow.between(forwardFix, forwardMatch, fix, allowance, MAX_FORWARD_ANCHOR_AGE_MS, speed);
    }

    PolylineIndex.Match retainDuringReacquisition(GeoJsonRoute route, PolylineIndex index, NavigationLocation fix,
            PolylineIndex.Match nearest, SegmentBounds bounds, double nearbyMeters, NavigationRouteMatchContinuity continuity) {
        var window = continuity.recentProgressWindow(fix, nearbyMeters, MAX_RETRACE_GAP_MS,
                continuity.previousProgressSpeedMps());
        if (window == null) {
            window = sparseForwardWindow(nearest, fix, nearbyMeters, 0.0);
        }
        return retainRetracedRoad(route, index, new LatLon(fix.getLatitude(), fix.getLongitude()), nearest, bounds,
                nearbyMeters, window);
    }

    private static PolylineIndex.Match retainRetracedRoad(GeoJsonRoute route, PolylineIndex index, LatLon position,
            PolylineIndex.Match nearest, SegmentBounds bounds, double nearbyMeters, @Nullable ProgressWindow window) {
        if (window == null || window.contains(nearest)) {
            return nearest;
        }
        var candidate = window.retainLocalMatch(index, position, nearest, bounds, nearbyMeters);
        return candidate != nearest && NavigationRouteRetraceMatch.isPlannedRetrace(route, index, nearest, candidate)
                ? candidate : nearest;
    }
}
