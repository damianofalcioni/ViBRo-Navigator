package vibro.navigator.nav.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.directions.DirectionKind;
import vibro.navigator.nav.format.TestNavigationTextResources;
import vibro.navigator.nav.guidance.NavigationArrivalTurnEvents;
import vibro.navigator.nav.guidance.NavigationTurnEvent;
import vibro.navigator.nav.guidance.NavigationTurnEventDispatcher;
import vibro.navigator.nav.guidance.NavigationTurnPreview;
import vibro.navigator.nav.location.NavigationLocationUpdateResult;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.model.NavigationRoutingMode;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.VoiceHint;

public class NavigationFollowUpRegressionTest extends NavigationSessionRouteStateTestSupport {
    private static final TestNavigationTextResources TEXT = TestNavigationTextResources.metric();
    private static final long LOAD_MS = 9_000;
    private static final long START_MS = 10_000;
    private static final long NORMAL_MS = 3_000;
    private static final float CYCLING_SPEED = 5.5f;
    private static final int RIGHT = 5;
    private static final int LEFT = 2;

    @Test
    public void aTrafficStopOnAnEarlierRoadDoesNotCompleteTheRoundTrip() {
        var points = List.of(point(0, 0), point(0, 155), point(-155, 155), point(-155, -7),
                point(15, -7), point(15, -19), point(0, -19), point(0, 0));
        var hints = List.of(turn(1, LEFT, 155, -90), turn(2, LEFT, 162, -90), turn(3, LEFT, 170, -90),
                turn(4, RIGHT, 12, 90), turn(5, RIGHT, 15, 90), turn(6, LEFT, 19, -90));
        var ride = new RawRide(points, hints, List.of(), NavigationRoutingMode.ROUND_TRIP, 4f, false);
        double stop = ride.track.match(point(-2, -7), 3).alongTrackMeters;
        double brake = stop / CYCLING_SPEED - 1.5;
        double departure = brake + 15;
        boolean arrived = false;
        for (long time = START_MS; time < 165_000; time += NORMAL_MS) {
            double seconds = (time - START_MS) / 1_000.0;
            var motion = stopAndResume(seconds, stop, brake, departure);
            var update = ride.sample(time, motion.along, motion.speed, NORMAL_MS);
            if (hasArrival(update, NavigationArrivalTurnEvents.DESTINATION_ARRIVAL_COMMAND)) {
                assertTrue("Arrival must wait for the real terminal road", motion.along >= ride.end() - 12);
                arrived = true;
                break;
            }
        }
        assertTrue("The later finish must still confirm", arrived);
    }

    @Test
    public void ridingThroughAnOnRoadWaypointConfirmsItDespiteEarlierFastTurnPolling() {
        verifyRideThroughWaypoint(60);
        verifyRideThroughWaypoint(10);
    }

    private static void verifyRideThroughWaypoint(double distanceAfterBend) {
        var bend = point(210, 0);
        var stop = ahead(bend, 25, distanceAfterBend);
        var turn = ahead(stop, 25, 18);
        var ride = new RawRide(List.of(point(0, 0), point(105, 0), bend, stop, turn, ahead(turn, 90, 160)),
                List.of(turn(2, LEFT, distanceAfterBend + 18, -65), turn(4, RIGHT, 160, 65)), List.of(stop),
                NavigationRoutingMode.BROUTER, 4f, false);
        boolean confirmed = false;
        boolean finished = false;
        long step = NORMAL_MS;
        for (long time = START_MS; time < 110_000; time += step) {
            double along = CYCLING_SPEED * (time - START_MS) / 1_000.0;
            var update = ride.sample(time, along, CYCLING_SPEED, step);
            assertFalse("A rider following the route should not be sent back to the waypoint",
                    update.shouldRecalculateRoute());
            confirmed |= hasArrival(update, NavigationArrivalTurnEvents.INTERMEDIATE_ARRIVAL_COMMAND);
            finished |= hasArrival(update, NavigationArrivalTurnEvents.DESTINATION_ARRIVAL_COMMAND);
            long interval = update.getSuggestedUpdateIntervalMs();
            step = interval > 0 ? interval : NORMAL_MS;
        }
        assertTrue(confirmed);
        assertTrue(finished);
    }

    @Test
    public void aPreviewThatVibratesForTheFirstTurnDoesNotConsumeTheUTurnVibration() {
        var first = point(160, 0);
        var second = ahead(first, 30, 20);
        var apex = ahead(second, 90, 14);
        var reverse = ahead(apex, 180, 4);
        var uTurn = turn(3, 15, 140, 180);
        var ride = new RawRide(List.of(point(0, 0), first, second, apex, reverse, ahead(reverse, 270, 140)),
                List.of(turn(1, LEFT, 20, -60), turn(2, RIGHT, 14, 60), uTurn), List.of(),
                NavigationRoutingMode.BROUTER, 5f, true);
        double uTurnAlong = ride.track.distanceAtPointIndex(3);
        var notices = new UTurnNotifications(uTurn);
        var dispatcher = new NavigationTurnEventDispatcher(notices);
        for (long time = START_MS + 750; ; time += NORMAL_MS) {
            double along = CYCLING_SPEED * (time - START_MS) / 1_000.0;
            if (along >= uTurnAlong) {
                break;
            }
            var update = ride.sample(time, along, CYCLING_SPEED, NORMAL_MS);
            if (uTurnAlong - along >= 8) {
                dispatcher.dispatch(update.turnEvents);
            }
        }
        assertNotNull("The ordered preview must remain", notices.preview);
        assertTrue(notices.preview.firstAlertDue());
        assertEquals(DirectionKind.RIGHT, notices.preview.vibrationDirection());
        assertTrue("The U-turn still needs its own vibration", notices.followUpVibration);
    }

    private static Motion stopAndResume(double seconds, double stop, double brake, double departure) {
        if (seconds < brake) {
            return new Motion(seconds * CYCLING_SPEED, CYCLING_SPEED);
        }
        if (seconds < brake + 3) {
            double t = seconds - brake;
            return new Motion(stop - CYCLING_SPEED * (3 - t) * (3 - t) / 6,
                    (float) (CYCLING_SPEED * (1 - t / 3)));
        }
        if (seconds <= departure) {
            return new Motion(stop, 0);
        }
        double t = seconds - departure;
        double ramp = Math.min(3, t);
        return new Motion(stop + CYCLING_SPEED * (t - ramp + ramp * ramp / 6),
                (float) (CYCLING_SPEED * ramp / 3));
    }

    private static boolean hasArrival(NavigationLocationUpdateResult update, int command) {
        return update.turnEvents.stream().anyMatch(event -> event.type == NavigationTurnEvent.Type.IMMINENT
                && event.hint.command == command);
    }

    private static LatLon point(double east, double north) {
        return new LatLon(north / 111_320, east / 111_320);
    }

    private static LatLon ahead(LatLon point, double bearing, double distance) {
        double radians = Math.toRadians(bearing);
        return new LatLon(point.lat + distance * Math.cos(radians) / 111_320,
                point.lon + distance * Math.sin(radians) / 111_320);
    }

    private static VoiceHint turn(int index, int command, double distance, int angle) {
        return new VoiceHint(index, command, 0, distance, angle);
    }

    private record Motion(double along, float speed) { }

    private static final class UTurnNotifications implements NavigationTurnEventDispatcher.TurnNotificationSink {
        private final VoiceHint uTurn;
        private NavigationTurnPreview preview;
        private boolean followUpVibration;

        UTurnNotifications(VoiceHint uTurn) {
            this.uTurn = uTurn;
        }

        @Override
        public void sendTurnPreviewNotification(NavigationTurnPreview value) {
            if (value.followUp() == uTurn) {
                preview = value;
            }
        }

        @Override
        public void sendImminentTurnNotification(VoiceHint hint, double distanceMeters, double timeSeconds) {
            followUpVibration |= hint == uTurn;
        }
    }

    private static final class RawRide {
        private final NavigationSession session = new NavigationSession();
        private final PolylineIndex track;
        private final float accuracy;
        private final boolean single;

        RawRide(List<LatLon> points, List<VoiceHint> hints, List<LatLon> stops, NavigationRoutingMode mode,
                float accuracy, boolean single) {
            this.accuracy = accuracy;
            this.single = single;
            track = new PolylineIndex(points);
            var route = new GeoJsonRoute(points, hints, end() / CYCLING_SPEED, end());
            var request = new NavigationRequest(mode, TREKKING_PROFILE, null, DESTINATION,
                    points.get(points.size() - 1), stops, 1_000);
            session.loadRequest(request);
            NavigationSessionResourceAdapter.start(session, TEXT, LOAD_MS);
            sample(LOAD_MS, 0, 0, NORMAL_MS);
            var snapshot = session.prepareRouteRequest(true, LOAD_MS);
            assertNotNull(snapshot);
            NavigationSessionResourceAdapter.applyRouteResult(session, TEXT, snapshot, route, LOAD_MS, LOAD_MS, single);
        }

        double end() {
            return track.totalLengthMeters();
        }

        NavigationLocationUpdateResult sample(long time, double along, float speed, long interval) {
            var position = track.pointAtDistance(along);
            var fix = location(position.lat, position.lon, time, accuracy);
            fix.setTime(time, time);
            fix.setSpeed(along < end() ? speed : 0);
            fix.setSpeedAccuracyMetersPerSecond(.2f);
            if (speed > 0 && along < end()) {
                var before = track.pointAtDistance(Math.max(0, along - 2));
                var after = track.pointAtDistance(along + 2);
                fix.setBearing((float) GeoMath.bearingDegrees(before.lat, before.lon, after.lat, after.lon));
                fix.setBearingAccuracyDegrees(7f);
            }
            return NavigationSessionResourceAdapter.onRawLocationChanged(session, TEXT, fix, time, interval, single);
        }
    }
}
