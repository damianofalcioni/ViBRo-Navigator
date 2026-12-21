package vibro.navigator.nav.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static vibro.navigator.nav.session.NavigationRoadOrientationCueTest.closelySpacedRoundaboutRoute;
import static vibro.navigator.nav.session.NavigationRoadOrientationCueTest.evaluate;
import static vibro.navigator.nav.session.NavigationRoadOrientationCueTest.routeState;

import java.util.Arrays;

import org.junit.Test;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.format.TestNavigationTextResources;
import vibro.navigator.nav.guidance.NavigationTurnEvent;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionTrigger;
import vibro.navigator.nav.location.NavigationStationarySleep;
import vibro.navigator.nav.model.NavState;
import vibro.navigator.nav.orientation.NavigationHeadingSource;
import vibro.navigator.nav.presentation.NavStateCompassHeadingComposer;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.VoiceHint;

public class NavigationManeuverTransitionTest extends NavigationSessionRouteStateTestSupport {
    @Test
    public void shortRoundaboutKeepsFastFixesWhenTheApproachEtaGrows() {
        var route = closelySpacedRoundaboutRoute();
        var state = routeState(route);
        var turns = state.components.turnState;
        var index = state.components.geometryState.polylineIndex();
        double entry = index.distanceAtPointIndex(route.voiceHints.get(1).indexInTrack);
        double firstTurn = index.distanceAtPointIndex(route.voiceHints.get(0).indexInTrack);

        assertEquals(1_000L, turns.evaluate(route, index, firstTurn - 22, 0, 5f, 2_000L, 0L)
                .suggestedUpdateIntervalMs);
        assertEquals(1_000L, turns.evaluate(route, index, firstTurn - 20, 0, 1.2f, 3_000L, 0L)
                .suggestedUpdateIntervalMs);
        var entryFix = turns.evaluate(route, index, entry - 6, 1, 3f, 11_000L, 0L);
        assertTrue(entryFix.turnEvents.stream().anyMatch(event ->
                event.type == NavigationTurnEvent.Type.IMMINENT && event.hint.isRoundabout()));
    }

    @Test
    public void sustainedStopBeforeRoundaboutRelaxesPollingUntilDeparture() {
        var state = routeState(closelySpacedRoundaboutRoute());
        assertEquals(1_000L, approachInterval(state, 0.00080, 2_000L, 5f, false, true));
        assertEquals(1_000L, approachInterval(state, 0.00082, 3_000L, 0f, true, false));
        assertEquals(1_000L, approachInterval(state, 0.00082, 9_000L, 0f, true, false));
        assertEquals(3_000L, approachInterval(state, 0.00082, 11_000L, 0f, true, false));
        assertEquals(3_000L, approachInterval(state, 0.00083, 14_000L, 0f, false, false));
        assertEquals(3_000L, approachInterval(state, 0.00082, 17_000L, 0f, true, false));
        assertEquals(1_000L, approachInterval(state, 0.00085, 20_000L, 1.2f, false, false));
    }

    @Test
    public void reliableZeroSpeedRelaxesPollingAndPositionOnlyDepartureRestartsIt() {
        var state = routeState(closelySpacedRoundaboutRoute());
        assertEquals(1_000L, approachInterval(state, 0.00080, 2_000L, 5f, false, true));
        assertEquals(1_000L, approachInterval(state, 0.00082, 3_000L, 0f, false, false));
        assertEquals(3_000L, approachInterval(state, 0.00084, 11_000L, 0f, false, false));
        assertEquals(1_000L, approachInterval(state, 0.00092, 14_000L, Float.NaN, false, false));
    }

    @Test
    public void stopNearRoundaboutRelaxesCadenceWithOrWithoutSpeedMetadataAndMotionTrigger() {
        for (boolean hasTrigger : new boolean[]{false, true}) {
            verifyStopCadence(hasTrigger, 0f, .2f);
            verifyStopCadence(hasTrigger, 0f, Float.NaN);
            verifyStopCadence(hasTrigger, 0f, .45f);
            verifyStopCadence(hasTrigger, Float.NaN, Float.NaN);
        }
    }

    private static void verifyStopCadence(boolean hasTrigger, float speed, float speedAccuracy) {
        var state = routeState(closelySpacedRoundaboutRoute());
        var sleep = new NavigationStationarySleep(new TestMotionTrigger(hasTrigger), () -> { });
        var jitter = new double[]{0.00082, 0.00083, 0.00081};
        long interval = approachInterval(state, 0.00080, 2_000, 5f, false, true);
        assertEquals(1_000L, interval);
        long sleepReadyMs = -1;
        int fixIndex = 0;
        for (long nowMs = 3_000; nowMs <= 40_000; nowMs += interval) {
            var fix = stoppedFix(jitter[fixIndex++ % jitter.length], nowMs, speed, speedAccuracy);
            interval = state.evaluateLocation(fix, speed, false, false, fix.getAccuracy(), null, nowMs, 0L, false)
                    .getSuggestedUpdateIntervalMs();
            assertEquals(nowMs < 11_000 ? 1_000L : 3_000L, interval);
            if (sleep.observe(fix, fix, true, nowMs) && sleepReadyMs < 0) {
                sleepReadyMs = nowMs;
            }
        }
        assertTrue(hasTrigger ? sleepReadyMs >= 23_000 && sleepReadyMs <= 26_000 : sleepReadyMs < 0);
        assertEquals(1_000L, approachInterval(state, .00086, 41_000, 1.2f, false, true));
    }

    private static NavigationLocation stoppedFix(double longitude, long nowMs, float speed, float speedAccuracy) {
        var fix = location(0, longitude, nowMs, 7f);
        fix.setTime(nowMs, nowMs);
        if (Float.isFinite(speed)) {
            fix.setSpeed(speed);
        }
        if (Float.isFinite(speedAccuracy)) {
            fix.setSpeedAccuracyMetersPerSecond(speedAccuracy);
        }
        return fix;
    }

    private record TestMotionTrigger(boolean available) implements NavigationMotionTrigger {
        @Override public boolean arm(Runnable onMotion) { return available; }
        @Override public void cancel() { }
    }

    private static long approachInterval(NavigationSessionRouteState state, double longitude, long nowMs,
            float speedMps, boolean stationary, boolean moving) {
        NavigationLocation fix = location(0, longitude, nowMs);
        if (Float.isFinite(speedMps)) {
            fix.setSpeed(speedMps);
            fix.setSpeedAccuracyMetersPerSecond(0.2f);
        }
        return state.evaluateLocation(fix, speedMps, stationary, moving, fix.getAccuracy(), null, nowMs, 0L, false)
                .getSuggestedUpdateIntervalMs();
    }

    @Test
    public void stoppingAndTurningThePhoneKeepsTheAnnouncedLeftArc() {
        var first = new LatLon(0, 0);
        var bend = project(first, 15, 55);
        var left = project(bend, 4, 105);
        var route = new GeoJsonRoute(Arrays.asList(project(first, 100, 270), first, bend, left,
                project(left, 150, 85)),
                Arrays.asList(new VoiceHint(1, 3, 0, 19, -35), new VoiceHint(3, 3, 0, 150, -20)), 65, 269);
        var state = routeState(route);
        var before = project(first, 6, 270);
        evaluate(state, location(before.lat, before.lon, 2_000L));
        var between = project(first, 8, 55);
        var fix = location(between.lat, between.lon, 4_000L);
        assertTrue(evaluate(state, fix).turnEvents.stream().anyMatch(event ->
                event.type == NavigationTurnEvent.Type.IMMINENT && event.hint.indexInTrack == 3));
        var stopped = state.advanceDisplayState(NavigationDisplaySnapshot.builder(TestNavigationTextResources.metric())
                .location(fix, 0f, true, fix.getAccuracy())
                .heading(75.0, 0f, NavigationHeadingSource.ROUTE)
                .timing(NavState.NO_DEADLINE, 5_000L)
                .build());
        for (double heading : new double[]{75, 95, 55, 80}) {
            var source = heading == 75 ? NavigationHeadingSource.ROUTE : NavigationHeadingSource.COMPASS;
            stopped = NavStateCompassHeadingComposer.withHeading(stopped, heading, 7f, source);
            var compass = stopped.routeStatus.compassState;
            float arc = (compass.orientationCue.targetHeadingDegrees - compass.displayMode.headingDegrees + 540) % 360 - 180;
            assertTrue("The active left instruction must keep a left arc", arc < 0);
        }
    }

    private static LatLon project(LatLon point, double distance, double bearing) {
        double radians = Math.toRadians(bearing);
        return new LatLon(point.lat + distance * Math.cos(radians) / 111_195,
                point.lon + distance * Math.sin(radians) / 111_195);
    }
}
