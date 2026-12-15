package vibro.navigator.nav.route;

import java.util.Objects;

import androidx.annotation.Nullable;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.guidance.NavigationAcquisitionQuality;
import vibro.navigator.nav.guidance.NavigationRouteProgressTracker;
import vibro.navigator.nav.location.NavigationLocation;

/** Resolves ambiguous nearest matches at folds in the route using recent physical travel. */
public final class NavigationRouteMatchContinuity {
    private static final double MAX_NEARBY_MATCH_METERS = 12.0;
    private final long maximumGapMs;
    @Nullable private NavigationLocation previousFix;
    @Nullable private PolylineIndex.Match previousMatch;
    @Nullable private RetainedMatch retainedMatch;
    private boolean previousProgressConnected;
    private double previousProgressSpeedMps;

    NavigationRouteMatchContinuity() {
        this(5_000L);
    }

    private NavigationRouteMatchContinuity(long maximumGapMs) {
        this.maximumGapMs = maximumGapMs;
    }

    static NavigationRouteMatchContinuity forRoute(boolean roundTrip) {
        return roundTrip
                ? new NavigationRouteMatchContinuity(NavigationRouteProgressTracker.MAX_DIRECTION_PROGRESS_SAMPLE_AGE_MS)
                : new NavigationRouteMatchContinuity();
    }

    public void reset() {
        previousFix = null;
        previousMatch = null;
        retainedMatch = null;
        previousProgressConnected = false;
        previousProgressSpeedMps = 0.0;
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
            previousProgressConnected = connectsToPreviousMatch(fix, match);
            previousProgressSpeedMps = previousProgressConnected ? progressSpeedMps(fix, match) : 0.0;
            previousFix = new NavigationLocation(fix);
            previousMatch = match;
        }
    }

    public PolylineIndex.Match resolveRoadMatch(GeoJsonRoute route, PolylineIndex index, NavigationLocation fix,
            PolylineIndex.Match nearest, float accuracyMeters, int minimumSegmentIndex, @Nullable Double actualBearing) {
        var local = Float.isFinite(accuracyMeters) && accuracyMeters >= 0f
                ? resolve(route, index, fix, nearest, accuracyMeters, Math.max(0, minimumSegmentIndex), actualBearing)
                : nearest;
        if (NavigationRouteBearingAmbiguity.courseFavorsNearest(nearest, local, actualBearing)) {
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

    private PolylineIndex.Match resolve(GeoJsonRoute route, PolylineIndex index, NavigationLocation fix,
            PolylineIndex.Match nearest, float accuracyMeters, int minimumSegmentIndex,
            @Nullable Double actualBearing) {
        double nearbyMeters = Math.min(MAX_NEARBY_MATCH_METERS, Math.max(5.0, accuracyMeters + 3.0));
        if (nearest.distanceToTrackMeters > nearbyMeters) {
            return nearest;
        }
        var position = new LatLon(fix.getLatitude(), fix.getLongitude());
        // An overlapping projection can place both observations on the approach side of the U-turn.
        double retraceAllowance = nearbyMeters + Math.min(nearbyMeters, accuracyMeters);
        var retraceWindow = recentProgressWindow(fix, retraceAllowance,
                NavigationRouteProgressTracker.MAX_DIRECTION_PROGRESS_SAMPLE_AGE_MS, previousProgressSpeedMps);
        var retrace = NavigationRouteRetraceMatch.find(route, index, position, nearest, retraceWindow,
                minimumSegmentIndex, actualBearing);
        if (retrace != null) {
            return retrace;
        }
        var window = recentProgressWindow(fix, nearbyMeters, maximumGapMs);
        var local = window == null || window.contains(nearest) ? nearest
                : window.retainLocalMatch(route, index, position, nearest, minimumSegmentIndex, nearbyMeters);
        return NavigationRouteRetraceMatch.prefersNearest(route, index, nearest, local, retraceWindow, actualBearing)
                ? nearest : local;
    }

    boolean connectsToPreviousMatch(NavigationLocation fix, PolylineIndex.Match match) {
        var window = recentProgressWindow(fix, MAX_NEARBY_MATCH_METERS, maximumGapMs);
        return window != null && window.contains(match);
    }

    boolean approachedFromBefore(double startMeters) {
        return previousProgressConnected && previousMatch.alongTrackMeters < startMeters;
    }

    @Nullable
    ProgressWindow recentProgressWindow(NavigationLocation fix, double positionAllowance, long maximumGapMs) {
        return recentProgressWindow(fix, positionAllowance, maximumGapMs, 0.0);
    }

    @Nullable
    private ProgressWindow recentProgressWindow(NavigationLocation fix, double positionAllowance, long maximumGapMs,
            double progressSpeedMps) {
        if (previousFix == null || previousMatch == null || !Objects.equals(previousFix.getProvider(), fix.getProvider())) {
            return null;
        }
        long gap = fix.getElapsedRealtimeOrTimeMs() - previousFix.getElapsedRealtimeOrTimeMs();
        return gap > 0L && gap <= maximumGapMs
                ? new ProgressWindow(previousMatch, plausibleTravelMeters(fix, gap, positionAllowance,
                        progressSpeedMps)) : null;
    }

    private double plausibleTravelMeters(NavigationLocation fix, long gap, double slackMeters, double progressSpeedMps) {
        double nativeSpeed = Math.max(NavigationAcquisitionQuality.trustworthyNativeSpeedMps(previousFix),
                NavigationAcquisitionQuality.trustworthyNativeSpeedMps(fix));
        double speed = Math.max(nativeSpeed, progressSpeedMps);
        // A curved path can be longer than the displacement between fixes.
        return Math.max(previousFix.distanceTo(fix) * 1.5, speed * gap / 1000.0) + slackMeters;
    }

    private double progressSpeedMps(NavigationLocation fix, PolylineIndex.Match match) {
        double progress = match.alongTrackMeters - previousMatch.alongTrackMeters;
        long gap = fix.getElapsedRealtimeOrTimeMs() - previousFix.getElapsedRealtimeOrTimeMs();
        // A trustworthy retrace can cover more road than the direct displacement across its apex.
        double displacement = previousFix.distanceTo(fix);
        return Math.max(0.0, Math.min(progress, displacement) * 1000.0 / gap);
    }

    record ProgressWindow(PolylineIndex.Match anchor, double travelMeters) {
        boolean contains(PolylineIndex.Match match) {
            return Math.abs(match.alongTrackMeters - anchor.alongTrackMeters) <= travelMeters;
        }

        int firstSegment(PolylineIndex index, int minimumSegmentIndex) {
            double minimum = anchor.alongTrackMeters - travelMeters;
            int first = Math.max(anchor.segmentIndex, minimumSegmentIndex);
            while (first > minimumSegmentIndex && index.distanceAtPointIndex(first) > minimum) {
                first--;
            }
            return first;
        }

        int lastSegment(GeoJsonRoute route, PolylineIndex index, int minimumSegmentIndex) {
            double maximum = anchor.alongTrackMeters + travelMeters;
            int last = Math.max(anchor.segmentIndex, minimumSegmentIndex);
            while (last < route.track.size() - 2 && index.distanceAtPointIndex(last + 1) <= maximum) {
                last++;
            }
            return last;
        }

        private PolylineIndex.Match retainLocalMatch(GeoJsonRoute route, PolylineIndex index, LatLon position,
                PolylineIndex.Match nearest, int minimumSegmentIndex, double nearbyMeters) {
            PolylineIndex.Match local = null;
            int last = lastSegment(route, index, minimumSegmentIndex);
            for (int i = firstSegment(index, minimumSegmentIndex); i <= last; i++) {
                var candidate = index.findBestMatchInRange(position, i, i);
                if (candidate != null && contains(candidate) && isCloser(candidate, local)) {
                    local = candidate;
                }
            }
            return local != null && local.distanceToTrackMeters <= nearbyMeters ? local : nearest;
        }

        private static boolean isCloser(PolylineIndex.Match candidate, @Nullable PolylineIndex.Match best) {
            return best == null || candidate.distanceToTrackMeters < best.distanceToTrackMeters;
        }
    }

    private record RetainedMatch(NavigationLocation fix, PolylineIndex.Match match) {}
}
