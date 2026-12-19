package vibro.navigator.nav.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.directions.DirectionKind;
import vibro.navigator.nav.format.TestNavigationTextResources;
import vibro.navigator.nav.guidance.NavigationTurnEventDispatcher;
import vibro.navigator.nav.guidance.NavigationTurnPreview;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.VoiceHint;

public class NavigationCloseTurnHapticRegressionTest extends NavigationSessionRouteStateTestSupport {
    private static final float SPEED = 3.5f;
    private static final float ACCURACY = 5f;

    @Test
    public void earlySameDirectionPreviewKeepsAnIndependentHapticAlertBetweenTurns() {
        var points = List.of(point(-140, 0), point(0, 0), point(0, -16), point(-160, -16), point(-160, -150));
        var index = new PolylineIndex(points);
        var first = new VoiceHint(1, 5, 0, 16, 90);
        var second = new VoiceHint(2, 5, 0, 160, 90);
        var route = new GeoJsonRoute(points, List.of(first, second, new VoiceHint(3, 2, 0, 150, -90)),
                index.totalLengthMeters() / SPEED, index.totalLengthMeters());
        var state = new NavigationSessionRouteState();
        var request = new NavigationRequest(TREKKING_PROFILE, DESTINATION, points.get(points.size() - 1), List.of());
        state.applyRouteResult(TestNavigationTextResources.metric(), snapshot(request), route, null, ACCURACY, 9_000);

        var notifications = new HapticsOnly(second);
        var dispatcher = new NavigationTurnEventDispatcher(notifications);
        double firstAlong = index.distanceAtPointIndex(1);
        double secondAlong = index.distanceAtPointIndex(2);
        for (long time = 11_000; ; time += 3_000) {
            double along = SPEED * (time - 10_000) / 1000.0;
            if (along >= secondAlong) {
                break;
            }
            var position = index.pointAtDistance(along);
            var fix = location(position.lat, position.lon, time, ACCURACY);
            fix.setTime(time, time);
            fix.setSpeed(SPEED);
            fix.setSpeedAccuracyMetersPerSecond(.2f);
            var update = state.evaluateLocation(fix, SPEED, false, true, ACCURACY,
                    along < firstAlong ? 90.0 : 180.0, time, 0, false);
            assertFalse(update.shouldRecalculateRoute());
            dispatcher.dispatch(update.turnEvents);
        }

        assertNotNull(notifications.preview);
        assertEquals(first, notifications.preview.first());
        assertEquals(second, notifications.preview.followUp());
        assertTrue(notifications.preview.firstAlertDue());
        assertEquals(DirectionKind.RIGHT, notifications.preview.vibrationDirection());
        assertTrue(notifications.preview.followUpTimeSeconds() > 5);
        assertTrue("The second turn needs its own haptic alert with usable notice", notifications.secondNotice >= 8);
    }

    private static LatLon point(double east, double north) {
        return new LatLon(north / 111_320, east / 111_320);
    }

    private static final class HapticsOnly implements NavigationTurnEventDispatcher.TurnNotificationSink {
        private final VoiceHint second;
        private NavigationTurnPreview preview;
        private double secondNotice;

        HapticsOnly(VoiceHint second) {
            this.second = second;
        }

        @Override
        public void sendTurnPreviewNotification(NavigationTurnPreview value) {
            preview = value;
        }

        @Override
        public void sendImminentTurnNotification(VoiceHint hint, double distanceMeters, double timeSeconds) {
            if (hint == second) {
                secondNotice = distanceMeters;
            }
        }
    }
}
