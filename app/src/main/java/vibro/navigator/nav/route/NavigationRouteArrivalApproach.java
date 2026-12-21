package vibro.navigator.nav.route;

import androidx.annotation.Nullable;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.guidance.NavigationArrivalConfirmation;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;
import vibro.navigator.nav.route.NavigationRouteMatchContinuity.ProgressWindow;

/** Selects arrival geometry without changing the road match or confirming the stop. */
public final class NavigationRouteArrivalApproach {
    private static final double TARGET_WINDOW_METERS = 25.0;
    private static final double POSITION_SLACK_METERS = 4.0;
    private final NavigationArrivalApproachHistory history = new NavigationArrivalApproachHistory();
    private final NavigationArrivalCourseEvidence courseEvidence = new NavigationArrivalCourseEvidence();
    private final NavigationArrivalReturnEvidence returnEvidence = new NavigationArrivalReturnEvidence();
    @Nullable private TerminalCandidate terminalCandidate;
    private boolean established;

    public void reset() {
        interrupt();
        history.reset();
        courseEvidence.clear();
        returnEvidence.reset();
    }

    public void interrupt() {
        established = false;
        terminalCandidate = null;
        history.interrupt();
    }

    public record Target(LatLon point, double alongTrackMeters, int firstSegment, int lastApproachSegment) {
        double startMeters() {
            return Math.max(0, alongTrackMeters - TARGET_WINDOW_METERS);
        }

        public boolean contains(@Nullable PolylineIndex.Match match, float accuracy) {
            return match != null && atTargetProgress(match)
                    && match.distanceToTrackMeters <= NavigationArrivalConfirmation.radiusMeters(accuracy);
        }

        boolean atTargetProgress(PolylineIndex.Match match) {
            return match.segmentIndex >= firstSegment
                    && Math.abs(alongTrackMeters - match.alongTrackMeters) <= TARGET_WINDOW_METERS;
        }
    }

    @Nullable
    public PolylineIndex.Match arrivalMatch(PolylineIndex index, NavigationRouteMatchContinuity continuity,
            NavigationLocation fix, PolylineIndex.Match nearest, PolylineIndex.Match roadMatch,
            float accuracy, long nowMs, Target target, @Nullable Double course) {
        if (!NavigationMotionState.isFresh(fix.getElapsedRealtimeOrTimeMs(), nowMs)
                || !NavigationArrivalConfirmation.hasUsableAccuracy(fix, accuracy)) {
            interrupt();
            return null;
        }
        var sample = new Sample(fix, nearest, roadMatch, accuracy, target, course, continuity.connectionWindow(fix));
        var match = resolveApproach(index, sample, continuity);
        var returned = returnEvidence.resolveReturn(index, sample, match);
        return courseEvidence.eligibleMatch(sample, returned == null ? match : returned, returned != null);
    }

    @Nullable
    private PolylineIndex.Match resolveApproach(PolylineIndex index, Sample sample, NavigationRouteMatchContinuity continuity) {
        if (sample.supportsPassageOfStop()) {
            return sample.nearest;
        }
        var recovered = history.recover(index, sample);
        return recovered != null ? recovered : matchedApproach(sample, continuity);
    }

    @Nullable
    private PolylineIndex.Match matchedApproach(Sample sample, NavigationRouteMatchContinuity continuity) {
        double start = sample.target.startMeters();
        boolean followsCandidate = terminalCandidate != null && terminalCandidate.followedBy(sample);
        var match = resolveTargetMatch(sample, followsCandidate, continuity.approachedFromBefore(start));
        if (match == sample.road) {
            history.observe(sample, continuity.previousProgressSpeedMps());
        }
        terminalCandidate = sample.nearbyTerminalEntry()
                ? new TerminalCandidate(new NavigationLocation(sample.fix), sample.road) : null;
        return match;
    }

    private PolylineIndex.Match resolveTargetMatch(Sample sample, boolean followsCandidate, boolean arrivedFromApproach) {
        double start = sample.target.startMeters();
        if (sample.road.alongTrackMeters < start) {
            established = false;
            return sample.road;
        }
        established = followsCandidate || sample.connected() && !history.jumpedIntoApproach()
                && (established || arrivedFromApproach);
        return sample.nearest.alongTrackMeters >= start || established || history.supports(sample)
                ? sample.road : sample.nearest;
    }

    private record TerminalCandidate(NavigationLocation fix, PolylineIndex.Match match) {
        boolean followedBy(Sample sample) {
            var travel = ProgressWindow.between(fix, match, sample.fix, sample.accuracy,
                    NavigationMotionState.MAX_EVIDENCE_AGE_MS, 0.0);
            return travel != null && travel.contains(sample.road) && !sample.opposes(sample.road)
                    && sample.road.alongTrackMeters > match.alongTrackMeters + 1.0;
        }
    }

    record Sample(NavigationLocation fix, PolylineIndex.Match nearest, PolylineIndex.Match road, float accuracy,
            Target target, @Nullable Double course, @Nullable ProgressWindow window) {
        boolean connected() {
            return window != null && window.contains(road);
        }

        boolean advances(PolylineIndex.Match match) {
            return window != null && window.contains(match) && match.alongTrackMeters > window.anchor().alongTrackMeters + 0.5;
        }

        boolean supportsPassageOfStop() {
            // Guidance still stops at the waypoint barrier. A plausible outgoing projection can
            // finish the independent arrival clock while the guidance cap is still in effect.
            return nearest.alongTrackMeters > target.alongTrackMeters && target.contains(nearest, accuracy)
                    && window != null && window.anchor().alongTrackMeters >= target.startMeters()
                    && window.contains(nearest) && !opposes(nearest);
        }

        boolean nearbyTerminalEntry() {
            // Allow a second, advancing fix to corroborate a tight bend where the first, closest
            // projection was just beyond the travel window and the inferred course still lagged.
            return window != null && target.contains(road, accuracy) && favorsApproach()
                    && road.alongTrackMeters > window.anchor().alongTrackMeters
                    && road.alongTrackMeters - window.anchor().alongTrackMeters <= window.travelMeters() + accuracy + 3.0;
        }

        private boolean favorsApproach() {
            // With short opposing parallel streets, drift may favor the earlier road geometrically
            // even after the rider has reversed course and is advancing on the approach.
            return nearest.segmentIndex == road.segmentIndex || opposes(nearest) && aligns(road);
        }

        boolean aligns(PolylineIndex.Match match) {
            return course != null && GeoMath.angularDiffDegrees(course, match.segmentBearingDegrees) <= 60.0;
        }

        boolean opposes(PolylineIndex.Match match) {
            return course != null && GeoMath.angularDiffDegrees(course, match.segmentBearingDegrees) >= 135.0;
        }

        boolean insideTargetRadius() {
            return distanceToTarget() <= NavigationArrivalConfirmation.radiusMeters(accuracy);
        }

        double positionAllowance() {
            return Math.max(accuracy, fix.getAccuracy()) + POSITION_SLACK_METERS;
        }

        double distanceToTarget() {
            return GeoMath.distanceMeters(fix.getLatitude(), fix.getLongitude(), target.point.lat, target.point.lon);
        }
    }
}
