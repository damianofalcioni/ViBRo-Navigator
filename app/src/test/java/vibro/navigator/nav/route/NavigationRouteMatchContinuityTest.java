package vibro.navigator.nav.route;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import java.util.List;

import org.junit.Test;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.guidance.NavigationRouteProgressTracker.DirectionAssessment;
import vibro.navigator.nav.guidance.NavigationRouteProgressTracker.DirectionStatus;
import vibro.navigator.nav.location.NavigationLocation;

public class NavigationRouteMatchContinuityTest {
    private static final double DEGREES_PER_METER = 0.000009;
    private static final String GPS_PROVIDER = "gps";
    private static final String FUSED_PROVIDER = "fused";

    @Test
    public void plannedTurnaroundUsesTheReachableReturnOnTheSameRoad() {
        var route = retracedRoad();
        var index = new PolylineIndex(route.track);
        var continuity = new NavigationRouteMatchContinuity(false);
        continuity.remember(fix(GPS_PROVIDER, 96, 0, 1_000), index.match(point(96, 0), -1));
        for (int step = 1; step <= 3; step++) {
            double east = 100 - 5 * step;
            var report = fix(GPS_PROVIDER, east, 0, 1_000L + step * 1_000L);
            // Either projection can win the nearest-distance tie. Exercise the outbound choice.
            var nearest = index.findBestMatchInRange(point(east, 0), 0, 0);
            var returnMatch = continuity.resolveRoadMatch(route, index, report, nearest, 5f, -1, 270.0);
            assertEquals(1, returnMatch.segmentIndex);
            assertSame(returnMatch, continuity.retainedRoadMatch(report));
            continuity.remember(report, returnMatch);
        }
    }

    @Test
    public void outboundCourseResolvesSameRoadTieAfterAnEightSecondFixInterval() {
        var route = retracedRoad();
        var index = new PolylineIndex(route.track);
        var continuity = new NavigationRouteMatchContinuity(false);
        continuity.remember(fix(GPS_PROVIDER, 30, 0, 1_000), index.findBestMatchInRange(point(30, 0), 0, 0));

        var nearest = index.findBestMatchInRange(point(54, 2), 1, 1);
        var report = fix(GPS_PROVIDER, 54, 2, 9_000);
        assertEquals(0, continuity.resolveRoadMatch(route, index, report, nearest, 5f, -1, 90.0).segmentIndex);
        assertSame(nearest, continuity.resolveRoadMatch(route, index, fix("network", 54, 2, 9_000),
                nearest, 5f, -1, 90.0));
    }

    @Test
    public void plannedRetraceKeepsTheReachableLegThroughASparseFixOrReacquisition() {
        var route = retracedRoad();
        var index = new PolylineIndex(route.track);
        var continuity = new NavigationRouteMatchContinuity(false);
        var outbound = index.findBestMatchInRange(point(25, 0), 0, 0);
        var returning = index.findBestMatchInRange(point(37, 0), 1, 1);
        var report = fix(GPS_PROVIDER, 37, 0, 13_000);
        report.setSpeed(1f);
        var anchor = fix(GPS_PROVIDER, 25, 0, 1_000);
        anchor.setSpeed(1f);
        continuity.remember(anchor, outbound);

        assertEquals(0, continuity.resolveRoadMatch(route, index, report, returning, 5f, 0, null).segmentIndex);
        assertEquals(0, continuity.resolveReacquiredRoadMatch(route, index, report, returning, 5f, 0, 2).segmentIndex);
        assertEquals(0, continuity.resolveRoadMatch(route, index, fix(GPS_PROVIDER, 40, 0, 16_000),
                index.findBestMatchInRange(point(40, 0), 1, 1), 5f, 0, null).segmentIndex);
    }

    @Test
    public void pausedRetraceKeepsTheRoadAcrossAmbiguousFixesBeforeCourseRecovers() {
        var route = retracedRoad();
        var index = new PolylineIndex(route.track);
        var continuity = new NavigationRouteMatchContinuity(false);
        var returnMatch = index.findBestMatchInRange(point(40, 0), 1, 1);
        continuity.remember(fix(GPS_PROVIDER, 40, 0, 1_000), returnMatch);
        continuity.pause();
        var first = fix(GPS_PROVIDER, 40, 0, 31_000);
        var outbound = index.findBestMatchInRange(point(40, 0), 0, 0);
        assertEquals(1, continuity.resolveReacquiredRoadMatch(route, index, first, outbound, 5f, 0, 2).segmentIndex);
        var second = fix(GPS_PROVIDER, 34, 0, 34_000);
        outbound = index.findBestMatchInRange(point(34, 0), 0, 0);
        assertEquals(1, continuity.resolveRoadMatch(route, index, second, outbound, 5f, 0, null).segmentIndex);
    }

    @Test
    public void firstReacquiredFixAnchorsRetraceEvenWhenNearestAlreadyAgrees() {
        var route = retracedRoad();
        var index = new PolylineIndex(route.track);
        var continuity = new NavigationRouteMatchContinuity(false);
        var first = fix(GPS_PROVIDER, 40, 0, 31_000);
        var returning = index.findBestMatchInRange(point(40, 0), 1, 1);
        assertSame(returning, continuity.resolveReacquiredRoadMatch(route, index, first, returning, 5f, 0, 2));

        var second = fix(GPS_PROVIDER, 37, 0, 34_000);
        var outbound = index.findBestMatchInRange(point(37, 0), 0, 0);
        assertEquals(1, continuity.resolveRoadMatch(route, index, second, outbound, 5f, 0, null).segmentIndex);
    }

    @Test
    public void recentReturnMatchRestoresForwardProgressWithAnUncertainWalkingCourse() {
        var route = retracedRoad();
        var index = new PolylineIndex(route.track);
        var continuity = new NavigationRouteMatchContinuity(false);
        var afterTurn = fix(GPS_PROVIDER, 98, 0, 1_000);
        afterTurn.setSpeed(1f);
        continuity.remember(afterTurn, index.findBestMatchInRange(point(98, 0), 1, 1));
        var ambiguous = fix(GPS_PROVIDER, 94, 0, 4_000);
        ambiguous.setSpeed(1f);
        continuity.remember(ambiguous, index.findBestMatchInRange(point(94, 0), 0, 0));

        var report = fix(GPS_PROVIDER, 90, 0, 7_000);
        report.setSpeed(1f);
        var nearest = index.findBestMatchInRange(point(90, 0), 0, 0);
        assertEquals(1, continuity.resolveRoadMatch(route, index, report, nearest, 5f, 0, 225.0).segmentIndex);
    }

    @Test
    public void firstReachableHandoverFixAnchorsRetraceBeforeProgressIsTrusted() {
        var route = retracedRoad();
        var index = new PolylineIndex(route.track);
        var continuity = new NavigationRouteMatchContinuity(false);
        continuity.remember(fix(GPS_PROVIDER, 25, 0, 1_000), index.findBestMatchInRange(point(25, 0), 0, 0));

        var first = fix(FUSED_PROVIDER, 40, 0, 4_000);
        var outbound = index.findBestMatchInRange(point(40, 0), 0, 0);
        assertSame(outbound, continuity.resolveRoadMatch(route, index, first, outbound, 5f, 0, null));
        // The first observation has not yet passed ordinary progress verification.
        var second = fix(FUSED_PROVIDER, 50, 0, 7_000);
        var returnProjection = index.findBestMatchInRange(point(50, 0), 1, 1);
        assertEquals(0, continuity.resolveRoadMatch(route, index, second, returnProjection, 5f, 0, null).segmentIndex);
    }

    @Test
    public void provisionalHandoverMatchDoesNotBlockANearbyPlannedTurnaround() {
        var route = retracedRoad();
        var index = new PolylineIndex(route.track);
        var continuity = new NavigationRouteMatchContinuity(false);
        continuity.remember(fix(GPS_PROVIDER, 80, 0, 1_000), index.findBestMatchInRange(point(80, 0), 0, 0));

        var ambiguous = index.findBestMatchInRange(point(90, 0), 0, 0);
        continuity.resolveRoadMatch(route, index, fix(FUSED_PROVIDER, 90, 0, 4_000), ambiguous, 5f, 0, null);
        var returning = index.findBestMatchInRange(point(85, 0), 1, 1);
        assertSame(returning, continuity.resolveRoadMatch(route, index, fix(FUSED_PROVIDER, 85, 0, 7_000),
                returning, 5f, 0, null));
    }

    @Test
    public void reversingBeforeTheTurnaroundDoesNotJumpToTheReturnLeg() {
        var route = retracedRoad();
        var index = new PolylineIndex(route.track);
        var continuity = new NavigationRouteMatchContinuity(false);
        continuity.remember(fix(GPS_PROVIDER, 40, 0, 1_000), index.findBestMatchInRange(point(40, 0), 0, 0));

        var nearest = index.findBestMatchInRange(point(33, 0), 0, 0);
        var report = fix(GPS_PROVIDER, 33, 0, 2_000);
        assertSame(nearest, continuity.resolveRoadMatch(route, index, report, nearest, 5f, -1, 270.0));
    }

    @Test
    public void pendingStopExcludesTheRetracedRoadUntilItIsConfirmed() {
        var route = retracedRoad();
        var index = new PolylineIndex(route.track);
        var continuity = new NavigationRouteMatchContinuity(false);
        continuity.remember(fix(GPS_PROVIDER, 96, 0, 1_000), index.findBestMatchInRange(point(96, 0), 0, 0));
        var returningFix = fix(GPS_PROVIDER, 93, 0, 4_000);
        var nearest = index.findBestMatchInRange(point(93, 0), 1, 1);
        int stopBoundary = 0;

        assertEquals(0, continuity.resolveRoadMatch(route, index, returningFix, nearest, 5f, 0, stopBoundary,
                270.0).segmentIndex);
        assertEquals(1, continuity.resolveRoadMatch(route, index, returningFix, nearest, 5f, 0, 270.0).segmentIndex);
    }

    @Test
    public void completedFinalBeelineLeavesNoRoadSegmentToSearchForARetrace() {
        var route = retracedRoad();
        var index = new PolylineIndex(route.track);
        var nearest = index.findBestMatchInRange(point(0, 27), 2, 2);
        var continuity = new NavigationRouteMatchContinuity(false);
        continuity.remember(fix(GPS_PROVIDER, 0, 30, 1_000), nearest);

        assertSame(nearest, continuity.resolveRoadMatch(route, index, fix(GPS_PROVIDER, 0, 27, 4_000), nearest,
                5f, route.track.size() - 1, 180.0));
    }

    @Test
    public void positionCorrectionCanRecoverANearbyLegWithTheSameHeading() {
        var route = new GeoJsonRoute(List.of(point(0, 9), point(120, 9), point(120, 50), point(0, 50),
                point(0, 0), point(120, 0)), List.of(), 100, 451);
        var index = new PolylineIndex(route.track);
        var continuity = new NavigationRouteMatchContinuity(false);
        continuity.remember(fix(GPS_PROVIDER, 45, 9, 1_000), index.match(point(45, 9), -1));

        var ambiguous = fix(GPS_PROVIDER, 56, 4, 4_000);
        var nearest = index.match(point(56, 4), -1);
        assertEquals(0, continuity.resolveRoadMatch(route, index, ambiguous, nearest, 7f, 0, null).segmentIndex);

        var corrected = fix(GPS_PROVIDER, 56, 2, 4_000);
        nearest = index.match(point(56, 2), -1);
        assertSame(nearest, continuity.resolveRoadMatch(route, index, corrected, nearest, 7f, 0, null));
    }

    @Test
    public void observedApproachSpeedBridgesTheTurnaroundWithoutNativeSpeedAccuracy() {
        var route = retracedRoad();
        var index = new PolylineIndex(route.track);
        var continuity = new NavigationRouteMatchContinuity(false);
        var before = fix(GPS_PROVIDER, 72, 0, 1_000);
        var approach = fix(GPS_PROVIDER, 90, 0, 4_000);
        var after = fix(GPS_PROVIDER, 89, 0, 7_000);
        before.setSpeedAccuracyMetersPerSecond(Float.NaN);
        approach.setSpeedAccuracyMetersPerSecond(Float.NaN);
        after.setSpeedAccuracyMetersPerSecond(Float.NaN);
        continuity.remember(before, index.findBestMatchInRange(point(72, 0), 0, 0));
        continuity.remember(approach, index.findBestMatchInRange(point(90, 0), 0, 0));

        var nearest = index.findBestMatchInRange(point(89, 0), 0, 0);
        assertEquals(1, continuity.resolveRoadMatch(route, index, after, nearest, 5f, -1, 270.0).segmentIndex);
        var nearestReturn = index.findBestMatchInRange(point(89, 0), 1, 1);
        assertSame(nearestReturn, continuity.resolveRoadMatch(route, index, after, nearestReturn, 5f, -1, 270.0));
    }

    @Test
    public void reachableMatchWinsWhenClosestSegmentExtendsBeyondTravelWindow() {
        var route = hairpin();
        var index = new PolylineIndex(route.track);
        var continuity = new NavigationRouteMatchContinuity(false);
        continuity.remember(fix(GPS_PROVIDER, 90, 0, 1_000), index.match(point(90, 0), -1));

        var nearest = index.match(point(75, 4), -1);
        assertEquals(2, nearest.segmentIndex);
        var report = fix(GPS_PROVIDER, 75, 4, 2_000);
        assertEquals(0, continuity.resolveRoadMatch(route, index, report, nearest, 5f, -1, null).segmentIndex);
    }

    @Test
    public void nearbyReturnLegCannotSeedAnImpossibleProgressJump() {
        var route = hairpin();
        var index = new PolylineIndex(route.track);
        var continuity = new NavigationRouteMatchContinuity(false);
        continuity.remember(fix(GPS_PROVIDER, 72, 0, 1_000), index.match(point(72, 0), -1));

        var point = point(80, 4);
        var nearest = index.match(point, -1);
        assertEquals(2, nearest.segmentIndex);
        var ambiguousFix = fix(GPS_PROVIDER, 80, 4, 2_000);
        var local = continuity.resolveRoadMatch(route, index, ambiguousFix, nearest, 5f, -1, 90.0);
        assertEquals(0, local.segmentIndex);
        assertSame(local, continuity.retainedRoadMatch(ambiguousFix));
        assertNull(continuity.retainedRoadMatch(fix(GPS_PROVIDER, 80, 5, 2_000)));
        assertSame(nearest, continuity.resolveRoadMatch(route, index, ambiguousFix, nearest, 5f, 2, null));
        assertSame(nearest, continuity.resolveRoadMatch(route, index, fix("network", 80, 4, 2_000), nearest, 5f, -1, null));
        assertSame(nearest, continuity.resolveRoadMatch(route, index, fix(GPS_PROVIDER, 80, 4, 10_000), nearest, 5f, -1, null));

        var outside = index.match(point(80, 30), -1);
        assertSame(outside, continuity.resolveRoadMatch(route, index, fix(GPS_PROVIDER, 80, 30, 2_000), outside, 5f, -1, null));

        continuity.remember(fix(GPS_PROVIDER, 100, 4, 5_000), index.match(point(100, 4), -1));
        var afterTurn = index.match(point(95, 6), -1);
        assertSame(afterTurn, continuity.resolveRoadMatch(route, index, fix(GPS_PROVIDER, 95, 6, 6_000), afterTurn, 5f, -1, null));
    }

    @Test
    public void correctedFixAndForwardCourseRecoverFromAWrongReturnLegAnchor() {
        var route = hairpin();
        var index = new PolylineIndex(route.track);
        var continuity = new NavigationRouteMatchContinuity(false);
        continuity.remember(fix(GPS_PROVIDER, 40, 4, 1_000), index.match(point(40, 4), -1));

        var corrected = fix(GPS_PROVIDER, 43, 2.2, 2_000);
        var nearest = index.match(point(43, 2.2), -1);
        assertEquals(2, continuity.resolveRoadMatch(route, index, corrected, nearest, 5f, -1, 135.0).segmentIndex);
        assertSame(nearest, continuity.resolveRoadMatch(route, index, corrected, nearest, 5f, -1, 90.0));
    }

    @Test
    public void earlierOutboundLegCannotExplainReversalOnTheTrustedReturnLeg() {
        var route = hairpin();
        var index = new PolylineIndex(route.track);
        var continuity = new NavigationRouteMatchContinuity(false);
        continuity.remember(fix(GPS_PROVIDER, 83, 6, 1_000), index.match(point(83, 6), -1));
        var match = index.match(point(95, 3.5), -1);
        var backward = DirectionAssessment.backward(-12);

        assertSame(backward, NavigationRouteBearingAmbiguity.resolve(route, index,
                fix(GPS_PROVIDER, 95, 3.5, 4_000), match, 5, 90.0, backward, continuity));
    }

    @Test
    public void growingTravelWindowCannotCancelWrongWayEvidenceOnTheTrustedApproach() {
        var route = new GeoJsonRoute(List.of(point(0, 0), point(100, 0), point(100, 2.5), point(0, 2.5)),
                List.of(), 40, 202.5);
        var index = new PolylineIndex(route.track);
        var continuity = new NavigationRouteMatchContinuity(false);
        continuity.remember(fix(GPS_PROVIDER, 95, 0, 1_000), index.match(point(95, 0), -1));
        var match = index.match(point(86, 0), -1);
        var backward = DirectionAssessment.backward(-9);

        assertSame(backward, NavigationRouteBearingAmbiguity.resolve(route, index,
                fix(GPS_PROVIDER, 86, 0, 4_000), match, 5, 270.0, backward, continuity));
        assertSame(backward, NavigationRouteBearingAmbiguity.resolve(route, index,
                fix(GPS_PROVIDER, 86, 0, 12_000), match, 5, 270.0, backward, continuity));
    }

    @Test
    public void forwardCourseOnNearbyReturnLegCannotConfirmWrongWayTravel() {
        var route = hairpin();
        var index = new PolylineIndex(route.track);
        var reportedPosition = point(80, 2);
        var fix = fix(GPS_PROVIDER, 80, 2, 2_000);
        var match = index.match(reportedPosition, -1);
        var backward = DirectionAssessment.backward(-20);
        var continuity = new NavigationRouteMatchContinuity(false);
        continuity.remember(fix(GPS_PROVIDER, 92, 6, 1_000), index.match(point(92, 6), -1));

        assertEquals(DirectionStatus.UNKNOWN,
                NavigationRouteBearingAmbiguity.resolve(route, index, fix, match, 5, 270.0, backward, continuity).status);

        var straight = new GeoJsonRoute(route.track.subList(0, 2), List.of(), 20, 100);
        var straightIndex = new PolylineIndex(straight.track);
        assertSame(backward, NavigationRouteBearingAmbiguity.resolve(straight, straightIndex, fix,
                straightIndex.match(reportedPosition, -1), 5, 270.0, backward, continuity));
    }

    private static GeoJsonRoute hairpin() {
        return new GeoJsonRoute(List.of(point(0, 0), point(100, 0), point(100, 6), point(0, 6)),
                List.of(), 40, 206);
    }

    private static GeoJsonRoute retracedRoad() {
        return new GeoJsonRoute(List.of(point(0, 0), point(100, 0), point(0, 0), point(0, 30)),
                List.of(new VoiceHint(1, 15, 0, 100, 180)), 40, 230);
    }

    private static NavigationLocation fix(String provider, double east, double north, long time) {
        var fix = new NavigationLocation(provider);
        var point = point(east, north);
        fix.setLatitude(point.lat);
        fix.setLongitude(point.lon);
        fix.setAccuracy(5f);
        fix.setSpeed(7f);
        fix.setSpeedAccuracyMetersPerSecond(0.2f);
        fix.setTime(time, time);
        return fix;
    }

    private static LatLon point(double east, double north) {
        return new LatLon(north * DEGREES_PER_METER, east * DEGREES_PER_METER);
    }
}
