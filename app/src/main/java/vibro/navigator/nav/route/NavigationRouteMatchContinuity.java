package vibro.navigator.nav.route;

import java.util.Objects;

import androidx.annotation.Nullable;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.guidance.NavigationAcquisitionQuality;
import vibro.navigator.nav.location.NavigationLocation;

/** Resolves ambiguous nearest matches at folds in the route using recent physical travel. */
public final class NavigationRouteMatchContinuity {
    private static final long MAX_GAP_MS = 5_000L;
    private static final double MAX_NEARBY_MATCH_METERS = 12.0;
    private static final double POSITION_ADVANTAGE_METERS = 3.0;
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
            PolylineIndex.Match nearest, float accuracyMeters, int minimumSegmentIndex, @Nullable Double actualBearing) {
        var local = Float.isFinite(accuracyMeters) && accuracyMeters >= 0f
                ? resolve(route.track.size(), index, fix, nearest, accuracyMeters, Math.max(0, minimumSegmentIndex))
                : nearest;
        if (courseFavorsNearest(nearest, local, actualBearing)) {
            retainedMatch = null;
            return nearest;
        }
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
        double nearbyMeters = Math.min(MAX_NEARBY_MATCH_METERS, Math.max(5.0, accuracyMeters + 3.0));
        ProgressWindow window = recentProgressWindow(fix, nearbyMeters, MAX_GAP_MS);
        if (window == null || nearest.distanceToTrackMeters > nearbyMeters || window.contains(nearest)) {
            return nearest;
        }
        var local = matchNearProgress(pointCount, index, fix, window, minimumSegmentIndex);
        return local != null && local.distanceToTrackMeters <= nearbyMeters
                && window.contains(local) ? local : nearest;
    }

    private static boolean courseFavorsNearest(PolylineIndex.Match nearest, PolylineIndex.Match local,
            @Nullable Double actualBearing) {
        return actualBearing != null
                && nearest.distanceToTrackMeters + POSITION_ADVANTAGE_METERS < local.distanceToTrackMeters
                && NavigationRouteBearingAmbiguity.headingMatches(actualBearing, nearest.segmentBearingDegrees)
                && GeoMath.angularDiffDegrees(actualBearing, local.segmentBearingDegrees) >= 90.0;
    }

    @Nullable
    ProgressWindow recentProgressWindow(NavigationLocation fix, double positionAllowance, long maximumGapMs) {
        if (previousFix == null || previousMatch == null || !Objects.equals(previousFix.getProvider(), fix.getProvider())) {
            return null;
        }
        long gap = fix.getElapsedRealtimeOrTimeMs() - previousFix.getElapsedRealtimeOrTimeMs();
        return gap > 0L && gap <= maximumGapMs
                ? new ProgressWindow(previousMatch, plausibleTravelMeters(fix, gap, positionAllowance)) : null;
    }

    @Nullable
    private PolylineIndex.Match matchNearProgress(int pointCount, PolylineIndex index, NavigationLocation fix,
            ProgressWindow window, int minimumSegmentIndex) {
        double minimum = window.anchor.alongTrackMeters - window.travelMeters;
        double maximum = window.anchor.alongTrackMeters + window.travelMeters;
        int first = Math.max(window.anchor.segmentIndex, minimumSegmentIndex);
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

    record ProgressWindow(PolylineIndex.Match anchor, double travelMeters) {
        boolean contains(PolylineIndex.Match match) {
            return Math.abs(match.alongTrackMeters - anchor.alongTrackMeters) <= travelMeters;
        }
    }

    private record RetainedMatch(NavigationLocation fix, PolylineIndex.Match match) {}
}
