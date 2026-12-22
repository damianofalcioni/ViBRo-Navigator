package vibro.navigator.nav.guidance;

import static org.junit.Assert.assertEquals;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;

import org.junit.Test;

import java.util.Arrays;

public class RouteTimeEstimatorTest {

    @Test
    public void interpolatesAcrossDuplicatePointsWithoutMovingTheExactBoundary() {
        var route = new GeoJsonRoute(Arrays.asList(new LatLon(0, 0), new LatLon(0, 0.001),
                new LatLon(0, 0.001), new LatLon(0, 0.002)), Arrays.asList(),
                Arrays.asList(0.0, 10.0, 20.0, 40.0), 40.0, 220.0);
        var index = new PolylineIndex(route.track);
        assertEquals(10.0, RouteTimeEstimator.estimateSecondsBetweenTrackPoints(route, index, 0, 2), 0.001);
        assertEquals(30.0, RouteTimeEstimator.estimateSecondsBetweenTrackPoints(route, index, 2, 3), 0.001);
        assertEquals(30.0, RouteTimeEstimator.estimateSecondsToAlongTrack(
                route, index, 0.0, 0, 1.5 * index.distanceAtPointIndex(1), 0f), 0.001);
    }

    @Test
    public void invalidCumulativeTimeKeepsValidPrefixButFallsBackForLaterSegments() {
        var route = new GeoJsonRoute(Arrays.asList(new LatLon(0, 0), new LatLon(0, 0.001),
                new LatLon(0, 0.002), new LatLon(0, 0.003), new LatLon(0, 0.004)), Arrays.asList(),
                Arrays.asList(0.0, 10.0, Double.NaN, 30.0, 60.0), 100.0, 440.0);
        var index = new PolylineIndex(route.track);
        assertEquals(10.0, RouteTimeEstimator.estimateSecondsBetweenTrackPoints(route, index, 0, 1), 0.001);
        assertEquals(25.0, RouteTimeEstimator.estimateSecondsBetweenTrackPoints(route, index, 3, 4), 0.001);
    }

    @Test
    public void estimateSecondsToTrackPoint_usesBrouterTimeForCurrentSegmentWhenLiveSpeedUnavailable() {
        GeoJsonRoute route = new GeoJsonRoute(
                Arrays.asList(
                        new LatLon(0.0, 0.0),
                        new LatLon(0.0, 0.001)
                ),
                Arrays.asList(),
                Arrays.asList(0.0, 45.0),
                45.0,
                111.0
        );

        Double seconds = RouteTimeEstimator.estimateSecondsToTrackPoint(
                route,
                new PolylineIndex(route.track),
                0.0,
                0,
                1,
                0f
        );

        assertEquals(45.0, seconds, 0.01);
    }

    @Test
    public void estimateSecondsToTrackPoint_usesBrouterTimeWhenLiveSpeedIsNonFinite() {
        GeoJsonRoute route = new GeoJsonRoute(
                Arrays.asList(
                        new LatLon(0.0, 0.0),
                        new LatLon(0.0, 0.001)
                ),
                Arrays.asList(),
                Arrays.asList(0.0, 45.0),
                45.0,
                111.0
        );
        PolylineIndex index = new PolylineIndex(route.track);

        Double nanSpeedSeconds = RouteTimeEstimator.estimateSecondsToTrackPoint(
                route,
                index,
                0.0,
                0,
                1,
                Float.NaN
        );
        Double infiniteSpeedSeconds = RouteTimeEstimator.estimateSecondsToTrackPoint(
                route,
                index,
                0.0,
                0,
                1,
                Float.POSITIVE_INFINITY
        );

        assertEquals(45.0, nanSpeedSeconds, 0.01);
        assertEquals(45.0, infiniteSpeedSeconds, 0.01);
    }

    @Test
    public void estimateSecondsToTrackPoint_combinesLiveCurrentSegmentWithBrouterLaterSegments() {
        GeoJsonRoute route = new GeoJsonRoute(
                Arrays.asList(
                        new LatLon(0.0, 0.0),
                        new LatLon(0.0, 0.0001),
                        new LatLon(0.0, 0.001)
                ),
                Arrays.asList(),
                Arrays.asList(0.0, 10.0, 30.0),
                30.0,
                111.0
        );

        Double seconds = RouteTimeEstimator.estimateSecondsToTrackPoint(
                route,
                new PolylineIndex(route.track),
                0.0,
                0,
                2,
                2f
        );

        assertEquals(25.56, seconds, 0.25);
    }

    @Test
    public void estimateSecondsToAlongTrack_combinesLiveCurrentSegmentWithBrouterLaterSegments() {
        GeoJsonRoute route = new GeoJsonRoute(
                Arrays.asList(
                        new LatLon(0.0, 0.0),
                        new LatLon(0.0, 0.0001),
                        new LatLon(0.0, 0.001)
                ),
                Arrays.asList(),
                Arrays.asList(0.0, 10.0, 30.0),
                30.0,
                111.0
        );

        Double seconds = RouteTimeEstimator.estimateSecondsToAlongTrack(
                route,
                new PolylineIndex(route.track),
                0.0,
                0,
                111.0,
                2f
        );

        assertEquals(25.56, seconds, 0.25);
    }

    @Test
    public void estimateSecondsToAlongTrack_usesSlowWalkingSpeedOnCurrentSegment() {
        GeoJsonRoute route = new GeoJsonRoute(
                Arrays.asList(
                        new LatLon(0.0, 0.0),
                        new LatLon(0.0, 0.001)
                ),
                Arrays.asList(),
                0.0,
                111.0
        );

        Double seconds = RouteTimeEstimator.estimateSecondsToAlongTrack(
                route,
                new PolylineIndex(route.track),
                100.0,
                0,
                101.5,
                0.3f
        );

        assertEquals(5.0, seconds, 0.01);
    }

    @Test
    public void estimateSecondsToAlongTrack_shortensCurrentSegmentEtaWhenAccelerating() {
        GeoJsonRoute route = new GeoJsonRoute(
                Arrays.asList(
                        new LatLon(0.0, 0.0),
                        new LatLon(0.0, 0.001)
                ),
                Arrays.asList(),
                0.0,
                111.0
        );

        Double seconds = RouteTimeEstimator.estimateSecondsToAlongTrack(
                route,
                new PolylineIndex(route.track),
                0.0,
                0,
                50.0,
                RouteMotionEstimate.withAcceleration(5f, 0.2f)
        );

        assertEquals(8.54, seconds, 0.01);
    }

    @Test
    public void estimateSecondsToAlongTrack_lengthensCurrentSegmentEtaWhenDecelerating() {
        GeoJsonRoute route = new GeoJsonRoute(
                Arrays.asList(
                        new LatLon(0.0, 0.0),
                        new LatLon(0.0, 0.001)
                ),
                Arrays.asList(),
                0.0,
                111.0
        );

        Double seconds = RouteTimeEstimator.estimateSecondsToAlongTrack(
                route,
                new PolylineIndex(route.track),
                0.0,
                0,
                50.0,
                RouteMotionEstimate.withAcceleration(5f, -0.1f)
        );

        assertEquals(11.27, seconds, 0.01);
    }
}
