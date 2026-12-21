package vibro.navigator.nav.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static vibro.navigator.nav.guidance.NavigationArrivalTurnEvents.DESTINATION_ARRIVAL_COMMAND;
import static vibro.navigator.nav.guidance.NavigationArrivalTurnEvents.INTERMEDIATE_ARRIVAL_COMMAND;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.NORMAL_MS;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.START_MS;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.hasAlert;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.nextInterval;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.point;

import java.util.List;

import org.junit.Test;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.model.NavigationRoutingMode;

public class NavigationArrivalTurnaroundReplayTest {
    private static final float ACCURACY = 6f;
    private static final double ADDRESS = 152;
    private static final double BRAKING = 2.8;
    private static final float RETURN_SPEED = 2.2f;

    @Test
    public void returnsToTheDestinationAfterAnOvershootWithLateralGpsBias() {
        var trace = new Trace(5.5f, 166, 750);
        verifyAddress(trace, false, false);
        verifyAddress(trace, false, true);
    }

    @Test
    public void sameRoadReturnAfterOvershootingARequiredWaypointKeepsTheNextTarget() {
        verifyAddress(new Trace(5.5f, 166, 750), true, true);
        verifyAddress(new Trace(7f, 168, 750), true, false);
    }

    @Test
    public void aRoundTripCanFinishAfterPassingAndReturningToItsStart() {
        var start = point(ADDRESS, 0);
        var points = List.of(start, point(ADDRESS, 150), point(0, 150), point(0, 0), point(110, 0), start);
        var trace = new Trace(5.5f, 166, 750);
        var ride = new NavigationRoutedFixReplay(points, List.of(), List.of(), NavigationRoutingMode.ROUND_TRIP,
                trace.speed, ACCURACY, false);
        long approach = START_MS + Math.round(ride.track.distanceAtPointIndex(3) * 1_000 / trace.speed);
        for (long time = START_MS; time < approach; time += NORMAL_MS) {
            var update = ride.sample(time, (time - START_MS) * trace.speed / 1_000, trace.speed, ACCURACY, NORMAL_MS);
            assertFalse(update.shouldRecalculateRoute());
            assertFalse(hasAlert(update, 5, DESTINATION_ARRIVAL_COMMAND));
        }
        replay(ride, trace, true, approach, 5, DESTINATION_ARRIVAL_COMMAND).assertIndependentConfirmation();
    }

    private static void verifyAddress(Trace trace, boolean waypoint, boolean fixed) {
        var address = point(ADDRESS, 0);
        var points = waypoint ? List.of(point(0, 0), point(110, 0), address, point(240, 0))
                : List.of(point(0, 0), point(110, 0), address);
        var ride = new NavigationRoutedFixReplay(points, List.of(), waypoint ? List.of(address) : List.of(),
                NavigationRoutingMode.BROUTER, trace.speed, ACCURACY, false);
        var arrival = replay(ride, trace, fixed, START_MS, 2,
                waypoint ? INTERMEDIATE_ARRIVAL_COMMAND : DESTINATION_ARRIVAL_COMMAND);
        arrival.assertIndependentConfirmation();
        if (waypoint) {
            assertEquals(1, ride.remainingTargetCount());
            assertEquals(List.of(), ride.replacementStops(arrival.time));
        }
    }

    private static Arrival replay(NavigationRoutedFixReplay ride, Trace trace, boolean fixed, long start, int index,
            int command) {
        long step = NORMAL_MS;
        long firstStopped = -1;
        double atAddress = trace.returnStart() + (trace.apex - ADDRESS) / RETURN_SPEED;
        for (long time = start + trace.phase; time <= start + (atAddress + 12) * 1_000; time += step) {
            double seconds = (time - start) / 1_000.0;
            if (seconds >= atAddress && firstStopped < 0) {
                firstStopped = time;
            }
            var travel = trace.travelAt(seconds, atAddress);
            var update = ride.accept(time, travel.position(seconds), ACCURACY, step, travel.speed, travel.course);
            assertFalse("A short turnaround should not require a replacement", update.shouldRecalculateRoute());
            if (hasAlert(update, index, command)) {
                return new Arrival(time, firstStopped);
            }
            step = fixed ? NORMAL_MS : nextInterval(update);
        }
        throw new AssertionError("Expected the address to confirm after returning on its own street");
    }

    private record Trace(float speed, double apex, long phase) {
        double brakeStart() {
            return apex / speed - speed / (2 * BRAKING);
        }

        double returnStart() {
            return brakeStart() + speed / BRAKING + 2;
        }

        Travel travelAt(double seconds, double atAddress) {
            if (seconds < brakeStart()) {
                return new Travel(seconds * speed, speed, 90);
            }
            double toApex = returnStart() - 2 - seconds;
            if (toApex > 0) {
                return new Travel(apex - .5 * BRAKING * toApex * toApex, (float) (BRAKING * toApex), 90);
            }
            if (seconds < returnStart()) {
                return new Travel(apex, 0, Double.NaN);
            }
            if (seconds < atAddress) {
                return new Travel(apex - RETURN_SPEED * (seconds - returnStart()), RETURN_SPEED, 270);
            }
            return new Travel(ADDRESS, 0, Double.NaN);
        }
    }

    private record Travel(double east, float speed, double course) {
        LatLon position(double seconds) {
            double lateralBias = 5 * Math.min(1, Math.max(0, (east - 100) / 40)) + .6 * Math.sin(seconds * .53);
            return point(east, lateralBias);
        }
    }

    private record Arrival(long time, long firstStopped) {
        void assertIndependentConfirmation() {
            assertTrue("Only independently timed stopped positions should finish this trace",
                    firstStopped >= 0 && time - firstStopped >= 3_000);
        }
    }
}
