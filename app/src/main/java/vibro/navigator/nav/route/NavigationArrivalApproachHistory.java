package vibro.navigator.nav.route;

import androidx.annotation.Nullable;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.guidance.NavigationAcquisitionQuality;
import vibro.navigator.nav.guidance.NavigationArrivalConfirmation;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.route.NavigationRouteArrivalApproach.Sample;
import vibro.navigator.nav.route.NavigationRouteArrivalApproach.Target;
import vibro.navigator.nav.route.NavigationRouteMatchContinuity.ProgressWindow;

/** Keeps the verified approach separate from subsequent ambiguous projections and the arrival clock. */
final class NavigationArrivalApproachHistory {
    private static final long RECOVERY_GAP_MS = 65_000L;
    private static final double APPROACH_MARGIN_METERS = 125.0;
    private static final double APPROACH_TRAVEL_SECONDS = 20.0;
    private static final double POSITION_SLACK_METERS = 4.0;
    private static final double MAX_ROUTE_REACH_SLACK_METERS = 12.0;
    @Nullable private Approach anchor;
    private boolean jumpedIntoApproach;
    private boolean recovering;

    void reset() {
        anchor = null;
        jumpedIntoApproach = false;
        recovering = false;
    }

    void interrupt() {
        recovering = anchor != null;
    }

    boolean jumpedIntoApproach() {
        return jumpedIntoApproach;
    }

    boolean supports(Sample sample) {
        return recent(sample.fix()) && geometrySupportsTravel(sample, sample.road());
    }

    @Nullable
    PolylineIndex.Match recover(PolylineIndex index, Sample sample) {
        if (!recent(sample.fix())) {
            return null;
        }
        recovering |= !sample.connected();
        if (!recovering || !sample.insideTargetRadius()) {
            return null;
        }
        var terminal = projectApproach(index, sample.fix(), sample.target());
        return canRecover(sample, terminal) ? terminal : null;
    }

    private boolean canRecover(Sample sample, @Nullable PolylineIndex.Match terminal) {
        if (!sample.target().contains(terminal, sample.accuracy())) {
            return false;
        }
        var reach = ProgressWindow.betweenPositions(anchor.fix, anchor.match, sample.fix(),
                Math.min(sample.accuracy(), MAX_ROUTE_REACH_SLACK_METERS), RECOVERY_GAP_MS, anchor.speedMps);
        return fitsWithinPositionUncertainty(sample, terminal) && reach != null && reach.contains(terminal)
                && geometrySupportsTravel(sample, terminal);
    }

    @Nullable
    private static PolylineIndex.Match projectApproach(PolylineIndex index, NavigationLocation fix, Target target) {
        int first = Math.max(0, target.firstSegment());
        int start = target.lastApproachSegment();
        while (start > first && index.distanceAtPointIndex(start) > target.startMeters()) {
            start--;
        }
        var point = new LatLon(fix.getLatitude(), fix.getLongitude());
        return index.findBestMatchInRange(point, Math.max(first, start), target.lastApproachSegment());
    }

    private static boolean fitsWithinPositionUncertainty(Sample sample, PolylineIndex.Match match) {
        double positionAllowance = Math.max(sample.accuracy(), sample.fix().getAccuracy()) + POSITION_SLACK_METERS;
        return match.distanceToTrackMeters <= Math.max(positionAllowance, sample.nearest().distanceToTrackMeters + 1.0);
    }

    private boolean geometrySupportsTravel(Sample sample, PolylineIndex.Match match) {
        double progress = match.alongTrackMeters - anchor.match.alongTrackMeters;
        double displacement = anchor.fix.distanceTo(sample.fix());
        // Elapsed time can support a bend, but cannot prove traversal of a detour back to the same point.
        return progress >= -sample.accuracy() && progress <= displacement + bendAllowance(displacement)
                + Math.min(sample.accuracy(), MAX_ROUTE_REACH_SLACK_METERS);
    }

    void observe(Sample sample, double priorSpeedMps) {
        double speed = Math.max(priorSpeedMps, NavigationAcquisitionQuality.trustworthyNativeSpeedMps(sample.fix()));
        double start = sample.target().startMeters() - Math.max(APPROACH_MARGIN_METERS, speed * APPROACH_TRAVEL_SECONDS);
        if (!takesTargetApproach(sample, start)) {
            if (!stillNearApproach(sample)) {
                reset();
            }
        } else if (canExtendApproach(sample)) {
            jumpedIntoApproach = false;
            recovering = false;
            anchor = new Approach(new NavigationLocation(sample.fix()), sample.road(), speed);
        } else if (jumpedFromBefore(sample, start)) {
            jumpedIntoApproach = true;
        }
    }

    private boolean canExtendApproach(Sample sample) {
        var match = sample.road();
        if (sample.opposes(match) || match.distanceToTrackMeters > NavigationArrivalConfirmation.radiusMeters(sample.accuracy())) {
            return false;
        }
        return !jumpedIntoApproach && sample.advances(match)
                || supports(sample) && match.alongTrackMeters > anchor.match.alongTrackMeters + 0.5;
    }

    private boolean stillNearApproach(Sample sample) {
        // An overlapping road can stay selected after reacquisition. Don't renew the original
        // deadline or discard it while the verified approach still fits the observed position.
        return recent(sample.fix()) && sample.distanceToTarget() <= sample.target().alongTrackMeters()
                - anchor.match.alongTrackMeters + NavigationArrivalConfirmation.radiusMeters(sample.accuracy());
    }

    private static boolean jumpedFromBefore(Sample sample, double start) {
        return sample.window() != null && sample.window().anchor().alongTrackMeters < start && !sample.connected();
    }

    private static boolean takesTargetApproach(Sample sample, double start) {
        // An earlier street can cross the target exactly while a substantial detour remains.
        double direct = sample.distanceToTarget();
        return sample.road().alongTrackMeters >= start
                && Math.abs(sample.target().alongTrackMeters() - sample.road().alongTrackMeters) <= direct + bendAllowance(direct);
    }

    private static double bendAllowance(double distance) {
        return Math.max(15.0, distance * 0.55);
    }

    private boolean recent(NavigationLocation fix) {
        long gapMs = anchor == null ? 0 : fix.getElapsedRealtimeOrTimeMs() - anchor.fix.getElapsedRealtimeOrTimeMs();
        return gapMs > 0 && gapMs <= RECOVERY_GAP_MS;
    }

    private record Approach(NavigationLocation fix, PolylineIndex.Match match, double speedMps) { }
}
