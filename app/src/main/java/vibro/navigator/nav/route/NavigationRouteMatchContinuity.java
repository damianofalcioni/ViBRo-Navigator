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
    private final NavigationRouteRetraceContinuity retraceMatch = new NavigationRouteRetraceContinuity();
    @Nullable private NavigationLocation previousFix;
    @Nullable private PolylineIndex.Match previousMatch;
    @Nullable private RetainedMatch retainedMatch;
    private boolean previousProgressConnected;
    private double previousProgressSpeedMps;
    private final NavigationRoadForwardEvidence forwardEvidence = new NavigationRoadForwardEvidence();
    private final NavigationRoadMatchRecovery recovery = new NavigationRoadMatchRecovery();
    private boolean roadMatchReanchored;

    NavigationRouteMatchContinuity(boolean roundTrip) {
        maximumGapMs = roundTrip ? NavigationRouteProgressTracker.MAX_DIRECTION_PROGRESS_SAMPLE_AGE_MS : 5_000L;
    }

    public void reset() {
        interrupt();
        retraceMatch.reset();
    }

    void pause() {
        interrupt();
        retraceMatch.pause();
    }

    private void interrupt() {
        previousFix = null;
        previousMatch = null;
        retainedMatch = null;
        previousProgressConnected = false;
        previousProgressSpeedMps = 0.0;
        forwardEvidence.reset();
        recovery.reset();
        roadMatchReanchored = false;
    }

    public void rememberIfTrusted(NavigationLocation fix, PolylineIndex.Match match, boolean fresh,
            boolean stableOnRouteSample) {
        if (fresh && stableOnRouteSample) {
            remember(fix, match);
        }
    }

    void remember(NavigationLocation fix, PolylineIndex.Match match) {
        if (ProgressWindow.isNewObservation(previousFix, fix)) {
            var window = connectionWindow(fix);
            boolean connected = window != null && window.contains(match);
            recovery.rememberIfDisplaced(previousFix, previousMatch, previousProgressSpeedMps,
                    previousProgressConnected && !connected);
            previousProgressConnected = connected;
            previousProgressSpeedMps = connected ? progressSpeedMps(fix, match) : 0.0;
            previousFix = new NavigationLocation(fix);
            previousMatch = match;
            retraceMatch.remember(previousFix, match);
        }
    }

    public PolylineIndex.Match resolveRoadMatch(GeoJsonRoute route, PolylineIndex index, NavigationLocation fix,
            PolylineIndex.Match nearest, float accuracyMeters, int minimumSegmentIndex, @Nullable Double actualBearing) {
        return resolveRoadMatch(route, index, fix, nearest, accuracyMeters, minimumSegmentIndex,
                route.track.size() - 2, actualBearing);
    }

    public PolylineIndex.Match resolveRoadMatch(GeoJsonRoute route, PolylineIndex index, NavigationLocation fix,
            PolylineIndex.Match nearest, float accuracyMeters, int minimumSegmentIndex, int maximumSegmentIndex,
            @Nullable Double actualBearing) {
        return resolveRoadMatch(route, index, fix, nearest, accuracyMeters, minimumSegmentIndex, maximumSegmentIndex,
                actualBearing, null);
    }

    public PolylineIndex.Match resolveRoadMatch(GeoJsonRoute route, PolylineIndex index, NavigationLocation fix,
            PolylineIndex.Match nearest, float accuracyMeters, int minimumSegmentIndex, int maximumSegmentIndex,
            @Nullable Double actualBearing, @Nullable NavigationLocation selectedLocation) {
        var bounds = new SegmentBounds(Math.max(0, minimumSegmentIndex),
                Math.min(maximumSegmentIndex, route.track.size() - 2));
        var eligible = bounds.eligibleNearest(index, fix, nearest);
        var local = Float.isFinite(accuracyMeters) && accuracyMeters >= 0f
                ? resolve(route, index, fix, eligible, accuracyMeters, bounds, actualBearing) : eligible;
        roadMatchReanchored = recovery.shouldReanchor(fix, eligible, local, accuracyMeters, actualBearing);
        var resolved = roadMatchReanchored
                || NavigationRouteBearingAmbiguity.courseFavorsNearest(eligible, local, actualBearing) ? eligible : local;
        var forward = forwardEvidence.resolve(index, fix, selectedLocation, resolved, bounds, accuracyMeters);
        roadMatchReanchored |= forward != resolved;
        resolved = forward;
        recovery.checkForCompetingLeg(index, fix, resolved, bounds, accuracyMeters, selectedLocation, actualBearing);
        retraceMatch.observeProviderHandover(fix, resolved, accuracyMeters);
        return retainForObservation(fix, nearest, resolved);
    }

    public void rememberReanchor(NavigationLocation fix, PolylineIndex.Match match) {
        if (roadMatchReanchored) {
            remember(fix, match);
        }
    }

    public long roadVerificationDeadline(long deadlineMs, long nowMs, boolean bearingPending) {
        return recovery.verificationDeadline(deadlineMs, nowMs, bearingPending);
    }

    public double bearingAccuracy(double filteredAccuracy) {
        return recovery.bearingAccuracy(filteredAccuracy);
    }

    public boolean supportsForwardThroughTurn(NavigationLocation fix) {
        return forwardEvidence.supportsForwardThroughTurn(fix);
    }

    public boolean roadMatchReanchored() {
        return roadMatchReanchored;
    }

    @Nullable
    public PolylineIndex.Match retainedRoadMatch(NavigationLocation fix) {
        // A provider can correct its position at the same timestamp. Share only the evaluated observation.
        return retainedMatch != null && retainedMatch.fix == fix ? retainedMatch.match : null;
    }

    private PolylineIndex.Match resolve(GeoJsonRoute route, PolylineIndex index, NavigationLocation fix,
            PolylineIndex.Match nearest, float accuracyMeters, SegmentBounds bounds,
            @Nullable Double actualBearing) {
        double nearbyMeters = Math.min(MAX_NEARBY_MATCH_METERS, Math.max(5.0, accuracyMeters + 3.0));
        if (nearest.distanceToTrackMeters > nearbyMeters) {
            return nearest;
        }
        var position = new LatLon(fix.getLatitude(), fix.getLongitude());
        var window = recentProgressWindow(fix, nearbyMeters, maximumGapMs, 0.0);
        var retained = window == null || window.contains(nearest) ? nearest
                : window.retainLocalMatch(index, position, nearest, bounds, nearbyMeters);
        var local = NavigationRoundaboutDepartureMatch.resolve(route, index, fix, nearest, retained, accuracyMeters,
                actualBearing, window);
        return retraceMatch.resolve(route, index, fix, nearest, local, bounds, accuracyMeters, nearbyMeters,
                window == null, actualBearing, this);
    }

    public PolylineIndex.Match resolveReacquiredRoadMatch(GeoJsonRoute route, PolylineIndex index, NavigationLocation fix,
            PolylineIndex.Match nearest, float accuracyMeters, int minimumSegmentIndex, int maximumSegmentIndex) {
        var bounds = new SegmentBounds(Math.max(0, minimumSegmentIndex),
                Math.min(maximumSegmentIndex, route.track.size() - 2));
        double nearbyMeters = Math.min(MAX_NEARBY_MATCH_METERS, Math.max(5.0, accuracyMeters + 3.0));
        var eligible = bounds.eligibleNearest(index, fix, nearest);
        var resolved = retraceMatch.retainDuringReacquisition(route, index, fix, eligible, bounds, nearbyMeters, this);
        interrupt();
        retraceMatch.seedReacquisition(fix, resolved, accuracyMeters);
        return retainForObservation(fix, nearest, resolved);
    }

    private PolylineIndex.Match retainForObservation(NavigationLocation fix, PolylineIndex.Match nearest,
            PolylineIndex.Match resolved) {
        retainedMatch = resolved == nearest ? null : new RetainedMatch(fix, resolved);
        return resolved;
    }

    @Nullable
    ProgressWindow connectionWindow(NavigationLocation fix) {
        return recentProgressWindow(fix, MAX_NEARBY_MATCH_METERS, maximumGapMs, 0.0);
    }

    boolean approachedFromBefore(double startMeters) {
        return previousProgressConnected && previousMatch.alongTrackMeters < startMeters;
    }

    @Nullable
    ProgressWindow recentProgressWindow(NavigationLocation fix, double positionAllowance, long maximumGapMs,
            double progressSpeedMps) {
        return ProgressWindow.between(previousFix, previousMatch, fix, positionAllowance, maximumGapMs,
                progressSpeedMps);
    }

    double previousProgressSpeedMps() {
        return previousProgressSpeedMps;
    }

    private double progressSpeedMps(NavigationLocation fix, PolylineIndex.Match match) {
        double progress = match.alongTrackMeters - previousMatch.alongTrackMeters;
        long gap = fix.getElapsedRealtimeOrTimeMs() - previousFix.getElapsedRealtimeOrTimeMs();
        // A trustworthy retrace can cover more road than the direct displacement across its apex.
        double displacement = previousFix.distanceTo(fix);
        return Math.max(0.0, Math.min(progress, displacement) * 1000.0 / gap);
    }

    record ProgressWindow(PolylineIndex.Match anchor, double travelMeters) {
        static boolean isNewObservation(@Nullable NavigationLocation previous, NavigationLocation fix) {
            return previous == null || fix.getElapsedRealtimeOrTimeMs() > previous.getElapsedRealtimeOrTimeMs()
                    || !Objects.equals(previous.getProvider(), fix.getProvider());
        }

        @Nullable
        static ProgressWindow between(@Nullable NavigationLocation previousFix, @Nullable PolylineIndex.Match previousMatch,
                NavigationLocation fix, double allowance, long maximumGapMs, double progressSpeedMps) {
            if (previousFix == null || previousMatch == null
                    || !Objects.equals(previousFix.getProvider(), fix.getProvider())) {
                return null;
            }
            return betweenPositions(previousFix, previousMatch, fix, allowance, maximumGapMs, progressSpeedMps);
        }

        @Nullable
        static ProgressWindow afterPause(@Nullable NavigationLocation previousFix, @Nullable PolylineIndex.Match previousMatch,
                NavigationLocation fix, double allowance, long maximumGapMs) {
            var window = between(previousFix, previousMatch, fix, allowance, maximumGapMs, 0.0);
            return window == null ? null : new ProgressWindow(window.anchor, previousFix.distanceTo(fix) * 1.5 + allowance);
        }

        @Nullable
        static ProgressWindow betweenPositions(NavigationLocation previousFix, PolylineIndex.Match previousMatch,
                NavigationLocation fix, double allowance, long maximumGapMs, double progressSpeedMps) {
            long gap = fix.getElapsedRealtimeOrTimeMs() - previousFix.getElapsedRealtimeOrTimeMs();
            return gap > 0 && gap <= maximumGapMs
                    ? new ProgressWindow(previousMatch, plausibleTravelMeters(previousFix, fix, gap, allowance,
                            progressSpeedMps)) : null;
        }

        private static double plausibleTravelMeters(NavigationLocation anchor, NavigationLocation fix, long gap,
                double slackMeters, double progressSpeedMps) {
            double nativeSpeed = Math.max(NavigationAcquisitionQuality.trustworthyNativeSpeedMps(anchor),
                    NavigationAcquisitionQuality.trustworthyNativeSpeedMps(fix));
            double speed = Math.max(nativeSpeed, progressSpeedMps);
            // A curved path can be longer than the displacement between fixes.
            return Math.max(anchor.distanceTo(fix) * 1.5, speed * gap / 1000.0) + slackMeters;
        }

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

        int lastSegment(PolylineIndex index, SegmentBounds bounds) {
            double maximum = anchor.alongTrackMeters + travelMeters;
            int last = Math.min(Math.max(anchor.segmentIndex, bounds.first), bounds.last);
            while (last < bounds.last && index.distanceAtPointIndex(last + 1) <= maximum) {
                last++;
            }
            return last;
        }

        PolylineIndex.Match retainLocalMatch(PolylineIndex index, LatLon position,
                PolylineIndex.Match nearest, SegmentBounds bounds, double nearbyMeters) {
            var local = closestReachableMatch(index, position, bounds, nearbyMeters);
            return local == null ? nearest : local;
        }

        @Nullable
        PolylineIndex.Match closestReachableMatch(PolylineIndex index, LatLon position, SegmentBounds bounds,
                double nearbyMeters) {
            PolylineIndex.Match local = null;
            int last = lastSegment(index, bounds);
            for (int i = firstSegment(index, bounds.first); i <= last; i++) {
                var candidate = index.findBestMatchInRange(position, i, i);
                if (candidate != null && contains(candidate) && isCloser(candidate, local)) {
                    local = candidate;
                }
            }
            return local != null && local.distanceToTrackMeters <= nearbyMeters ? local : null;
        }

        private static boolean isCloser(PolylineIndex.Match candidate, @Nullable PolylineIndex.Match best) {
            return best == null || candidate.distanceToTrackMeters < best.distanceToTrackMeters;
        }
    }

    record SegmentBounds(int first, int last) {
        private PolylineIndex.Match eligibleNearest(PolylineIndex index, NavigationLocation fix,
                PolylineIndex.Match nearest) {
            if (nearest.segmentIndex <= last) {
                return nearest;
            }
            var bounded = index.findBestMatchInRange(new LatLon(fix.getLatitude(), fix.getLongitude()), first, last);
            return bounded != null ? bounded : nearest;
        }
    }

    private record RetainedMatch(NavigationLocation fix, PolylineIndex.Match match) {}
}
