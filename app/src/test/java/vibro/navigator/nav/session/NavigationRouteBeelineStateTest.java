package vibro.navigator.nav.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import vibro.navigator.R;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.compass.NavCompassHeadingRefresh;
import vibro.navigator.nav.format.NavigationTextResources;
import vibro.navigator.nav.format.TestNavigationTextResources;
import vibro.navigator.nav.guidance.NavigationTurnEvent;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.model.NavPauseStatus.LocationAvailability;
import vibro.navigator.nav.model.NavState;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.presentation.NavStateResourceComposer;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.RouteStartApproach;
import vibro.navigator.nav.route.VoiceHint;

public class NavigationRouteBeelineStateTest extends NavigationSessionRouteStateTestSupport {
    private static final LatLon STOP = new LatLon(0.001, 0.001);
    private static final LatLon DESTINATION_POINT = new LatLon(0.0, 0.003);

    @Test
    public void command16LegRemainsInactiveOutsideReachedRadiusAndActivatesInsideIt() {
        GeoJsonRoute route = new GeoJsonRoute(
                Arrays.asList(
                        new LatLon(0.0, 0.0),
                        new LatLon(0.0, 0.001),
                        new LatLon(0.0, 0.002)
                ),
                Collections.singletonList(new VoiceHint(
                        1,
                        RouteStartApproach.BEELINE_COMMAND,
                        0,
                        111.0,
                        0
                )),
                222.0,
                60.0
        );
        PolylineIndex index = new PolylineIndex(route.track);
        NavigationRouteBeelineState state = new NavigationRouteBeelineState();
        state.onRouteApplied(route, index);

        NavigationLocation beforeStart = location(0.0, 0.0008, 1_000L, 1f);
        assertFalse(state.activateIfReached(
                index.match(new LatLon(beforeStart.getLatitude(), beforeStart.getLongitude()), -1),
                beforeStart,
                20.0
        ));

        NavigationLocation atStart = location(0.0, 0.0009, 2_000L, 1f);
        assertTrue(state.activateIfReached(
                index.match(new LatLon(atStart.getLatitude(), atStart.getLongitude()), -1),
                atStart,
                20.0
        ));
    }

    @Test
    public void lossOfLocationHidesTheBeelineProjectionUntilGuidanceResumes() {
        var resources = TestNavigationTextResources.metric();
        var state = new NavigationSessionRouteState();
        state.applyRouteResult(resources, snapshot(requestWithStop()), routeWithIntermediateBeeline(),
                location(0, 0, 1_000, 3f), 1.4f, 500);
        var beelineStart = location(0, .001, 4_000, 3f);
        state.evaluateLocation(beelineStart, 1.4f, 3f, 0.0, 4_000, 0);
        var running = buildState(resources, state, beelineStart, 4_000);
        state.clearMotionEvidence(true);
        var paused = NavStateResourceComposer.withPauseState(resources, running, true);

        assertBeelineHidden(resources, running, LocationAvailability.WAITING);
        assertBeelineHidden(resources, paused, LocationAvailability.DISABLED);
        assertBeelineHidden(resources, paused, LocationAvailability.WAITING);

        state.clearMotionEvidence(false);
        var afterResume = location(.0003, .001, 8_000, 3f);
        state.evaluateLocation(afterResume, 1.4f, 3f, 0.0, 8_000, 0);
        var resumed = buildState(resources, state, afterResume, 8_000).routeStatus.compassState;
        assertNotNull(resumed.routeStartApproachProjection);
        assertNotNull(resumed.orientationCue);
    }

    private static void assertBeelineHidden(NavigationTextResources resources, NavState base,
            LocationAvailability availability) {
        var original = base.routeStatus.compassState;
        assertNotNull(original.routeStartApproachProjection);
        assertNotNull(original.orientationCue);
        var unavailable = NavStateResourceComposer.withLocationStatus(resources, base, availability);
        var compass = unavailable.routeStatus.compassState;
        assertSame(original.routePoints, compass.routePoints);
        assertNull(compass.orientationCue);
        assertNull(compass.routeStartApproachProjection);

        var refreshed = NavCompassHeadingRefresh.apply(compass, 30.0, 5f)
                .withDisplayMode(!compass.displayMode.movingScaleActive);
        assertNull(refreshed.orientationCue);
        assertNull(refreshed.routeStartApproachProjection);
    }

    @Test
    public void imminentAlertAtNativeBeelineHandoffConsumesDeferredInitialAlert() {
        var route = new GeoJsonRoute(List.of(new LatLon(0, 0), new LatLon(0, .001),
                new LatLon(0, .00118), new LatLon(.002, .00118)),
                List.of(new VoiceHint(0, RouteStartApproach.BEELINE_COMMAND, 0, 110, 0),
                        new VoiceHint(2, 2, 0, 20, -90)), 60, 353);
        var request = new NavigationRequest(TREKKING_PROFILE, DESTINATION, route.track.get(3), List.of());
        var state = new NavigationSessionRouteState();
        var start = location(0, 0, 1_000, 3f);
        var applied = state.applyRouteResult(TestNavigationTextResources.metric(), snapshot(request), route, start,
                4.5f, false, 1_000, 2_000, true);
        assertTrue(applied.isEmpty());
        state.clearMotionEvidence(false);

        state.evaluateLocation(location(0, .0004, 12_000, 3f), 4.5f, 3f, 90.0, 12_000, 0);
        var joined = state.evaluateLocation(location(0, .001, 28_000, 3f), 4.5f, 3f, 90.0, 28_000, 0);
        assertTrue(joined.turnEvents.stream().anyMatch(event -> event.type == NavigationTurnEvent.Type.IMMINENT
                && event.hint.indexInTrack == 2 && event.timeSeconds <= 5));

        var next = state.evaluateLocation(location(0, .00104, 29_000, 3f), 4.5f, 3f, 90.0, 29_000, 0);
        assertTrue(next.turnEvents.isEmpty());
    }

    @Test
    public void nearbyFutureBeelineStartDoesNotActivateWhileProgressIsOnAnEarlierLoop() {
        GeoJsonRoute route = new GeoJsonRoute(Arrays.asList(new LatLon(0, 0),
                new LatLon(0.002, 0), new LatLon(0.002, 0.002),
                new LatLon(0, 0.0001), new LatLon(0.001, 0.0001)),
                Collections.singletonList(new VoiceHint(3, 16, 0, 111, 0)), 200, 800);
        PolylineIndex index = new PolylineIndex(route.track);
        NavigationRouteBeelineState state = new NavigationRouteBeelineState();
        state.onRouteApplied(route, index);
        assertFalse(state.activateIfReached(new PolylineIndex.Match(0, 0, 0, 0),
                location(0, 0, 1_000L, 1f), 20));
        assertTrue(state.activateIfReached(new PolylineIndex.Match(
                0, index.distanceAtPointIndex(3) - 10, 225, 2),
                location(0, 0.0001, 4_000L, 1f), 20));
    }

    @Test
    public void reachedShortIntermediateSpurDoesNotActivateInboundLegAfterPassingIt() {
        LatLon routePoint = new LatLon(0.0, 0.001);
        LatLon nearbyStop = new LatLon(0.00005, 0.001);
        GeoJsonRoute route = new GeoJsonRoute(
                Arrays.asList(
                        new LatLon(0.0, 0.0),
                        routePoint,
                        nearbyStop,
                        routePoint,
                        new LatLon(0.0, 0.002)
                ),
                Arrays.asList(
                        new VoiceHint(1, RouteStartApproach.BEELINE_COMMAND, 0, 6.0, 0),
                        new VoiceHint(2, RouteStartApproach.BEELINE_COMMAND, 0, 6.0, 0)
                ),
                234.0,
                120.0
        );
        PolylineIndex index = new PolylineIndex(route.track);
        NavigationRouteBeelineState state = new NavigationRouteBeelineState();
        state.onRouteApplied(route, index);

        NavigationLocation reachedStopBeforeStart = location(0.0, 0.00095, 1_000L, 1f);
        PolylineIndex.Match beforeStartMatch = index.match(
                new LatLon(
                        reachedStopBeforeStart.getLatitude(),
                        reachedStopBeforeStart.getLongitude()
                ),
                -1
        );
        assertNotNull(beforeStartMatch);
        assertTrue(beforeStartMatch.alongTrackMeters < index.distanceAtPointIndex(1));
        assertTrue(state.activateIfReached(beforeStartMatch, reachedStopBeforeStart, 10.0));
        assertNotNull(state.completeIfReached(reachedStopBeforeStart, 10.0));
        assertTrue(state.isActive());

        NavigationLocation continuedOnRoute = location(0.0, 0.00105, 2_000L, 1f);
        assertNotNull(state.completeIfReached(continuedOnRoute, 10.0));
        assertFalse(state.isActive());
    }

    @Test
    public void intermediateBeelineAllowsAnyPathAndTargetsReturnLegAfterArrival() {
        NavigationTextResources textResources = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = requestWithStop();
        state.applyRouteResult(
                textResources,
                snapshot(request),
                routeWithIntermediateBeeline(),
                location(0.0, 0.0, 1_000L, 3f),
                1.4f,
                500L
        );

        NavigationRouteEvaluation started = state.evaluateLocation(
                location(0.0, 0.001, 2_000L, 3f),
                1.4f,
                3f,
                0.0,
                2_000L,
                0L
        );
        NavigationLocation offDirectPath = location(0.0005, 0.0015, 3_000L, 3f);
        NavigationRouteEvaluation offPath = state.evaluateLocation(
                offDirectPath,
                1.4f,
                3f,
                315.0,
                3_000L,
                0L
        );
        NavState offPathState = buildState(textResources, state, offDirectPath, 3_000L);

        assertFalse(started.shouldRecalculateRoute());
        assertFalse(offPath.shouldRecalculateRoute());
        assertFalse(offPath.isStableOnRouteSample());
        assertTrue(offPathState.routeStatus.guidance.nextLine.contains(
                textResources.getString(R.string.direction_beeline)
        ));
        assertNotNull(offPathState.routeStatus.compassState);
        assertNotNull(offPathState.routeStatus.compassState.routeStartApproachProjection);

        state.evaluateLocation(
                location(STOP.lat, STOP.lon, 4_000L, 3f),
                1.4f,
                3f,
                180.0,
                4_000L,
                0L
        );
        NavigationRouteEvaluation reachedStop = state.evaluateLocation(
                location(STOP.lat, STOP.lon, 7_000L, 3f),
                1.4f,
                3f,
                180.0,
                7_000L,
                0L
        );
        NavState returnState = buildState(
                textResources,
                state,
                location(STOP.lat, STOP.lon, 7_000L, 3f),
                7_000L
        );

        assertEquals(1, reachedStop.turnEvents.size());
        assertEquals(101, reachedStop.turnEvents.get(0).hint.command);
        assertTrue(returnState.routeStatus.guidance.nextLine.contains(
                textResources.getString(R.string.direction_beeline)
        ));
        assertTrue(returnState.routeStatus.guidance.afterNextLine.contains(
                textResources.getString(R.string.direction_turn_left)
        ));
        assertNotNull(returnState.routeStatus.compassState.routeStartApproachProjection);

        NavigationRouteEvaluation returnedToRoute = state.evaluateLocation(
                location(0.0, 0.001, 8_000L, 3f),
                1.4f,
                3f,
                180.0,
                8_000L,
                0L
        );
        NavState routedState = buildState(
                textResources,
                state,
                location(0.0, 0.001, 8_000L, 3f),
                8_000L
        );

        assertFalse(returnedToRoute.shouldRecalculateRoute());
        assertNotNull(routedState.routeStatus.compassState);
        assertNull(routedState.routeStatus.compassState.routeStartApproachProjection);
        assertTrue(routedState.routeStatus.guidance.nextLine.contains(
                textResources.getString(R.string.direction_turn_left)
        ));
    }

    @Test
    public void blockedRoadActionSkipsIntermediateTargetThenReturnTarget() {
        NavigationTextResources textResources = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = requestWithStop();
        state.applyRouteResult(
                textResources,
                snapshot(request),
                routeWithIntermediateBeeline(),
                location(0.0, 0.0, 1_000L, 3f),
                1.4f,
                500L
        );
        NavigationLocation atBeelineStart = location(0.0, 0.001, 2_000L, 3f);
        state.evaluateLocation(atBeelineStart, 1.4f, 3f, 0.0, 2_000L, 0L);

        assertTrue(state.performBlockedRoadAction(atBeelineStart, 3_000L).isTargetSkipped());
        assertTrue(state.remainingIntermediateStops(request.stops).isEmpty());
        NavState returnState = buildState(textResources, state, atBeelineStart, 3_000L);
        assertTrue(returnState.routeStatus.guidance.nextLine.contains(
                textResources.getString(R.string.direction_beeline)
        ));

        assertTrue(state.performBlockedRoadAction(atBeelineStart, 4_000L).isTargetSkipped());
        NavState routedState = buildState(textResources, state, atBeelineStart, 4_000L);
        assertTrue(routedState.routeStatus.guidance.nextLine.contains(
                textResources.getString(R.string.direction_turn_left)
        ));
    }

    @Test
    public void finalBeelineSuppressesDeviationUntilRequestedDestinationIsReached() {
        NavigationTextResources textResources = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = new NavigationRequest(
                TREKKING_PROFILE,
                DESTINATION,
                DESTINATION_POINT,
                Collections.emptyList()
        );
        GeoJsonRoute route = new GeoJsonRoute(
                Arrays.asList(
                        new LatLon(0.0, 0.0),
                        new LatLon(0.0, 0.001),
                        DESTINATION_POINT
                ),
                Collections.singletonList(new VoiceHint(
                        1,
                        RouteStartApproach.BEELINE_COMMAND,
                        0,
                        222.0,
                        0
                )),
                180.0,
                333.0
        );
        state.applyRouteResult(
                textResources,
                snapshot(request),
                route,
                location(0.0, 0.0, 1_000L, 3f),
                1.4f,
                500L
        );
        state.evaluateLocation(
                location(0.0, 0.001, 2_000L, 3f),
                1.4f,
                3f,
                90.0,
                2_000L,
                0L
        );

        NavigationRouteEvaluation offPath = state.evaluateLocation(
                location(0.001, 0.002, 3_000L, 3f),
                1.4f,
                3f,
                270.0,
                3_000L,
                0L
        );
        state.evaluateLocation(
                location(DESTINATION_POINT.lat, DESTINATION_POINT.lon, 4_000L, 3f),
                1.4f,
                3f,
                270.0,
                4_000L,
                0L
        );
        NavigationRouteEvaluation reached = state.evaluateLocation(
                location(DESTINATION_POINT.lat, DESTINATION_POINT.lon, 7_000L, 3f),
                1.4f,
                3f,
                270.0,
                7_000L,
                0L
        );

        assertFalse(offPath.shouldRecalculateRoute());
        assertEquals(1, reached.turnEvents.size());
        assertEquals(100, reached.turnEvents.get(0).hint.command);
    }

    @Test
    public void blockedRoadActionSkipsFinalBeelineAndKeepsTerminalState() {
        NavigationTextResources textResources = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = new NavigationRequest(
                TREKKING_PROFILE,
                DESTINATION,
                DESTINATION_POINT,
                Collections.emptyList()
        );
        GeoJsonRoute route = new GeoJsonRoute(
                Arrays.asList(
                        new LatLon(0.0, 0.0),
                        new LatLon(0.0, 0.001),
                        DESTINATION_POINT
                ),
                Collections.singletonList(new VoiceHint(
                        1,
                        RouteStartApproach.BEELINE_COMMAND,
                        0,
                        222.0,
                        0
                )),
                180.0,
                333.0
        );
        state.applyRouteResult(
                textResources,
                snapshot(request),
                route,
                location(0.0, 0.0, 1_000L, 3f),
                1.4f,
                500L
        );
        NavigationLocation atBeelineStart = location(0.0, 0.001, 2_000L, 3f);
        state.evaluateLocation(atBeelineStart, 1.4f, 3f, 90.0, 2_000L, 0L);

        assertTrue(state.performBlockedRoadAction(atBeelineStart, 3_000L).isTargetSkipped());
        NavState terminalState = buildState(textResources, state, atBeelineStart, 3_000L);
        assertTrue(terminalState.routeStatus.guidance.nextLine.contains(
                textResources.getString(R.string.direction_arrive)
        ));
        assertFalse(terminalState.routeStatus.blockedRoadActionAvailable);

        NavigationRouteEvaluation laterEvaluation = state.evaluateLocation(
                location(0.001, 0.002, 4_000L, 3f),
                1.4f,
                3f,
                270.0,
                4_000L,
                0L
        );
        assertFalse(laterEvaluation.shouldRecalculateRoute());
        assertTrue(laterEvaluation.turnEvents.isEmpty());
    }

    @NonNull
    private static NavigationRequest requestWithStop() {
        return new NavigationRequest(
                TREKKING_PROFILE,
                DESTINATION,
                DESTINATION_POINT,
                Collections.singletonList(STOP)
        );
    }

    @NonNull
    private static GeoJsonRoute routeWithIntermediateBeeline() {
        return new GeoJsonRoute(
                Arrays.asList(
                        new LatLon(0.0, 0.0),
                        new LatLon(0.0, 0.001),
                        STOP,
                        new LatLon(0.0, 0.001),
                        new LatLon(0.0, 0.002),
                        DESTINATION_POINT
                ),
                Arrays.asList(
                        new VoiceHint(1, RouteStartApproach.BEELINE_COMMAND, 0, 111.0, 0),
                        new VoiceHint(2, RouteStartApproach.BEELINE_COMMAND, 0, 111.0, 0),
                        new VoiceHint(4, 2, 0, 111.0, -90)
                ),
                300.0,
                555.0
        );
    }

    @NonNull
    private static NavState buildState(
            @NonNull NavigationTextResources textResources,
            @NonNull NavigationSessionRouteState state,
            @NonNull vibro.navigator.nav.location.NavigationLocation location,
            long nowMs
    ) {
        return state.buildState(
                textResources,
                location,
                1.4f,
                false,
                3f,
                null,
                null,
                null,
                NavState.NO_DEADLINE,
                nowMs,
                false,
                null,
                null
        );
    }
}
