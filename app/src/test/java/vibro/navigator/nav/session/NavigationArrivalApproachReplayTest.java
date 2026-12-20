package vibro.navigator.nav.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static vibro.navigator.nav.guidance.NavigationArrivalTurnEvents.DESTINATION_ARRIVAL_COMMAND;
import static vibro.navigator.nav.guidance.NavigationArrivalTurnEvents.INTERMEDIATE_ARRIVAL_COMMAND;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.LEFT;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.NORMAL_MS;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.RIGHT;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.START_MS;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.course;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.hasAlert;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.nextInterval;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.point;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.turn;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.location.NavigationLocationUpdateResult;
import vibro.navigator.nav.model.NavigationRoutingMode;

public class NavigationArrivalApproachReplayTest {
    private static final float CYCLING_SPEED = 4.2f;

    @Test
    public void aSharedStreetCanFinishAfterAGapOrManualPauseWithoutRevisitingTheStop() {
        verifySharedStreetFinish(false, false);
        verifySharedStreetFinish(false, true);
        verifySharedStreetFinish(true, false);
    }

    private static void verifySharedStreetFinish(boolean pause, boolean fixed) {
        var points = List.of(point(0, 0), point(110, 0), point(215, 0), point(215, -90), point(380, -90),
                point(380, 90), point(215, 90), point(215, 0), point(180, 0));
        var hints = List.of(turn(2, RIGHT, 90), turn(3, LEFT, 165), turn(4, LEFT, 180), turn(5, LEFT, 165),
                turn(6, LEFT, 90), turn(7, RIGHT, 35));
        var ride = new NavigationRoutedFixReplay(points, hints, List.of(points.get(4)), NavigationRoutingMode.BROUTER,
                CYCLING_SPEED, 5, false);
        double atStop = ride.track.distanceAtPointIndex(4) / CYCLING_SPEED;
        double atFinish = ride.end() / CYCLING_SPEED + 12;
        long recovered = START_MS + Math.round((atFinish + 2.25) * 1_000.0);
        long step = NORMAL_MS;
        int stopEvents = 0;
        long nextTime = START_MS;
        while (nextTime <= recovered + 12_000) {
            long time = resumeAfterGap(ride, pause, nextTime, recovered);
            var travel = travelAfterRequiredStop(seconds(time), atStop, ride.end());
            var update = ride.accept(time, ride.track.pointAtDistance(travel.along), 5, step, travel.speed,
                    travel.speed > 0 ? course(ride.track, travel.along) : Double.NaN);
            assertFalse(update.shouldRecalculateRoute());
            stopEvents += hasAlert(update, 4, INTERMEDIATE_ARRIVAL_COMMAND) ? 1 : 0;
            assertRemainingTargets(ride, time, recovered);
            if (hasAlert(update, 8, DESTINATION_ARRIVAL_COMMAND)) {
                assertTrue("Recovery needs fresh, independently timed fixes", time >= recovered + NORMAL_MS);
                assertEquals(1, stopEvents);
                return;
            }
            step = fixed ? NORMAL_MS : nextInterval(update);
            nextTime = time + step;
        }
        throw new AssertionError("Expected the correct return to finish after recovery");
    }

    private static void assertRemainingTargets(NavigationRoutedFixReplay ride, long time, long recovered) {
        if (time >= recovered) {
            assertEquals("Only the destination is still pending", 1, ride.remainingTargetCount());
        }
    }

    private static long resumeAfterGap(NavigationRoutedFixReplay ride, boolean pause, long time, long recovered) {
        if (time < recovered - 10_000 || time >= recovered) {
            return time;
        }
        if (pause) {
            assertTrue(ride.pause(time));
            assertTrue(ride.resume(recovered));
        }
        return recovered;
    }

    private static Travel travelAfterRequiredStop(double seconds, double atStop, double end) {
        if (seconds >= atStop && seconds < atStop + 12) {
            return new Travel(atStop * CYCLING_SPEED, 0f);
        }
        double along = (seconds < atStop ? seconds : seconds - 12) * CYCLING_SPEED;
        return along >= end ? new Travel(end, 0f) : new Travel(along, CYCLING_SPEED);
    }

    @Test
    public void anEarlierPassCannotConsumeARequiredStopOrRemoveItFromAReplacement() {
        verifyRequiredStop(false);
        verifyRequiredStop(true);
    }

    private static void verifyRequiredStop(boolean missTurn) {
        var stop = point(0, 10);
        var points = List.of(point(-270, 0), point(14, 0), point(14, -110), point(120, -110), point(120, 10),
                stop, point(-150, 10), point(-150, 130), point(-350, 130));
        var hints = List.of(turn(1, RIGHT, 110), turn(2, LEFT, 106), turn(3, LEFT, 120), turn(4, LEFT, 120),
                turn(6, RIGHT, 120), turn(7, LEFT, 200));
        var ride = new NavigationRoutedFixReplay(points, hints, List.of(stop), NavigationRoutingMode.BROUTER,
                CYCLING_SPEED, 4, false);
        var alerts = new ArrayList<Integer>();
        long step = NORMAL_MS;
        for (long time = START_MS + 750; time < 265_000; time += step) {
            double along = seconds(time) * CYCLING_SPEED;
            var update = missTurn ? ride.accept(time, point(along - 270, 0), 4, step, CYCLING_SPEED, 90)
                    : ride.sample(time, along, CYCLING_SPEED, 4, step);
            recordApproachAlerts(alerts, update);
            if (hasAlert(update, 5, INTERMEDIATE_ARRIVAL_COMMAND)) {
                assertFalse(missTurn);
                assertEquals(List.of(2, 3, 4), alerts);
                assertTrue(Math.abs(ride.track.distanceAtPointIndex(5) - along) <= 16);
                return;
            }
            if (update.shouldRecalculateRoute()) {
                assertTrue("Only the actual missed turn should request a replacement", missTurn);
                assertEquals(List.of(stop), ride.replacementStops(time));
                return;
            }
            step = nextInterval(update);
        }
        throw new AssertionError("Expected the real stop or the missed-turn replacement");
    }

    private static void recordApproachAlerts(List<Integer> alerts, NavigationLocationUpdateResult update) {
        for (int hint = 2; hint <= 4; hint++) {
            if (hasAlert(update, hint, LEFT) && !alerts.contains(hint)) {
                alerts.add(hint);
            }
        }
    }

    private record Travel(double along, float speed) { }

    private static double seconds(long time) {
        return (time - START_MS) / 1_000.0;
    }
}
