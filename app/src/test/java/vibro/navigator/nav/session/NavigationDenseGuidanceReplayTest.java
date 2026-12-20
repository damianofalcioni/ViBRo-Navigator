package vibro.navigator.nav.session;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.LEFT;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.NORMAL_MS;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.RIGHT;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.START_MS;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.hasAlert;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.nextInterval;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.point;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.turn;

import java.util.List;

import org.junit.Test;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.directions.DirectionKind;
import vibro.navigator.nav.guidance.NavigationArrivalTurnEvents;
import vibro.navigator.nav.guidance.NavigationTurnEventDispatcher;
import vibro.navigator.nav.guidance.NavigationTurnPreview;
import vibro.navigator.nav.route.VoiceHint;
import vibro.navigator.nav.location.NavigationLocationUpdateResult;
import vibro.navigator.nav.model.NavigationRoutingMode;

public class NavigationDenseGuidanceReplayTest {
    @Test
    public void twoRightTurnsDoNotHideTheLeftAfterTheDogleg() {
        verifyDogleg(32, 5.1f, 10, 2_000, true);
        verifyDogleg(26, 5.5f, 8, 1_500, false);
    }

    private static void verifyDogleg(int connector, float speed, float accuracy, long phase, boolean dynamic) {
        var points = List.of(point(-150, 0), point(0, 0), point(0, -12), point(-connector, -12),
                point(-connector, -132));
        var hints = List.of(turn(1, RIGHT, 12), turn(2, RIGHT, connector), turn(3, LEFT, 120));
        var ride = new NavigationRoutedFixReplay(points, hints, List.of(), NavigationRoutingMode.BROUTER,
                speed, accuracy, true);
        double left = ride.track.distanceAtPointIndex(3);
        long step = NORMAL_MS;
        for (long time = START_MS + phase; distanceAt(time, speed) <= left - 10; time += step) {
            var fix = ride.accept(time, ride.track.pointAtDistance(distanceAt(time, speed)), accuracy, step,
                    Float.NaN, Double.NaN);
            assertFalse(fix.shouldRecalculateRoute());
            if (hasAlert(fix, 3, LEFT)) {
                return;
            }
            step = dynamic ? nextInterval(fix) : NORMAL_MS;
        }
        throw new AssertionError("Expected the outgoing left turn with at least 10 m of notice");
    }

    @Test
    public void aJitteryFirstCornerDoesNotHideTheWalkingFollowUp() {
        float speed = 1.45f;
        float accuracy = 4;
        long start = START_MS + 2_250;
        var points = List.of(point(-150, 0), point(0, 0), point(0, -12), point(26, -12), point(26, -132));
        var hints = List.of(turn(1, RIGHT, 12), turn(2, LEFT, 26), turn(3, RIGHT, 120));
        var ride = new NavigationRoutedFixReplay(points, hints, List.of(), NavigationRoutingMode.BROUTER,
                speed, accuracy, false);
        long step = NORMAL_MS;
        double nextTurn = ride.track.distanceAtPointIndex(2);
        boolean offered = false;
        var notifications = new LeftVibration();
        var dispatcher = new NavigationTurnEventDispatcher(notifications);
        for (long time = start; distanceAt(time, speed) <= nextTurn - 3; time += step) {
            var fix = walkingSample(ride, time, start, step, speed, accuracy);
            assertFalse(fix.shouldRecalculateRoute());
            offered |= distanceAt(time, speed) <= nextTurn - 5 && hasAlert(fix, 2, LEFT);
            dispatcher.dispatch(fix.turnEvents);
            step = nextInterval(fix);
        }
        assertTrue("Expected advance notice of the left turn", offered);
        assertTrue("The left must also have a directional vibration", notifications.requested);
    }

    private static NavigationLocationUpdateResult walkingSample(NavigationRoutedFixReplay ride, long time, long start,
            long interval, float speed, float accuracy) {
        double along = distanceAt(time, speed);
        var position = ride.track.pointAtDistance(along);
        boolean beforeFirst = along < ride.track.distanceAtPointIndex(1);
        double error = 3 * Math.sin(((time - start) / 3_000.0 + 7) * 2.399963);
        var offset = beforeFirst ? point(0, error) : point(error, 0);
        var observed = new LatLon(position.lat + offset.lat, position.lon + offset.lon);
        return ride.accept(time, observed, accuracy, interval, speed, beforeFirst ? 90 : 180);
    }

    @Test
    public void theNextCornerIsAnnouncedAfterConfirmingARequiredStopAtAJunction() {
        float speed = 4.2f;
        float accuracy = 4;
        var waypoint = point(0, 0);
        var points = List.of(point(-220, 0), waypoint, point(0, -22), point(160, -22), point(160, -182));
        var hints = List.of(turn(1, RIGHT, 22), turn(2, LEFT, 160), turn(3, RIGHT, 160));
        var ride = new NavigationRoutedFixReplay(points, hints, List.of(waypoint), NavigationRoutingMode.BROUTER,
                speed, accuracy, false);
        double stop = ride.track.distanceAtPointIndex(1);
        double target = ride.track.distanceAtPointIndex(2);
        long step = NORMAL_MS;
        boolean confirmed = false;
        for (long time = START_MS + 1_250; time < 100_000; time += step) {
            var travel = stopAndResume((time - START_MS) / 1_000.0, stop, speed);
            var fix = ride.sample(time, travel.along, travel.speed, accuracy, step);
            assertFalse(fix.shouldRecalculateRoute());
            confirmed |= hasAlert(fix, 1, NavigationArrivalTurnEvents.INTERMEDIATE_ARRIVAL_COMMAND);
            if (hasAlert(fix, 2, LEFT)) {
                assertTrue("The arrival barrier must be confirmed before posting left", confirmed);
                assertTrue("Expected advance notice", travel.along <= target - 8);
                return;
            }
            step = nextInterval(fix);
        }
        throw new AssertionError("The left turn was not announced after the stop");
    }

    private static Travel stopAndResume(double seconds, double at, float speed) {
        double brakingSeconds = 2.5;
        double stoppedAt = at / speed + brakingSeconds / 2;
        double remaining = stoppedAt - seconds;
        if (remaining > brakingSeconds) {
            return new Travel(seconds * speed, speed);
        }
        if (remaining > 0) {
            return new Travel(at - speed * remaining * remaining / (2 * brakingSeconds),
                    (float) (speed * remaining / brakingSeconds));
        }
        double departure = Math.max(0, seconds - stoppedAt - 6);
        double ramp = Math.min(3, departure);
        return new Travel(at + speed * (departure - ramp + ramp * ramp / 6), (float) (speed * ramp / 3));
    }

    private static double distanceAt(long time, float speed) {
        return (time - START_MS) / 1_000.0 * speed;
    }

    private record Travel(double along, float speed) { }

    private static final class LeftVibration implements NavigationTurnEventDispatcher.TurnNotificationSink {
        private boolean requested;

        @Override
        public void sendImminentTurnNotification(VoiceHint hint, double distanceMeters, double timeSeconds) {
            requested |= hint.indexInTrack == 2 && hint.command == LEFT;
        }

        @Override
        public void sendTurnPreviewNotification(NavigationTurnPreview preview) {
            requested |= preview.firstAlertDue() && preview.first().indexInTrack == 2
                    && preview.vibrationDirection() == DirectionKind.LEFT;
        }
    }
}
