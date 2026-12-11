package vibro.navigator.nav.route;

import java.util.Objects;

import androidx.annotation.Nullable;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.guidance.NavigationAcquisitionQuality;
import vibro.navigator.nav.location.NavigationLocation;

/** Resolves ambiguous nearest matches at folds in the route using recent physical travel. */
public final class NavigationRouteMatchContinuity {
    private static final long MAX_GAP_MS = 5_000L;
    private static final double MAX_NEARBY_MATCH_METERS = 12.0;
    @Nullable private NavigationLocation previousFix;
    @Nullable private PolylineIndex.Match previousMatch;
    @Nullable private RetainedMatch retainedMatch;

    public void reset() {
        previousFix = null;
        previousMatch = null;
        retainedMatch = null;
    }

    public void rememberIfTrusted(NavigationLocation fix, PolylineIndex.Match match, boolean fresh,
            boolean stableOnRouteSample) {
        if (fresh && stableOnRouteSample) {
            remember(fix, match);
        }
    }

    void remember(NavigationLocation fix, PolylineIndex.Match match) {
        if (previousFix == null || fix.getElapsedRealtimeOrTimeMs() > previousFix.getElapsedRealtimeOrTimeMs()
                || !Objects.equals(previousFix.getProvider(), fix.getProvider())) {
            previousFix = new NavigationLocation(fix);
            previousMatch = match;
        }
    }

    public PolylineIndex.Match resolveRoadMatch(GeoJsonRoute route, PolylineIndex index, NavigationLocation fix,
            PolylineIndex.Match nearest, float accuracyMeters, int minimumSegmentIndex) {
        var local = resolve(route.track.size(), index, fix, nearest, accuracyMeters, Math.max(0, minimumSegmentIndex));
        retainedMatch = local == nearest ? null : new RetainedMatch(fix, local);
        return local;
    }

    @Nullable
    public PolylineIndex.Match retainedRoadMatch(NavigationLocation fix) {
        // A provider can correct its position at the same timestamp. Share only the evaluated observation.
        return retainedMatch != null && retainedMatch.fix == fix ? retainedMatch.match : null;
    }

    private PolylineIndex.Match resolve(int pointCount, PolylineIndex index, NavigationLocation fix, PolylineIndex.Match nearest,
            float accuracyMeters, int minimumSegmentIndex) {
        if (!canCompare(fix, accuracyMeters)) {
            return nearest;
        }
        long gap = fix.getElapsedRealtimeOrTimeMs() - previousFix.getElapsedRealtimeOrTimeMs();
        double nearbyMeters = Math.min(MAX_NEARBY_MATCH_METERS, Math.max(5.0, accuracyMeters + 3.0));
        if (!isRecentNearbyMatch(gap, nearest, nearbyMeters)) {
            return nearest;
        }
        double travel = plausibleTravelMeters(fix, gap, nearbyMeters);
        if (Math.abs(nearest.alongTrackMeters - previousMatch.alongTrackMeters) <= travel) {
            return nearest;
        }
        var local = matchNearProgress(pointCount, index, fix, travel, minimumSegmentIndex);
        return local != null && local.distanceToTrackMeters <= nearbyMeters
                && Math.abs(local.alongTrackMeters - previousMatch.alongTrackMeters) <= travel ? local : nearest;
    }

    private boolean canCompare(NavigationLocation fix, float accuracyMeters) {
        return previousFix != null && previousMatch != null && Objects.equals(previousFix.getProvider(), fix.getProvider())
                && Float.isFinite(accuracyMeters) && accuracyMeters >= 0f;
    }

    private static boolean isRecentNearbyMatch(long gap, PolylineIndex.Match match, double nearbyMeters) {
        return gap > 0L && gap <= MAX_GAP_MS && match.distanceToTrackMeters <= nearbyMeters;
    }

    @Nullable
    private PolylineIndex.Match matchNearProgress(int pointCount, PolylineIndex index, NavigationLocation fix,
            double travel, int minimumSegmentIndex) {
        double minimum = previousMatch.alongTrackMeters - travel;
        double maximum = previousMatch.alongTrackMeters + travel;
        int first = Math.max(previousMatch.segmentIndex, minimumSegmentIndex);
        int last = first;
        while (first > minimumSegmentIndex && index.distanceAtPointIndex(first) > minimum) {
            first--;
        }
        while (last < pointCount - 2 && index.distanceAtPointIndex(last + 1) <= maximum) {
            last++;
        }
        return index.findBestMatchInRange(new LatLon(fix.getLatitude(), fix.getLongitude()), first, last);
    }

    private double plausibleTravelMeters(NavigationLocation fix, long gap, double slackMeters) {
        double speed = Math.max(trustedSpeed(previousFix), trustedSpeed(fix));
        // A curved path can be longer than the displacement between fixes.
        return Math.max(previousFix.distanceTo(fix) * 1.5, speed * gap / 1000.0) + slackMeters;
    }

    private static double trustedSpeed(NavigationLocation fix) {
        float speed = NavigationAcquisitionQuality.trustworthyNativeSpeedMps(fix);
        return Float.isFinite(speed) ? speed : 0.0;
    }

    private record RetainedMatch(NavigationLocation fix, PolylineIndex.Match match) {}
}
