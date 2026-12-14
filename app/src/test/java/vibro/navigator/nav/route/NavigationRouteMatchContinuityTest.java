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

    @Test
    public void nearbyReturnLegCannotSeedAnImpossibleProgressJump() {
        var route = hairpin();
        var index = new PolylineIndex(route.track);
        var continuity = new NavigationRouteMatchContinuity();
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
        var continuity = new NavigationRouteMatchContinuity();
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
        var continuity = new NavigationRouteMatchContinuity();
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
        var continuity = new NavigationRouteMatchContinuity();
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
        var continuity = new NavigationRouteMatchContinuity();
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
