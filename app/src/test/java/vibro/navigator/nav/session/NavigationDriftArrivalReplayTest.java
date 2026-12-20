package vibro.navigator.nav.session;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static vibro.navigator.nav.guidance.NavigationArrivalTurnEvents.DESTINATION_ARRIVAL_COMMAND;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.LEFT;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.NORMAL_MS;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.RIGHT;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.START_MS;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.course;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.hasAlert;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.nextInterval;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.point;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.turn;

import java.util.List;

import org.junit.Test;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.model.NavigationRoutingMode;

public class NavigationDriftArrivalReplayTest {
    private static final float CYCLING_SPEED = 4.2f;

    @Test
    public void driftingTowardAnEarlierParallelRoadDoesNotEraseTheFinalApproach() {
        var points = List.of(point(-220, 0), point(70, 0), point(70, -85), point(-155, -85), point(-155, 10), point(-55, 10));
        var hints = List.of(turn(1, RIGHT, 85), turn(2, RIGHT, 225), turn(3, RIGHT, 95), turn(4, RIGHT, 100));
        var ride = new NavigationRoutedFixReplay(points, hints, List.of(), NavigationRoutingMode.BROUTER,
                CYCLING_SPEED, 9, false);
        double brakingAt = ride.end() / CYCLING_SPEED - 1.5;
        long step = NORMAL_MS;
        for (long time = START_MS + 750; seconds(time) <= brakingAt + 15; time += step) {
            double t = seconds(time);
            double brakingTime = Math.max(0, Math.min(3, t - brakingAt));
            double along = CYCLING_SPEED * (Math.min(t, brakingAt) + brakingTime - brakingTime * brakingTime / 6);
            double lateralBias = 9 * Math.max(0, Math.min(1, (along - ride.end() + 37) / 22));
            var position = ride.track.pointAtDistance(along);
            var update = ride.accept(time, new LatLon(position.lat - point(0, lateralBias).lat, position.lon),
                    9, step, (float) (CYCLING_SPEED * (1 - brakingTime / 3)),
                    brakingTime < 3 ? course(ride.track, along) : Double.NaN);
            assertFalse(update.shouldRecalculateRoute());
            if (hasAlert(update, 5, DESTINATION_ARRIVAL_COMMAND)) {
                assertTrue("Only the real access road can finish this route", along >= ride.end() - 13);
                return;
            }
            step = nextInterval(update);
        }
        throw new AssertionError("Expected arrival despite lateral drift toward the earlier road");
    }

    @Test
    public void inferredCourseCanCorroborateTheFinalLegAfterAShortConnector() {
        var points = List.of(point(-220, 0), point(0, 0), point(0, 12), point(-28, 12));
        var ride = new NavigationRoutedFixReplay(points, List.of(turn(1, LEFT, 12), turn(2, LEFT, 28)),
                List.of(), NavigationRoutingMode.BROUTER, 6, 10, false);
        double brakingAt = ride.end() / 6 - 1.5;
        for (long time = START_MS + 750; seconds(time) <= brakingAt + 15; time += NORMAL_MS) {
            double t = seconds(time);
            double brakingTime = Math.max(0, Math.min(3, t - brakingAt));
            double along = 6 * (Math.min(t, brakingAt) + brakingTime - brakingTime * brakingTime / 6);
            double fade = Math.max(0, Math.min(1, (along - ride.end() + 28) / 22));
            double lateralBias = fade * (8 + .9 * Math.sin(t * .6) + .6 * Math.cos(t * .29));
            var position = ride.track.pointAtDistance(along);
            var update = ride.accept(time, new LatLon(position.lat - point(0, lateralBias).lat, position.lon),
                    10, NORMAL_MS, Float.NaN, Double.NaN);
            assertFalse(update.shouldRecalculateRoute());
            if (hasAlert(update, 3, DESTINATION_ARRIVAL_COMMAND)) {
                assertTrue(along >= ride.end() - 13);
                return;
            }
        }
        throw new AssertionError("Expected the two advancing terminal projections to corroborate arrival");
    }

    private static double seconds(long time) {
        return (time - START_MS) / 1_000.0;
    }
}
