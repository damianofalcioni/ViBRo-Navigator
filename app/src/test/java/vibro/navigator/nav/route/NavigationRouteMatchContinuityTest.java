package vibro.navigator.nav.route;

import static org.junit.Assert.assertEquals;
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
        var index = new PolylineIndex(List.of(point(0, 0), point(100, 0), point(100, 6), point(0, 6)));
        var continuity = new NavigationRouteMatchContinuity();
        continuity.remember(fix(GPS_PROVIDER, 72, 0, 1_000), index.match(point(72, 0), -1));

        var point = point(80, 4);
        var nearest = index.match(point, -1);
        assertEquals(2, nearest.segmentIndex);
        assertEquals(0, continuity.resolve(4, index, fix(GPS_PROVIDER, 80, 4, 2_000), nearest, 5f).segmentIndex);
        assertSame(nearest, continuity.resolve(4, index, fix("network", 80, 4, 2_000), nearest, 5f));
        assertSame(nearest, continuity.resolve(4, index, fix(GPS_PROVIDER, 80, 4, 10_000), nearest, 5f));

        var outside = index.match(point(80, 30), -1);
        assertSame(outside, continuity.resolve(4, index, fix(GPS_PROVIDER, 80, 30, 2_000), outside, 5f));

        continuity.remember(fix(GPS_PROVIDER, 100, 4, 5_000), index.match(point(100, 4), -1));
        var afterTurn = index.match(point(95, 6), -1);
        assertSame(afterTurn, continuity.resolve(4, index, fix(GPS_PROVIDER, 95, 6, 6_000), afterTurn, 5f));
    }

    @Test
    public void forwardCourseOnNearbyReturnLegCannotConfirmWrongWayTravel() {
        var track = List.of(point(0, 0), point(100, 0), point(100, 6), point(0, 6));
        var route = new GeoJsonRoute(track, List.of(), 40, 206);
        var index = new PolylineIndex(track);
        var reportedPosition = point(80, 2);
        var fix = fix(GPS_PROVIDER, 80, 2, 2_000);
        var match = index.match(reportedPosition, -1);
        var backward = DirectionAssessment.backward(-20);

        assertEquals(DirectionStatus.UNKNOWN,
                NavigationRouteBearingAmbiguity.resolve(route, index, fix, match, 5, 270.0, backward).status);

        var straight = new GeoJsonRoute(track.subList(0, 2), List.of(), 20, 100);
        var straightIndex = new PolylineIndex(straight.track);
        assertSame(backward, NavigationRouteBearingAmbiguity.resolve(straight, straightIndex, fix,
                straightIndex.match(reportedPosition, -1), 5, 270.0, backward));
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
