package vibro.navigator.nav.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import org.junit.Test;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.format.TestNavigationTextResources;
import vibro.navigator.nav.guidance.NavigationTurnEvent;
import vibro.navigator.nav.guidance.RouteDeviationPolicy;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.GeoJsonRouteParser;
import vibro.navigator.nav.route.PolylineIndex;

public class NavigationWrongExitRegressionTest extends NavigationSessionRouteStateTestSupport {
    private static final TestNavigationTextResources TEXT = TestNavigationTextResources.metric();
    private static final long ROUTE_LOAD_MS = 9_000;
    private static final long RIDE_START_MS = 10_000;
    private static final int PLANNED_EXIT_ANGLE = 180;
    private static final int ENTRY_INDEX = 2;
    private static final int EXIT_INDEX = 14;
    private static final float ROUNDABOUT_SPEED = 3.5f;
    private static final float FORK_SPEED = 4.2f;
    private static final double FORK_METERS = 130;
    private static final double PARALLEL_SPACING_METERS = 7;

    @Test
    public void laterRoundaboutExitConfirmsDepartureWithFixedAndDynamicFixes() {
        verifyRoundabout(285, 1_000, 750, 6);
        verifyRoundabout(285, -1, 0, 9);
    }

    @Test
    public void plannedRoundaboutExitKeepsItsEntryAlertAndDoesNotReroute() {
        verifyRoundabout(PLANNED_EXIT_ANGLE, 1_000, 750, Double.POSITIVE_INFINITY);
        verifyRoundabout(PLANNED_EXIT_ANGLE, -1, 0, Double.POSITIVE_INFINITY);
    }

    @Test
    public void earlyCompactRoundaboutExitConfirmsDepartureDespiteAnAmbiguousProjection() {
        double radius = 9;
        int planned = 315;
        int early = 270;
        float speed = 5.5f;
        var track = roundaboutTrack(planned, radius, 30, 35);
        var route = verifiedRoundaboutRoute(track, ENTRY_INDEX + planned / 15);
        var incorrect = new PolylineIndex(roundaboutTrack(early, radius, 30, 35));
        double earlyExit = incorrect.distanceAtPointIndex(ENTRY_INDEX + early / 15);
        var result = new RawRide(route, speed, 8f).ride(incorrect, 2_000, 0, earlyExit + 80, -1);
        assertEquals(RouteDeviationPolicy.Reason.BEARING_MISMATCH, result.reason);
        double secondsFromExit = (result.rerouteMeters - earlyExit) / speed;
        assertTrue("Confirm the wrong exit promptly: " + secondsFromExit, secondsFromExit > 0 && secondsFromExit <= 5);

        var correct = new PolylineIndex(track);
        var control = new RawRide(route, speed, 8f).ride(correct, 2_000, 0, earlyExit + 80, -1);
        assertEquals(Double.POSITIVE_INFINITY, control.rerouteMeters, 0);
    }

    @Test
    public void wrongParallelBranchReroutesEvenWhenTheProviderDoesNotFollowRequestedCadence() {
        verifyFork(1_000, FORK_SPEED, true, 11);
        verifyFork(3_000, FORK_SPEED, true, 15);
        verifyFork(1_000, 1.5f, true, 20);
    }

    @Test
    public void correctBranchAndIsolatedBiasTowardTheLaterRoadDoNotReroute() {
        verifyFork(1_000, FORK_SPEED, false, Double.POSITIVE_INFINITY);
        verifyFork(3_000, FORK_SPEED, false, Double.POSITIVE_INFINITY);
    }

    private static void verifyRoundabout(int riddenExit, long cadenceMs, long phaseMs, double deadlineSeconds) {
        var route = roundaboutRoute();
        var path = new PolylineIndex(roundaboutTrack(riddenExit));
        double plannedExit = path.distanceAtPointIndex(EXIT_INDEX);
        var replay = new RawRide(route, ROUNDABOUT_SPEED, 8f);
        RideResult result = replay.ride(path, cadenceMs, phaseMs, plannedExit + 75, -1);
        assertTrue("Roundabout entry alert must precede entry",
                result.firstAlertMeters < path.distanceAtPointIndex(ENTRY_INDEX));
        if (riddenExit == PLANNED_EXIT_ANGLE) {
            assertEquals(Double.POSITIVE_INFINITY, result.rerouteMeters, 0);
        } else {
            double secondsFromExit = (result.rerouteMeters - plannedExit) / ROUNDABOUT_SPEED;
            assertTrue("Reroute must follow the missed exit: " + secondsFromExit, secondsFromExit > 0);
            assertTrue("Late reroute after missed roundabout exit: " + secondsFromExit, secondsFromExit <= deadlineSeconds);
        }
    }

    private static void verifyFork(long cadenceMs, float speed, boolean wrongBranch, double deadlineSeconds) {
        var points = List.of(point(0, 0), point(FORK_METERS, 0), point(480, 0), point(480, -85), point(580, -85),
                point(580, PARALLEL_SPACING_METERS), point(480, PARALLEL_SPACING_METERS),
                point(-80, PARALLEL_SPACING_METERS), point(-80, 80));
        var route = new GeoJsonRoute(points, List.of(), 390, 1_620);
        var path = new PolylineIndex(wrongBranch
                ? List.of(points.get(0), points.get(1), point(FORK_METERS + 25, PARALLEL_SPACING_METERS),
                        point(440, PARALLEL_SPACING_METERS))
                : List.of(points.get(0), point(440, 0)));
        var replay = new RawRide(route, speed, 5f);
        // Shift just one otherwise on-route sample onto the later road. Keep the actual course unchanged.
        long biasAtMs = wrongBranch ? -1 : RIDE_START_MS + 36_000;
        var result = replay.ride(path, cadenceMs, 0, path.totalLengthMeters() - 3, biasAtMs);
        if (wrongBranch) {
            double secondsFromFork = (result.rerouteMeters - FORK_METERS) / speed;
            assertTrue("Reroute must follow the wrong branch", secondsFromFork > 0);
            assertTrue("Late or missing reroute after the fork: " + secondsFromFork, secondsFromFork <= deadlineSeconds);
            assertEquals(RouteDeviationPolicy.Reason.BEARING_MISMATCH, result.reason);
        } else {
            assertEquals(Double.POSITIVE_INFINITY, result.rerouteMeters, 0);
        }
    }

    private static GeoJsonRoute roundaboutRoute() {
        return verifiedRoundaboutRoute(roundaboutTrack(PLANNED_EXIT_ANGLE), EXIT_INDEX);
    }

    private static GeoJsonRoute verifiedRoundaboutRoute(List<LatLon> track, int exitIndex) {
        String coordinates = track.stream().map(p -> "[" + p.lon + "," + p.lat + "]").collect(Collectors.joining(","));
        var route = GeoJsonRouteParser.parse("""
                {"features":[{"properties":{"track-length":"484","total-time":"138",
                "voicehints":[[2,13,3,120,90]],"messages":[["Longitude","Latitude","WayTags"],%s,%s,%s]},
                "geometry":{"type":"LineString","coordinates":[%s]}}]}
                """.formatted(messageRow(track.get(ENTRY_INDEX), "highway=residential"),
                messageRow(track.get(exitIndex), "junction=roundabout"),
                messageRow(lastPoint(track), "highway=residential"), coordinates));
        assertEquals(exitIndex, route.voiceHints.get(0).roundaboutExitTrackIndex);
        return route;
    }

    private static String messageRow(LatLon point, String tag) {
        return "[%d,%d,\"%s\"]".formatted(Math.round(point.lon * 1_000_000), Math.round(point.lat * 1_000_000), tag);
    }

    private static List<LatLon> roundaboutTrack(int exitAngle) {
        return roundaboutTrack(exitAngle, 14, 45, 45);
    }

    private static List<LatLon> roundaboutTrack(int exitAngle, double radius, double entryBend, double exitBend) {
        var track = new ArrayList<LatLon>();
        var entry = point(0, -radius);
        var approach = offset(entry, 270 + entryBend / 2, 10);
        track.add(offset(approach, 270 + entryBend, 200));
        track.add(approach);
        track.add(entry);
        for (int angle = 15; angle <= exitAngle; angle += 15) {
            var radians = Math.toRadians(angle);
            track.add(point(radius * Math.sin(radians), -radius * Math.cos(radians)));
        }
        double tangent = 90 - exitAngle;
        track.add(offset(lastPoint(track), tangent + exitBend, 8));
        track.add(offset(lastPoint(track), tangent + (90 + exitBend) / 2, 12));
        track.add(offset(lastPoint(track), tangent + 90, 220));
        return track;
    }

    private static LatLon lastPoint(List<LatLon> track) {
        return track.get(track.size() - 1);
    }

    private static LatLon offset(LatLon origin, double bearing, double distance) {
        double angle = Math.toRadians(bearing);
        return new LatLon(origin.lat + Math.cos(angle) * distance / 111_320,
                origin.lon + Math.sin(angle) * distance / 111_320);
    }

    private static LatLon point(double east, double north) {
        return new LatLon(north / 111_320, east / 111_320);
    }

    private static final class RawRide {
        private final NavigationSession session = new NavigationSession();
        private final float speed;
        private final float accuracy;

        RawRide(GeoJsonRoute route, float speed, float accuracy) {
            this.speed = speed;
            this.accuracy = accuracy;
            session.loadRequest(new NavigationRequest(TREKKING_PROFILE, DESTINATION, lastPoint(route.track), List.of()));
            NavigationSessionResourceAdapter.start(session, TEXT, ROUTE_LOAD_MS);
            var start = route.track.get(0);
            var seed = fix(start, ROUTE_LOAD_MS, 0, 0);
            NavigationSessionResourceAdapter.onRawLocationChanged(session, TEXT, seed, ROUTE_LOAD_MS);
            var request = session.prepareRouteRequest(true, ROUTE_LOAD_MS);
            assertNotNull(request);
            NavigationSessionResourceAdapter.applyRouteResult(session, TEXT, request, route, ROUTE_LOAD_MS,
                    ROUTE_LOAD_MS, false);
        }

        RideResult ride(PolylineIndex path, long cadenceMs, long phaseMs, double endMeters, long biasAtMs) {
            double firstAlert = Double.POSITIVE_INFINITY;
            long interval = cadenceMs > 0 ? cadenceMs : 3_000;
            for (long time = RIDE_START_MS + phaseMs; distanceAt(time) <= endMeters; time += interval) {
                double along = distanceAt(time);
                var update = NavigationSessionResourceAdapter.onRawLocationChanged(session, TEXT,
                        movingFix(path, along, time, time == biasAtMs), time, interval, false);
                if (update.isDropped()) {
                    continue;
                }
                if (update.shouldRecalculateRoute()) {
                    assertNotNull(update.getRerouteNotice());
                    return new RideResult(firstAlert, along, update.getRerouteNotice().reason);
                }
                boolean alerted = update.turnEvents.stream().anyMatch(event -> event.type == NavigationTurnEvent.Type.IMMINENT);
                firstAlert = alerted ? Math.min(firstAlert, along) : firstAlert;
                interval = nextInterval(cadenceMs, update.getSuggestedUpdateIntervalMs());
            }
            return new RideResult(firstAlert, Double.POSITIVE_INFINITY, null);
        }

        private double distanceAt(long timeMs) {
            return (timeMs - RIDE_START_MS) / 1000.0 * speed;
        }

        private static long nextInterval(long cadenceMs, long suggestedMs) {
            if (cadenceMs > 0) {
                return cadenceMs;
            }
            return suggestedMs > 0 ? suggestedMs : 3_000;
        }

        private NavigationLocation movingFix(PolylineIndex path, double along, long time, boolean biased) {
            var position = path.pointAtDistance(along);
            if (biased) {
                position = new LatLon(PARALLEL_SPACING_METERS / 111_320, position.lon);
            }
            var before = path.pointAtDistance(Math.max(0, along - 2));
            var after = path.pointAtDistance(along + 2);
            double course = GeoMath.bearingDegrees(before.lat, before.lon, after.lat, after.lon);
            return fix(position, time, speed, course);
        }

        private NavigationLocation fix(LatLon position, long time, float speed, double course) {
            var fix = location(position.lat, position.lon, time, accuracy);
            fix.setTime(time, time);
            fix.setSpeed(speed);
            fix.setSpeedAccuracyMetersPerSecond(.2f);
            fix.setBearing((float) course);
            fix.setBearingAccuracyDegrees(12f);
            return fix;
        }
    }

    private record RideResult(double firstAlertMeters, double rerouteMeters, RouteDeviationPolicy.Reason reason) {}
}
