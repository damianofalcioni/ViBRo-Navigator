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
import vibro.navigator.nav.guidance.NavigationArrivalTurnEvents;
import vibro.navigator.nav.location.NavigationLocationUpdateResult;
import vibro.navigator.nav.model.NavigationRoutingMode;

public class NavigationRoutedArrivalReplayTest {
    private static final float CYCLING_SPEED = 5.5f;
    private static final double BRAKE_SECONDS = 3;

    @Test
    public void routeArrivalCannotConfirmOnTheEarlierParallelStreet() {
        var points = List.of(point(-270, 0), point(14, 0), point(14, -110), point(120, -110),
                point(120, 10), point(0, 10));
        var hints = List.of(turn(1, RIGHT, 110), turn(2, LEFT, 106), turn(3, LEFT, 120), turn(4, LEFT, 120));
        float speed = 4.2f;
        var ride = new NavigationRoutedFixReplay(points, hints, List.of(), NavigationRoutingMode.BROUTER,
                speed, 4, false);
        long step = NORMAL_MS;
        boolean announcedLastTurn = false;
        for (long time = START_MS + 750; time < 215_000; time += step) {
            double along = secondsAt(time) * speed;
            var fix = ride.sample(time, along, speed, 4, step);
            assertFalse(fix.shouldRecalculateRoute());
            announcedLastTurn |= hasAlert(fix, 4, LEFT);
            if (arrived(fix, 5)) {
                assertTrue("Earlier street must not be eligible for arrival", along > ride.end() - 15);
                assertTrue("The legal approach must retain guidance", announcedLastTurn);
                return;
            }
            step = nextInterval(fix);
        }
        throw new AssertionError("Expected confirmation at the real entrance");
    }

    @Test
    public void aCoarseFixAtAnEarlierTrafficStopCannotUnlockTheLoopFinish() {
        verifyEarlierLoopStop(-2);
        verifyEarlierLoopStop(0);
    }

    private static void verifyEarlierLoopStop(double stopEast) {
        var points = List.of(point(0, 0), point(0, 155), point(-155, 155), point(-155, -7), point(12, -7),
                point(12, -19), point(0, -19), point(0, 0));
        var hints = List.of(turn(1, LEFT, 155), turn(2, LEFT, 162), turn(3, LEFT, 167), turn(4, RIGHT, 12),
                turn(5, RIGHT, 12), turn(6, LEFT, 19));
        var ride = new NavigationRoutedFixReplay(points, hints, List.of(), NavigationRoutingMode.ROUND_TRIP,
                CYCLING_SPEED, 8, false);
        double stop = ride.track.match(point(stopEast, -7), 3).alongTrackMeters;
        double stoppedAt = stop / CYCLING_SPEED + BRAKE_SECONDS / 2;
        boolean sentCoarseFix = false;
        for (long time = START_MS; time < 185_000; time += NORMAL_MS) {
            double seconds = secondsAt(time);
            var travel = stopAndResume(seconds, stop, stoppedAt);
            boolean coarse = !sentCoarseFix && seconds >= stoppedAt + 1;
            sentCoarseFix |= coarse;
            var fix = ride.sample(time, travel.along, travel.speed, coarse ? 32 : 8, NORMAL_MS);
            assertFalse(fix.shouldRecalculateRoute());
            if (arrived(fix, 7)) {
                assertTrue("The replay must contain the poor fix", sentCoarseFix);
                assertTrue("No arrival at the traffic stop", travel.along >= ride.end() - 12);
                return;
            }
        }
        throw new AssertionError("Expected arrival on the true terminal approach");
    }

    @Test
    public void theLoopFinishesWhenTheFilterCutsAcrossTheLastTwoCorners() {
        verifyParallelFinish(8, 16, 5.5f, 10, 0, true, 750);
        verifyParallelFinish(15, 16, 5.5f, 10, -4, true, 750);
        verifyParallelFinish(8, 18, 4.2f, 4, -3, false, 0);
        verifyParallelFinish(10, 16, 4.2f, 8, -4, true, 1_500);
    }

    private static void verifyParallelFinish(int spacing, int connector, float speed, float accuracy, int offset,
            boolean dynamic, long phase) {
        var points = List.of(point(0, 0), point(0, 170), point(-175, 170), point(-175, -spacing),
                point(connector, -spacing), point(connector, 0), point(0, 0));
        var hints = List.of(turn(1, LEFT, 175), turn(2, LEFT, 170 + spacing), turn(3, LEFT, 175 + connector),
                turn(4, LEFT, spacing), turn(5, LEFT, connector));
        var ride = new NavigationRoutedFixReplay(points, hints, List.of(), NavigationRoutingMode.ROUND_TRIP,
                speed, accuracy, true);
        double stoppedAt = ride.end() / speed + BRAKE_SECONDS / 2;
        long step = NORMAL_MS;
        for (long time = START_MS + phase; secondsAt(time) <= stoppedAt + 12; time += step) {
            double along = brakingTravel(secondsAt(time), ride.end(), stoppedAt, speed).along;
            var position = ride.track.pointAtDistance(along);
            double fraction = Math.max(0, Math.min(1, (along - ride.end() + 95) / 35));
            var biased = new LatLon(position.lat + point(0, offset * fraction).lat, position.lon);
            var fix = ride.accept(time, biased, accuracy, step, Float.NaN, Double.NaN);
            assertFalse(fix.shouldRecalculateRoute());
            if (arrived(fix, 6)) {
                assertTrue("Arrival must wait for the return street", along >= ride.end() - connector);
                return;
            }
            step = dynamic ? nextInterval(fix) : NORMAL_MS;
        }
        throw new AssertionError("Expected the trip to finish once the rider returns to the start");
    }

    private static Travel stopAndResume(double time, double stop, double stoppedAt) {
        if (time < stoppedAt) {
            return brakingTravel(time, stop, stoppedAt, CYCLING_SPEED);
        }
        double departure = Math.max(0, time - stoppedAt - 16);
        double ramp = Math.min(BRAKE_SECONDS, departure);
        return new Travel(stop + CYCLING_SPEED * (departure - ramp + ramp * ramp / 6),
                (float) (CYCLING_SPEED * ramp / BRAKE_SECONDS));
    }

    private static Travel brakingTravel(double time, double target, double stoppedAt, float speed) {
        double remaining = Math.max(0, stoppedAt - time);
        if (remaining > BRAKE_SECONDS) {
            return new Travel(time * speed, speed);
        }
        return new Travel(target - speed * remaining * remaining / (2 * BRAKE_SECONDS),
                (float) (speed * remaining / BRAKE_SECONDS));
    }

    private static boolean arrived(NavigationLocationUpdateResult fix, int index) {
        return hasAlert(fix, index, NavigationArrivalTurnEvents.DESTINATION_ARRIVAL_COMMAND);
    }

    private static double secondsAt(long time) {
        return (time - START_MS) / 1_000.0;
    }

    private record Travel(double along, float speed) { }
}
