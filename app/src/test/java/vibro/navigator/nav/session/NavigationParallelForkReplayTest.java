package vibro.navigator.nav.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.LEFT;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.RIGHT;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.START_MS;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.point;
import static vibro.navigator.nav.session.NavigationRoutedFixReplay.turn;

import java.util.List;

import org.junit.Test;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.guidance.RouteDeviationPolicy;
import vibro.navigator.nav.model.NavigationRoutingMode;
import vibro.navigator.nav.route.PolylineIndex;

public class NavigationParallelForkReplayTest {
    private static final float SPEED = 4.2f;
    private static final int FORK = 130;
    private static final int SPACING = 10;

    @Test
    public void repeatedOpposingProjectionsRecoverAtOrdinaryGpsAccuracy() {
        verifyFork(1_000, 12, true, true);
        verifyFork(3_000, 10, true, false);
    }

    @Test
    public void theCorrectRoadAndOneBiasedFixDoNotConfirmDeparture() {
        verifyFork(1_000, 12, false, true);
        verifyFork(3_000, 10, false, false);
    }

    private static void verifyFork(long step, float accuracy, boolean wrong, boolean measuredCourse) {
        var points = List.of(point(0, 0), point(FORK, 0), point(480, 0), point(480, -85), point(580, -85),
                point(580, SPACING), point(480, SPACING), point(-80, SPACING), point(-80, 80));
        var hints = List.of(turn(2, RIGHT, 85), turn(3, LEFT, 100), turn(4, LEFT, 95), turn(5, LEFT, 650),
                turn(7, RIGHT, 70));
        var ride = new NavigationRoutedFixReplay(points, hints, List.of(), NavigationRoutingMode.BROUTER,
                SPEED, accuracy, false);
        var path = new PolylineIndex(wrong
                ? List.of(points.get(0), points.get(1), point(FORK + 15, SPACING), point(440, SPACING))
                : List.of(points.get(0), point(440, 0)));
        for (long time = START_MS; time < 100_000; time += step) {
            double along = SPEED * (time - START_MS) / 1_000.0;
            var observed = observation(path, time, along, wrong);
            var result = ride.accept(time, observed, accuracy, step, measuredCourse ? SPEED : Float.NaN,
                    measuredCourse ? course(path, along) : Double.NaN);
            if (result.shouldRecalculateRoute()) {
                assertTrue("Only the sustained departure should reroute", wrong);
                assertEquals(RouteDeviationPolicy.Reason.BEARING_MISMATCH, result.getRerouteNotice().reason);
                assertTrue("Expected a prompt reroute after the fork", (along - FORK) / SPEED <= 18);
                return;
            }
        }
        assertFalse("Expected a reroute on the sustained wrong branch", wrong);
    }

    private static LatLon observation(PolylineIndex path, long time, double along, boolean wrong) {
        var position = path.pointAtDistance(along);
        return !wrong && time == 46_000 ? new LatLon(point(0, SPACING).lat, position.lon) : position;
    }

    private static double course(PolylineIndex path, double along) {
        var before = path.pointAtDistance(along - 2);
        var after = path.pointAtDistance(along + 2);
        return GeoMath.bearingDegrees(before.lat, before.lon, after.lat, after.lon);
    }
}
