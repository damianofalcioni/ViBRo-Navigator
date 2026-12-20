package vibro.navigator.nav.session;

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

import java.util.List;

import org.junit.Test;

import vibro.navigator.nav.location.NavigationLocationUpdateResult;
import vibro.navigator.nav.model.NavigationRoutingMode;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.RouteStartApproach;
import vibro.navigator.nav.route.VoiceHint;

public class NavigationRoadEntryReplayTest {
    @Test
    public void drivewayReturnKeepsTheNextTurnWithoutRerouting() {
        verifyDrivewayReturn(1.5f, 5, true);
        verifyDrivewayReturn(1.8f, 10, false);
    }

    private static void verifyDrivewayReturn(float speed, float accuracy, boolean single) {
        var start = point(0, 0);
        var entry = point(130, 0);
        var bend = point(130 + 11 * .65, 11);
        var stop = point(130, 22);
        var junction = point(146, 0);
        var next = point(146, -68);
        var finish = point(296, -68);
        var planned = List.of(start, entry, stop, entry, junction, next, finish);
        var hints = List.of(beeline(1, 22), beeline(2, 22), turn(4, RIGHT, 68), turn(5, LEFT, 150));
        var ride = new NavigationRoutedFixReplay(planned, hints, List.of(stop), NavigationRoutingMode.BROUTER,
                speed, accuracy, single);
        var path = new PolylineIndex(List.of(start, entry, bend, stop, bend, entry, junction, next, finish));
        double stopTime = path.distanceAtPointIndex(3) / speed;
        long step = NORMAL_MS;
        boolean reachedStop = false;
        boolean announcedTurn = false;
        for (long time = START_MS; time < START_MS + 300_000; time += step) {
            double elapsed = (time - START_MS) / 1_000.0;
            double travelledSeconds = Math.max(elapsed - 10, Math.min(elapsed, stopTime));
            double along = travelledSeconds * speed;
            var update = drivewayFix(ride, path, time, step, along, speed, accuracy, travelledSeconds == stopTime);
            assertFalse("The bent driveway is not an off-route road departure", update.shouldRecalculateRoute());
            reachedStop |= hasAlert(update, 2, INTERMEDIATE_ARRIVAL_COMMAND);
            announcedTurn |= hasAlert(update, 4, RIGHT) && along < path.distanceAtPointIndex(6) - 1;
            if (hasAlert(update, 6, DESTINATION_ARRIVAL_COMMAND)) {
                assertTrue(reachedStop && announcedTurn);
                return;
            }
            step = nextInterval(update);
        }
        throw new AssertionError("Expected the required visit, advance turn and final arrival");
    }

    private static NavigationLocationUpdateResult drivewayFix(NavigationRoutedFixReplay ride, PolylineIndex path,
            long time, long step, double along, float speed, float accuracy, boolean holding) {
        boolean moving = !holding && along < path.totalLengthMeters();
        return ride.accept(time, path.pointAtDistance(along), accuracy, step, moving ? speed : 0f,
                moving ? course(path, along) : Double.NaN);
    }

    @Test
    public void aNativeStartBeelineCanStillBeInProgressWhenRoadTurnsTakeOver() {
        var points = List.of(point(32, 32), point(0, 0), point(18, 0), point(18, -78), point(173, -78));
        var hints = List.of(beeline(0, Math.hypot(32, 32)), turn(2, RIGHT, 78), turn(3, LEFT, 155));
        float speed = 1.7f;
        var ride = new NavigationRoutedFixReplay(points, hints, List.of(), NavigationRoutingMode.BROUTER, speed, 8, true);
        long step = NORMAL_MS;
        boolean announcedTurn = false;
        for (long time = START_MS + 750; time < START_MS + 210_000; time += step) {
            double along = speed * (time - START_MS) / 1_000.0;
            var update = ride.sample(time, along, speed, 8, step);
            assertFalse(update.shouldRecalculateRoute());
            announcedTurn |= hasAlert(update, 2, RIGHT) && along < ride.track.distanceAtPointIndex(2) - 1;
            if (hasAlert(update, 4, DESTINATION_ARRIVAL_COMMAND)) {
                assertTrue(announcedTurn);
                return;
            }
            step = nextInterval(update);
        }
        throw new AssertionError("Expected the advance road turn and destination arrival");
    }

    private static VoiceHint beeline(int index, double distance) {
        return new VoiceHint(index, RouteStartApproach.BEELINE_COMMAND, 0, distance, 0);
    }
}
