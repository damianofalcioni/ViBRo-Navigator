package vibro.navigator.nav.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.export.NavigationGpxTestSupport;
import vibro.navigator.nav.format.TestNavigationTextResources;
import vibro.navigator.nav.guidance.NavigationRerouteNotice;
import vibro.navigator.nav.guidance.NavigationTurnEvent;
import vibro.navigator.nav.guidance.RouteDeviationPolicy;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.model.NavigationRoutingMode;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.VoiceHint;

public class NavigationRoadRecoveryRegressionTest extends NavigationSessionRouteStateTestSupport {
    private static final float CYCLING_SPEED = 4.2f;
    private static final float ACCURACY = 7f;
    private static final LatLon ORIGIN = point(0, 0);
    private static final double DEGREES_PER_METER = 1.0 / 111_320;

    @Test
    public void correctedFixRestoresTurnNoticeAtAnAngledCrossingWithoutNativeCourse() {
        double slope = Math.tan(Math.toRadians(35));
        var points = List.of(point(-170, 0), point(150, 0), point(150, 220), point(-170, 220),
                point(-160, 160 * slope), point(13, -13 * slope), point(13, -160));
        var replay = new Replay(points, List.of(right(5)), false);
        replay.state.setSingleInstructionMode(true);
        double before = replay.index.distanceAtPointIndex(4);
        double turn = replay.index.distanceAtPointIndex(5);
        double bestNotice = 0;
        for (double along = before - 10; along < turn + 12; along += CYCLING_SPEED) {
            LatLon truePoint = replay.index.pointAtDistance(along);
            double east = truePoint.lon / DEGREES_PER_METER;
            double north = truePoint.lat / DEGREES_PER_METER;
            double bias = east >= -21 && east < -1 ? Math.min(9, north - .8) : 0;
            var evaluation = replay.fix(point(east, north - bias), CYCLING_SPEED, 4f, null, 1_000);
            assertFalse(evaluation.shouldRecalculateRoute());
            if (hasAlert(evaluation, 5)) {
                bestNotice = Math.max(bestNotice, turn - along);
            }
        }
        assertTrue("Only turn alert must arrive before the junction: " + bestNotice, bestNotice >= 8);
    }

    @Test
    public void pausedNavigationResumesAlongThePlannedRetraceWithoutWrongWayReroute() {
        var replay = new Replay(List.of(ORIGIN, point(110, 0), ORIGIN, point(0, 80)),
                List.of(new VoiceHint(1, 15, 0, 110, 180)), false);
        for (double east = 0; east < 110; east += CYCLING_SPEED) {
            assertFalse(replay.fix(point(east, 0), CYCLING_SPEED, 3f, 90.0, 1_000).shouldRecalculateRoute());
        }
        replay.fix(point(110, 0), CYCLING_SPEED, 3f, 90.0, 1_000);
        for (double east = 106; east > 40; east -= CYCLING_SPEED) {
            assertFalse(replay.fix(point(east, 0), CYCLING_SPEED, 3f, 270.0, 1_000).shouldRecalculateRoute());
        }
        replay.fix(point(40, 0), 0f, 3f, null, 3_000);
        replay.fix(point(40, 0), 0f, 3f, null, 3_000);
        replay.state.clearMotionEvidence(true);
        replay.state.clearMotionEvidence(false);
        replay.fix(point(40, 0), 0f, 3f, null, 30_000);
        for (int step = 1; step <= 7; step++) {
            Double course = step >= 3 ? 270.0 : null;
            var evaluation = replay.fix(point(40 - CYCLING_SPEED * step, 0), CYCLING_SPEED, 3f, course, 1_000);
            assertFalse(evaluation.shouldRecalculateRoute());
        }
    }

    @Test
    public void travellingBackwardsOnNearbyReturnRoadWarnsInsteadOfFollowingTheOutgoingProjection() {
        var warning = parallelDepartureWarning(true);
        assertNotNull(warning);
        assertEquals(RouteDeviationPolicy.Reason.BEARING_MISMATCH, warning.reason);
        assertNull(parallelDepartureWarning(false));
    }

    private static NavigationRerouteNotice parallelDepartureWarning(boolean backwards) {
        var replay = new Replay(List.of(ORIGIN, point(180, 0), point(180, 115), point(220, 115),
                point(220, 8), point(0, 8), ORIGIN), List.of(), true);
        for (int step = 0; step < 26; step++) {
            var evaluation = replay.fix(point(step * CYCLING_SPEED, backwards ? 8 : 0), CYCLING_SPEED,
                    ACCURACY, 90.0, 1_000);
            assertFalse(replay.state.isDestinationReached());
            if (evaluation.rerouteNotice != null) {
                return evaluation.rerouteNotice;
            }
        }
        return null;
    }

    @Test
    public void roundTripRecoversATurnOnALaterParallelLeg() {
        var points = List.of(point(-150, 0), point(160, 0), point(160, 100), point(-150, 100),
                point(-150, 7), point(55, 7), point(55, 50), point(-150, 50), point(-150, 0));
        var replay = new Replay(points, List.of(right(5)), true);
        replay.state.setSingleInstructionMode(true);
        double start = replay.index.distanceAtPointIndex(4);
        double turn = replay.index.distanceAtPointIndex(5);
        boolean announced = false;
        for (double along = 0; along <= turn + 8; along += 5.5) {
            LatLon actual = replay.index.pointAtDistance(along);
            boolean biased = along >= start + 75 && along < start + 119;
            LatLon reported = biased ? new LatLon(-4 * DEGREES_PER_METER, actual.lon) : actual;
            Double bearing = along > start + 30 && along < turn ? 90.0 : null;
            var evaluation = replay.fix(reported, 5.5f, ACCURACY, bearing, 1_000);
            assertFalse(evaluation.shouldRecalculateRoute());
            announced |= hasAlert(evaluation, 5) && turn - along >= 8;
        }
        assertTrue(announced);
        assertFalse(replay.state.isDestinationReached());
    }

    @Test
    public void correctedMidLoopFixesCannotConfirmATerminalApproach() {
        var points = List.of(ORIGIN, point(0, -100), point(-160, -100), point(-160, 13), point(150, 13),
                point(150, 185), point(-185, 185), point(-185, 0), ORIGIN);
        var replay = new Replay(points, List.of(), true);
        double start = replay.index.distanceAtPointIndex(3);
        double stop = start + 160;
        for (double travel = 0; travel < stop + 110; travel += 3 * CYCLING_SPEED) {
            LatLon actual = replay.index.pointAtDistance(Math.min(travel, stop));
            double east = actual.lon / DEGREES_PER_METER;
            boolean biased = travel > start && east >= -73 && east < -35;
            LatLon reported = biased ? point(east, 2) : actual;
            boolean stopped = travel >= stop;
            replay.fix(reported, stopped ? 0f : CYCLING_SPEED, ACCURACY,
                    !stopped && travel > start ? 90.0 : null, 3_000);
            assertFalse(replay.state.isDestinationReached());
        }
    }

    @Test
    public void completedRoundTripGpxKeepsPassedTrackAcrossLaterFixesAndPause() {
        var points = List.of(ORIGIN, point(250, 0), point(250, 240), point(0, 240), ORIGIN);
        var replay = new Replay(points, List.of(), true);
        double end = replay.index.totalLengthMeters();
        for (double travel = 0; travel < end; travel += 3 * CYCLING_SPEED) {
            replay.fix(replay.index.pointAtDistance(travel), CYCLING_SPEED, 3f, null, 3_000);
        }
        replay.fix(ORIGIN, 0f, 3f, null, 3_000);
        replay.fix(ORIGIN, 0f, 3f, null, 3_000);
        assertTrue(replay.state.isDestinationReached());
        String completed = replay.export();
        assertTrue(completed.contains("Passed route"));
        for (int step = 0; step < 40; step++) {
            replay.fix(ORIGIN, 0f, 3f, null, 3_000);
        }
        assertEquals(completed, replay.export());
        replay.state.clearMotionEvidence(true);
        replay.state.clearMotionEvidence(false);
        replay.fix(point(11, 0), CYCLING_SPEED, 3f, 90.0, 30_000);
        assertEquals(completed, replay.export());
        replay.applyRoute();
        assertFalse(replay.state.isDestinationReached());
    }

    private static boolean hasAlert(NavigationRouteEvaluation evaluation, int index) {
        return evaluation.turnEvents.stream().anyMatch(event -> event.type == NavigationTurnEvent.Type.IMMINENT
                && event.hint.indexInTrack == index);
    }

    private static VoiceHint right(int index) {
        return new VoiceHint(index, 5, 0, 25, 90);
    }

    private static LatLon point(double east, double north) {
        return new LatLon(north * DEGREES_PER_METER, east * DEGREES_PER_METER);
    }

    private static final class Replay {
        private final NavigationSessionRouteState state = new NavigationSessionRouteState();
        private final PolylineIndex index;
        private final GeoJsonRoute route;
        private final NavigationRequest request;
        private long nowMs = 10_000;

        Replay(List<LatLon> points, List<VoiceHint> hints, boolean roundTrip) {
            index = new PolylineIndex(points);
            route = new GeoJsonRoute(points, hints, index.totalLengthMeters() / CYCLING_SPEED, index.totalLengthMeters());
            request = new NavigationRequest(roundTrip ? NavigationRoutingMode.ROUND_TRIP : NavigationRoutingMode.BROUTER,
                    TREKKING_PROFILE, null, DESTINATION, points.getLast(), List.of(), 1_400);
            applyRoute();
        }

        void applyRoute() {
            state.applyRouteResult(TestNavigationTextResources.metric(), snapshot(request), route, null, ACCURACY, nowMs);
        }

        NavigationRouteEvaluation fix(LatLon point, float speed, float accuracy, Double course, long gap) {
            nowMs += gap;
            var location = location(point.lat, point.lon, nowMs, accuracy);
            location.setTime(nowMs, nowMs);
            location.setSpeed(speed);
            location.setSpeedAccuracyMetersPerSecond(.2f);
            var evaluation = state.evaluateLocation(location, speed, speed == 0f, speed > 0f, accuracy, course,
                    nowMs, 0L, false);
            state.recordRecalculationFixPath(location, evaluation, false);
            return evaluation;
        }

        String export() {
            String gpx = NavigationSessionRouteExporter.export(TestNavigationTextResources.metric(), state,
                    new StraightLineNavigationState(), null, List.of(), request);
            assertNotNull(gpx);
            return NavigationGpxTestSupport.withoutExportTimestamp(gpx);
        }
    }
}
