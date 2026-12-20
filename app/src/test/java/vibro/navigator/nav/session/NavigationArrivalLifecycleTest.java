package vibro.navigator.nav.session;

import java.util.Collections;
import java.util.Arrays;
import org.junit.Test;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.format.TestNavigationTextResources;
import vibro.navigator.nav.location.NavigationLocationUpdateResult;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.model.NavigationRoutingMode;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.VoiceHint;
import static org.junit.Assert.*;

public class NavigationArrivalLifecycleTest extends NavigationSessionRouteStateTestSupport {
    private static final LatLon TARGET = new LatLon(0, .003);

    @Test
    public void routedArrivalMustRestartConfirmationAfterPause() {
        checkRoutedPause(false);
    }

    @Test
    public void intermediateArrivalMustRestartConfirmationAfterPause() {
        checkRoutedPause(true);
    }

    @Test
    public void straightLineArrivalMustRestartConfirmationAfterPause() {
        checkStraightLinePause(false);
    }

    @Test
    public void straightLineIntermediateArrivalMustRestartConfirmationAfterPause() {
        checkStraightLinePause(true);
    }

    @Test
    public void routeAppliedWhilePausedCannotSeedTheResumedArrivalWindow() {
        NavigationSession session = new NavigationSession();
        LatLon nearbyTarget = new LatLon(0, 8.0 / 111_320);
        session.loadRequest(new NavigationRequest(TREKKING_PROFILE, DESTINATION, nearbyTarget, Collections.emptyList()));
        assertTrue(NavigationSessionResourceAdapter.start(session, TestNavigationTextResources.metric(), 1_000));
        session.setActiveLocationProviders("gps");
        acceptNearTarget(session, 1_000);
        var pending = session.prepareRouteRequest(true, 1_000);
        assertNotNull(pending);
        assertTrue(session.pause());
        GeoJsonRoute route = new GeoJsonRoute(Arrays.asList(new LatLon(0, 0), nearbyTarget),
                Collections.emptyList(), 8, 8);
        assertTrue(NavigationSessionResourceAdapter.applyRouteResult(session, TestNavigationTextResources.metric(),
                pending, route, 1_000, 3_000).isEmpty());
        assertTrue(session.resume());
        assertTrue("Route application during pause cannot restore pre-pause arrival evidence",
                acceptNearTarget(session, 5_000).turnEvents.isEmpty());
        assertEquals(100, acceptNearTarget(session, 8_000).turnEvents.get(0).hint.command);
    }

    @Test
    public void nativeFinalBeelineMustRestartConfirmationAfterPause() {
        NavigationSession session = new NavigationSession();
        NavigationRequest request = new NavigationRequest(TREKKING_PROFILE, DESTINATION, TARGET, Collections.emptyList());
        session.loadRequest(request);
        assertTrue(NavigationSessionResourceAdapter.start(session, TestNavigationTextResources.metric(), 1_000));
        NavigationSessionRouteState state = session.components.routeState;
        GeoJsonRoute route = new GeoJsonRoute(Arrays.asList(new LatLon(0, 0), new LatLon(0, .002), TARGET),
                Collections.singletonList(new VoiceHint(1, 16, 0, 111, 0)), 180, 333);
        state.applyRouteResult(TestNavigationTextResources.metric(), snapshot(request), route,
                location(0, 0, 1_000), 0, 500);
        state.evaluateLocation(location(0, .002, 2_000), 0, 5, null, 2_000, 0);
        assertTrue(state.isBeelineGuidanceActive());
        assertTrue(evaluate(state, 5_000).turnEvents.isEmpty());
        assertTrue(session.pause());
        assertTrue(session.resume());
        assertTrue(evaluate(state, 8_000).turnEvents.isEmpty());
        assertTrue(state.isBeelineGuidanceActive());
        var arrived = evaluate(state, 11_000);
        assertEquals(100, arrived.turnEvents.get(0).hint.command);
        assertEquals(3_000L, arrived.getSuggestedUpdateIntervalMs());
    }

    @Test
    public void overlappingStartMatchDoesNotHideTheContinuouslyMatchedRoundTripFinish() {
        var origin = new LatLon(0, 0);
        var junction = new LatLon(0, .001);
        var apex = new LatLon(.001, .002);
        var route = new GeoJsonRoute(Arrays.asList(origin, junction, apex, junction, origin),
                Collections.emptyList(), 500, Double.NaN);
        var components = new NavigationSessionRouteState().components;
        var geometry = components.geometryState;
        geometry.loadRoute(route, true);
        var index = geometry.polylineIndex();
        var finish = new PolylineIndex.Match(0, index.totalLengthMeters(), 270, 3);
        var start = index.match(origin, -1);
        var originFix = location(0, 0, 1_000);
        assertSame(start, geometry.matchForRoadArrival(originFix, start, finish, 5, 1_000, 0, null));

        assertFalse(components.arrivalDetector.isDestinationReached(
                location(apex.lat, apex.lon, 1_000), 5, index.match(apex, -1), 1_000));
        assertFalse(observeFinalLeg(components, finish, 42, 3_000));
        assertFalse(observeFinalLeg(components, finish, 32, 6_000));
        assertFalse(observeFinalLeg(components, finish, 22, 9_000));
        assertFalse(observeFinalLeg(components, finish, 12, 12_000));
        assertTrue(observeFinalLeg(components, finish, 4, 15_000));
    }

    @Test
    public void aSingleFinishMatchCannotEndARoundTripAtAnEarlierPassByTheStart() {
        var origin = new LatLon(0, 0);
        var junction = new LatLon(0, .001);
        var apex = new LatLon(.001, .002);
        var route = new GeoJsonRoute(Arrays.asList(origin, junction, apex, junction, origin),
                Collections.emptyList(), 500, Double.NaN);
        var components = new NavigationSessionRouteState().components;
        var geometry = components.geometryState;
        geometry.loadRoute(route, true);
        var index = geometry.polylineIndex();
        var apexMatch = index.match(apex, -1);
        assertFalse(components.arrivalDetector.isDestinationReached(
                location(apex.lat, apex.lon, 1_000), 5, apexMatch, 1_000));
        geometry.matchContinuity().rememberIfTrusted(location(apex.lat, apex.lon, 1_000), apexMatch, true, true);

        var finish = new PolylineIndex.Match(0, index.totalLengthMeters(), 270, 3);
        var noisy = location(0, 8.0 / 111_195, 7_000);
        var firstFinishMatch = new PolylineIndex.Match(0, finish.alongTrackMeters - 8, 270, 3);
        assertFalse(components.arrivalDetector.isDestinationReached(noisy, 5, firstFinishMatch, 7_000));
        geometry.matchContinuity().rememberIfTrusted(noisy, firstFinishMatch, true, true);

        var corrected = location(0, 1.0 / 111_195, 10_000);
        var outbound = index.match(new LatLon(corrected.getLatitude(), corrected.getLongitude()), -1);
        var arrivalMatch = geometry.matchForRoadArrival(corrected, outbound, finish, 5, 10_000, 0, null);
        assertSame(outbound, arrivalMatch);
        assertFalse(components.arrivalDetector.isDestinationReached(corrected, 5, arrivalMatch, 10_000));
    }

    @Test
    public void roundTripCanConfirmTheFinishWhenAGapReanchorsRoadGuidanceToTheStart() {
        verifyInterruptedFinish(11_000, false, false, false);
    }

    @Test
    public void roundTripCanConfirmTheFinishAfterALongerManualPause() {
        verifyInterruptedFinish(45_000, true, false, false);
    }

    @Test
    public void roundTripCanConfirmTheFinishAfterACoarseFix() {
        verifyInterruptedFinish(3_000, false, true, false);
    }

    @Test
    public void roundTripCanConfirmTheFinishAfterAProviderChange() {
        verifyInterruptedFinish(3_000, false, false, true);
    }

    private static void verifyInterruptedFinish(long gapMs, boolean pause, boolean weakFix, boolean handover) {
        var origin = new LatLon(0, 0);
        var junction = new LatLon(0, .001);
        var apex = new LatLon(.001, .002);
        var route = new GeoJsonRoute(Arrays.asList(origin, junction, apex, junction, origin),
                Collections.emptyList(), 500, Double.NaN);
        var components = new NavigationSessionRouteState().components;
        var geometry = components.geometryState;
        geometry.loadRoute(route, true);
        var index = geometry.polylineIndex();
        assertFalse(components.arrivalDetector.isDestinationReached(
                location(apex.lat, apex.lon, 1_000), 5, index.match(apex, -1), 1_000));
        var finish = new PolylineIndex.Match(0, index.totalLengthMeters(), 270, 3);
        assertFalse(observeFinalLeg(components, finish, 62, 3_000));
        assertFalse(observeFinalLeg(components, finish, 50, 6_000));

        var startMatch = index.match(origin, -1);
        if (pause) {
            geometry.clearArrivalEvidence();
        }
        if (weakFix) {
            var weak = location(0, 0, 7_000);
            weak.setAccuracy(32f);
            assertFalse(components.arrivalDetector.isDestinationReached(weak, 32,
                    geometry.matchForRoadArrival(weak, startMatch, startMatch, 32, 7_000, 0, null), 7_000));
            geometry.matchContinuity().rememberIfTrusted(weak, startMatch, true, true);
        }
        long firstTime = 6_000 + gapMs;
        String provider = handover ? "fused" : "gps";
        if (handover) {
            observeHandedOverApproach(components, firstTime, provider);
            firstTime += 6_000;
        }
        var firstAfterGap = location(0, 0, firstTime);
        firstAfterGap.setProvider(provider);
        assertFalse(components.arrivalDetector.isDestinationReached(firstAfterGap, 5,
                geometry.matchForRoadArrival(firstAfterGap, startMatch, startMatch, 5, firstTime, 0, null), firstTime));
        geometry.matchContinuity().rememberIfTrusted(firstAfterGap, startMatch, true, true);
        long time = firstTime + 3_000;
        var fix = location(0, 0, time);
        fix.setProvider(provider);
        var arrivalMatch = geometry.matchForRoadArrival(fix, startMatch, startMatch, 5, time, 0, null);
        assertEquals(finish.alongTrackMeters, arrivalMatch.alongTrackMeters, .01);
        assertTrue(components.arrivalDetector.isDestinationReached(fix, 5, arrivalMatch, time));
    }

    private static void observeHandedOverApproach(NavigationSessionRouteComponents components, long time, String provider) {
        var geometry = components.geometryState;
        var earlierLeg = new PolylineIndex.Match(0, 45, 90, 0);
        for (long fixTime : new long[]{time, time + 3_000}) {
            var fix = location(0, 45.0 / 111_195, fixTime);
            fix.setProvider(provider);
            var match = geometry.matchForRoadArrival(fix, earlierLeg, earlierLeg, 5, fixTime, 0, null);
            assertFalse(components.arrivalDetector.isDestinationReached(fix, 5, match, fixTime));
            geometry.matchContinuity().rememberIfTrusted(fix, earlierLeg, true, true);
        }
    }

    @Test
    public void aReachableEarlierLegWinsOverRepeatedNearestFinishProjections() {
        var origin = new LatLon(0, 0);
        var junction = new LatLon(0, .001);
        var apex = new LatLon(.001, .002);
        var route = new GeoJsonRoute(Arrays.asList(origin, junction, apex, junction, origin),
                Collections.emptyList(), 500, Double.NaN);
        var components = new NavigationSessionRouteState().components;
        var geometry = components.geometryState;
        geometry.loadRoute(route, true);
        var index = geometry.polylineIndex();
        var apexMatch = index.match(apex, -1);
        assertFalse(components.arrivalDetector.isDestinationReached(
                location(apex.lat, apex.lon, 1_000), 5, apexMatch, 1_000));

        for (int step = 0; step < 4; step++) {
            double distance = 6 + step * 2;
            long time = 30_000L + step * 3_000L;
            var fix = location(0, distance / 111_195, time);
            var outbound = new PolylineIndex.Match(0, distance, 90, 0);
            var nearestFinish = new PolylineIndex.Match(0, index.totalLengthMeters() - distance, 270, 3);
            var match = step < 2 ? outbound : geometry.matchForRoadArrival(fix, nearestFinish, outbound, 5, time, 0, null);
            assertSame(outbound, match);
            assertFalse(components.arrivalDetector.isDestinationReached(fix, 5, match, time));
            geometry.matchContinuity().rememberIfTrusted(fix, outbound, true, true);
        }
    }

    private static boolean observeFinalLeg(NavigationSessionRouteComponents components,
            PolylineIndex.Match finish, double remainingMeters, long nowMs) {
        var geometry = components.geometryState;
        var index = geometry.polylineIndex();
        var position = index.pointAtDistance(finish.alongTrackMeters - remainingMeters);
        var fix = locationWithSpeed(position.lat, position.lon, nowMs, 4f);
        var roadMatch = new PolylineIndex.Match(0, finish.alongTrackMeters - remainingMeters, 270, 3);
        var nearest = index.match(position, -1);
        var arrivalMatch = geometry.matchForRoadArrival(fix, nearest, roadMatch, 5, nowMs, 0, null);
        boolean arrived = components.arrivalDetector.isDestinationReached(fix, 5, arrivalMatch, nowMs);
        geometry.matchContinuity().rememberIfTrusted(fix, roadMatch, true, true);
        return arrived;
    }

    private static void checkStraightLinePause(boolean intermediate) {
        NavigationSession session = new NavigationSession();
        NavigationRequest request = new NavigationRequest(NavigationRoutingMode.STRAIGHT_LINE, null,
                DESTINATION, TARGET, intermediate ? Collections.singletonList(TARGET) : Collections.emptyList());
        session.loadRequest(request);
        assertTrue(NavigationSessionResourceAdapter.start(session, TestNavigationTextResources.metric(), 1_000));
        StraightLineNavigationState state = session.components.straightLineState;
        assertTrue(evaluate(state, request, 2_000).turnEvents.isEmpty());
        assertTrue(session.pause());
        assertTrue(session.resume());
        assertTrue("Paused time cannot finish arrival confirmation", evaluate(state, request, 5_000).turnEvents.isEmpty());
        assertEquals(intermediate ? 101 : 100, evaluate(state, request, 8_000).turnEvents.get(0).hint.command);
        assertTrue(session.pause());
        assertTrue(session.resume());
        assertTrue(evaluate(state, request, 11_000).turnEvents.isEmpty());
        if (intermediate) {
            assertEquals(1, state.nextStopIndexForDisplay());
            assertEquals(100, evaluate(state, request, 14_000).turnEvents.get(0).hint.command);
        } else {
            assertTrue(state.isDestinationReachedForDisplay());
        }
    }

    private static void checkRoutedPause(boolean intermediate) {
        NavigationSession session = new NavigationSession();
        NavigationRequest request = new NavigationRequest(TREKKING_PROFILE, DESTINATION, TARGET,
                intermediate ? Collections.singletonList(TARGET) : Collections.emptyList());
        session.loadRequest(request);
        assertTrue(NavigationSessionResourceAdapter.start(session, TestNavigationTextResources.metric(), 1_000));
        NavigationSessionRouteState state = session.components.routeState;
        state.applyRouteResult(TestNavigationTextResources.metric(), snapshot(request), routeWithoutHints(),
                location(0, 0, 1_000), 0, 500);
        assertTrue(evaluate(state, 2_000).turnEvents.isEmpty());
        assertTrue(session.pause());
        assertTrue(session.resume());
        assertTrue("Paused time cannot finish arrival confirmation", evaluate(state, 5_000).turnEvents.isEmpty());
        assertEquals(intermediate ? 101 : 100, evaluate(state, 8_000).turnEvents.get(0).hint.command);
        assertTrue(session.pause());
        assertTrue(session.resume());
        assertTrue(evaluate(state, 11_000).turnEvents.isEmpty());
        if (intermediate) {
            assertTrue(state.remainingIntermediateStops(request.stops).isEmpty());
            assertEquals(100, evaluate(state, 14_000).turnEvents.get(0).hint.command);
        } else {
            assertTrue(state.isDestinationReached());
        }
    }

    private static NavigationRouteEvaluation evaluate(NavigationSessionRouteState state, long time) {
        return state.evaluateLocation(location(TARGET.lat, TARGET.lon, time), 0, 5, null, time, 0);
    }

    private static NavigationRouteEvaluation evaluate(StraightLineNavigationState state, NavigationRequest request, long time) {
        return state.evaluateLocation(request, location(TARGET.lat, TARGET.lon, time), 0, true, 5, null, time, 0);
    }

    private static NavigationLocationUpdateResult acceptNearTarget(NavigationSession session, long time) {
        return NavigationSessionResourceAdapter.onRawLocationChanged(session, TestNavigationTextResources.metric(),
                location(0, 0, time), time, 3_000);
    }
}
