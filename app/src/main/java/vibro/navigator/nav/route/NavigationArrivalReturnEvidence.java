package vibro.navigator.nav.route;

import java.util.Objects;

import androidx.annotation.Nullable;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.nav.guidance.NavigationAcquisitionQuality;
import vibro.navigator.nav.location.NavigationMotionState;
import vibro.navigator.nav.route.NavigationRouteArrivalApproach.Sample;

/** Distinguishes a return along a verified approach from stopping on an opposing road. */
final class NavigationArrivalReturnEvidence {
    private static final long MAX_RETURN_MS = 65_000L;
    private static final double MAX_OVERSHOOT_METERS = 35.0;
    private static final double MAX_CORRIDOR_OFFSET_METERS = 10.0;
    private static final double MAX_SIDE_CHANGE_METERS = 3.0;
    private static final double MAX_BEARING_CHANGE_DEGREES = 30.0;
    private static final double OTHER_ROAD_ADVANTAGE_METERS = 1.0;
    private static final double MIN_PASS_METERS = 3.0;
    private static final double MIN_RETURN_METERS = 4.0;
    private static final double NEAR_ADDRESS_METERS = 6.0;
    @Nullable private Passage passage;

    void reset() {
        passage = null;
    }

    @Nullable
    PolylineIndex.Match resolveReturn(PolylineIndex index, Sample sample, @Nullable PolylineIndex.Match match) {
        if (!observesReturn(sample, match)) {
            return null;
        }
        // The start of a loop or a crossing may be closer than the biased position on the
        // approach. Project onto the proven road without changing the general route match.
        var approach = NavigationArrivalApproachHistory.projectApproach(index, sample.fix(), sample.target());
        return sample.target().contains(approach, sample.accuracy()) && fitsApproach(sample, approach, passage.bearing)
                ? approach : null;
    }

    boolean observesReturn(Sample sample, @Nullable PolylineIndex.Match match) {
        long time = sample.fix().getElapsedRealtimeOrTimeMs();
        if (passage != null && !passage.isCurrent(sample, time)) {
            reset();
        }
        if (passage == null) {
            startPassage(sample, match, time);
            return false;
        }
        if (time <= passage.lastMs) {
            return false;
        }
        var position = Position.of(sample, passage.bearing);
        if (!followsCorridor(sample, position)) {
            reset();
            startPassage(sample, match, time);
            return false;
        }
        passage.lastMs = time;
        passage.farthestAlong = Math.max(passage.farthestAlong, position.along);
        return passage.farthestAlong >= MIN_PASS_METERS && passage.farthestAlong - position.along >= MIN_RETURN_METERS
                && Math.abs(position.along) <= NEAR_ADDRESS_METERS
                && NavigationAcquisitionQuality.trustworthyNativeSpeedMps(sample.fix()) == 0f;
    }

    private void startPassage(Sample sample, @Nullable PolylineIndex.Match match, long time) {
        if (!sample.target().contains(match, sample.accuracy()) || !isForwardApproach(sample, match)
                || !fitsApproach(sample, sample.nearest(), match.segmentBearingDegrees)) {
            return;
        }
        var position = Position.of(sample, match.segmentBearingDegrees);
        if (withinPositionAllowance(sample, position)) {
            passage = new Passage(sample.fix().getProvider(), time, match.segmentBearingDegrees, position);
        }
    }

    private static boolean isForwardApproach(Sample sample, PolylineIndex.Match match) {
        return sample.advances(match) && sample.aligns(match) && match.segmentIndex <= sample.target().lastApproachSegment()
                && sample.window().anchor().alongTrackMeters < sample.target().alongTrackMeters();
    }

    private boolean followsCorridor(Sample sample, Position position) {
        return withinPositionAllowance(sample, position) && Math.abs(position.side - passage.side) <= MAX_SIDE_CHANGE_METERS
                && !favorsAnotherRoad(sample, position);
    }

    private boolean favorsAnotherRoad(Sample sample, Position position) {
        var nearest = sample.nearest();
        if (fitsApproach(sample, nearest, passage.bearing)
                || nearest.distanceToTrackMeters + OTHER_ROAD_ADVANTAGE_METERS >= Math.abs(position.side)) {
            return false;
        }
        double angle = GeoMath.angularDiffDegrees(passage.bearing, nearest.segmentBearingDegrees);
        // A materially closer parallel road or a crossing the rider is actually following
        // contradicts the return. Merely projecting onto a crossing does not.
        return angle <= MAX_BEARING_CHANGE_DEGREES || angle >= 180 - MAX_BEARING_CHANGE_DEGREES || sample.aligns(nearest);
    }

    private static boolean fitsApproach(Sample sample, @Nullable PolylineIndex.Match match, double bearing) {
        return match != null && sample.target().atTargetProgress(match)
                && GeoMath.angularDiffDegrees(bearing, match.segmentBearingDegrees) <= MAX_BEARING_CHANGE_DEGREES;
    }

    private static boolean withinPositionAllowance(Sample sample, Position position) {
        double offsetAllowance = Math.min(MAX_CORRIDOR_OFFSET_METERS, sample.positionAllowance());
        return Math.abs(position.side) <= offsetAllowance && position.along >= -MAX_OVERSHOOT_METERS
                && position.along <= MAX_OVERSHOOT_METERS;
    }

    private record Position(double along, double side) {
        static Position of(Sample sample, double approachBearing) {
            var target = sample.target().point();
            var fix = sample.fix();
            // Along-track matches clamp at the end of the road shape. Use signed displacement
            // so that a fix past the address is distinguishable from a fix at the address.
            double angle = Math.toRadians(GeoMath.bearingDegrees(target.lat, target.lon, fix.getLatitude(),
                    fix.getLongitude()) - approachBearing);
            double distance = sample.distanceToTarget();
            return new Position(distance * Math.cos(angle), distance * Math.sin(angle));
        }
    }

    private static final class Passage {
        final String provider;
        final long startedMs;
        final double bearing;
        final double side;
        long lastMs;
        double farthestAlong;

        Passage(String provider, long time, double bearing, Position position) {
            this.provider = provider;
            startedMs = time;
            this.bearing = bearing;
            side = position.side;
            lastMs = time;
            farthestAlong = position.along;
        }

        boolean isCurrent(Sample sample, long time) {
            return Objects.equals(provider, sample.fix().getProvider()) && time - startedMs <= MAX_RETURN_MS
                    && time - lastMs <= NavigationMotionState.MAX_EVIDENCE_AGE_MS;
        }
    }
}
