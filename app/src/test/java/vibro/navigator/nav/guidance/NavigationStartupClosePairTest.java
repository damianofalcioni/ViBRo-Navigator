package vibro.navigator.nav.guidance;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.VoiceHint;

public class NavigationStartupClosePairTest {
    private static final float SPEED = 4.2f;
    private static final float ACCURACY = 3f;

    @Test
    public void normalModePreservesBothTurnsWithSlowStartupCallbacks() {
        verifyOrderedPreview(false);
    }

    @Test
    public void singleModePreservesBothTurnsWithSlowStartupCallbacks() {
        verifyOrderedPreview(true);
    }

    private static void verifyOrderedPreview(boolean singleInstructionMode) {
        var points = List.of(point(-130, 0), point(0, 0), point(0, -15.4), point(-130, -15.4));
        var index = new PolylineIndex(points);
        var first = new VoiceHint(1, 5, 0, 15.4, 90);
        var second = new VoiceHint(2, 5, 0, 130, 90);
        var route = new GeoJsonRoute(points, List.of(first, second), index.totalLengthMeters() / SPEED,
                index.totalLengthMeters());
        var turns = new NavigationTurnState();
        turns.onRouteApplied(route, index, List.of(), null, 0f, ACCURACY);
        double firstAlong = index.distanceAtPointIndex(1);
        var events = new ArrayList<NavigationTurnEvent>();
        sample(events, turns, route, index, firstAlong - 30, 0, 1_000, singleInstructionMode);
        assertEquals(1_000L, sample(events, turns, route, index, firstAlong - 20, 0, 3_350, singleInstructionMode));
        sample(events, turns, route, index, firstAlong - 10, 0, 5_850, singleInstructionMode);
        // This accepted fix still projects just before the first turn; the next leaves <5 m to the second.
        sample(events, turns, route, index, firstAlong - .2, 0, 8_250, singleInstructionMode);
        sample(events, turns, route, index, firstAlong + 11.1, 1, 10_900, singleInstructionMode);

        var preview = events.stream().filter(event -> event.preview != null).findFirst().orElseThrow();
        assertNotNull(preview.preview);
        assertEquals(first, preview.preview.first());
        assertEquals(second, preview.preview.followUp());
        assertTrue(preview.distanceMeters >= 8.0);
        assertTrue(preview.preview.firstAlertDue() || events.stream().takeWhile(event -> event != preview)
                .anyMatch(event -> event.hint == first && event.type == NavigationTurnEvent.Type.IMMINENT));
    }

    private static long sample(List<NavigationTurnEvent> events, NavigationTurnState turns, GeoJsonRoute route,
            PolylineIndex index, double along, int segment, long measuredMs, boolean singleMode) {
        var fix = new NavigationLocation("gps");
        fix.setTime(measuredMs, measuredMs);
        fix.setSpeed(SPEED);
        fix.setSpeedAccuracyMetersPerSecond(.2f);
        fix.setAccuracy(ACCURACY);
        turns.recordLocation(fix, ACCURACY, false, true, measuredMs);
        var update = turns.evaluate(route, index, along, segment, 0f, Float.NaN, true, measuredMs, 0L, singleMode);
        events.addAll(update.turnEvents);
        return update.suggestedUpdateIntervalMs;
    }

    private static LatLon point(double east, double north) {
        return new LatLon(north / 111_320, east / 111_320);
    }
}
