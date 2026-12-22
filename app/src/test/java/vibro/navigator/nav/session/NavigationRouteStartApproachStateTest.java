package vibro.navigator.nav.session;

import vibro.navigator.nav.location.NavigationLocation;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import vibro.navigator.R;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.format.NavigationTextResources;
import vibro.navigator.nav.format.TestNavigationTextResources;
import vibro.navigator.nav.guidance.NavigationTurnEvent;
import vibro.navigator.nav.model.NavState;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.model.NavigationRoutingMode;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.VoiceHint;
import vibro.navigator.nav.routing.NavigationRouteRequestSnapshot;
import vibro.navigator.nav.routing.NavigationRouteRecalculationReason;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class NavigationRouteStartApproachStateTest {
    private static final String DESTINATION = "Destination";
    private static final String TREKKING_PROFILE = "trekking";

    @Test
    public void routeStartApproachHoldsOriginalRouteUntilUserReachesRouteThreshold() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = new NavigationRequest(
                TREKKING_PROFILE,
                DESTINATION,
                new LatLon(0.0, 0.003),
                Collections.emptyList()
        );
        NavigationLocation requestedStart = location(0.0, 0.0, 1_000L);

        List<NavigationTurnEvent> appliedEvents = state.applyRouteResult(
                context,
                snapshot(request, new LatLon(0.0, 0.0)),
                routeStartingAwayFromRequestedStart(),
                requestedStart,
                1.4f,
                500L
        );
        NavigationRouteEvaluation approachEvaluation = state.evaluateLocation(
                requestedStart,
                1.4f,
                3f,
                90.0,
                1_000L,
                0L
        );
        NavState approachState = buildState(context, state, requestedStart, 1_000L);

        assertTrue(appliedEvents.isEmpty());
        assertFalse(approachEvaluation.shouldRecalculateRoute());
        assertFalse(approachEvaluation.isStableOnRouteSample());
        assertEquals(3_000L, approachEvaluation.getSuggestedUpdateIntervalMs());
        assertTrue(approachState.routeStatus.guidance.nextLine.contains(context.getString(R.string.direction_beeline)));
        assertTrue(approachState.routeStatus.guidance.afterNextLine.contains(
                context.getString(R.string.direction_turn_left)
        ));
        assertNotNull(approachState.routeStatus.compassState);
        assertNotNull(approachState.routeStatus.compassState.routeStartApproachProjection);

        NavigationLocation routeStart = location(0.0, 0.001, 2_000L);
        NavigationRouteEvaluation reachedEvaluation = state.evaluateLocation(
                routeStart,
                1.4f,
                3f,
                90.0,
                2_000L,
                0L
        );
        NavState reachedState = buildState(context, state, routeStart, 2_000L);

        assertFalse(reachedEvaluation.shouldRecalculateRoute());
        assertTrue(reachedEvaluation.isStableOnRouteSample());
        assertEquals(1, reachedEvaluation.turnEvents.size());
        assertFalse(reachedState.routeStatus.guidance.nextLine.contains(context.getString(R.string.direction_beeline)));
        assertNotNull(reachedState.routeStatus.compassState);
        assertNull(reachedState.routeStatus.compassState.routeStartApproachProjection);
    }

    @Test
    public void deferredRouteStartTurnUsesTheDueAlertWhenJoiningTheRoad() {
        var route = new GeoJsonRoute(Arrays.asList(new LatLon(0, 0.001), new LatLon(0, 0.0011),
                new LatLon(0.002, 0.0011)), Collections.singletonList(new VoiceHint(1, 2, 0, 0, -90)), 36, 234);
        var state = startDeferredApproach(route);

        var joined = state.evaluateLocation(location(0, 0.001, 17_000), 5f, 3f, 90.0, 17_000, 0);
        assertTrue(joined.isStableOnRouteSample());
        assertEquals(1, joined.turnEvents.size());
        assertEquals(NavigationTurnEvent.Type.IMMINENT, joined.turnEvents.get(0).type);
        assertEquals(11.1, joined.turnEvents.get(0).distanceMeters, 0.2);

        var after = state.evaluateLocation(location(0.0001, 0.0011, 20_000), 5f, 3f, 0.0, 20_000, 0);
        assertTrue(after.turnEvents.stream().allMatch(event -> event.type == NavigationTurnEvent.Type.PASSED));
    }

    @Test
    public void deferredRouteStartTurnAnnouncesAnUpcomingTurnWhenJoiningTheRoad() {
        var state = startDeferredApproach(routeStartingAwayFromRequestedStart());

        var joined = state.evaluateLocation(location(0, 0.001, 17_000), 1.4f, 3f, 90.0, 17_000, 0);
        assertEquals(1, joined.turnEvents.size());
        assertEquals(NavigationTurnEvent.Type.INITIAL, joined.turnEvents.get(0).type);

        var next = state.evaluateLocation(location(0, 0.00102, 20_000), 1.4f, 3f, 90.0, 20_000, 0);
        assertTrue(next.turnEvents.isEmpty());
    }

    private static NavigationSessionRouteState startDeferredApproach(GeoJsonRoute route) {
        var resources = TestNavigationTextResources.metric();
        var start = new LatLon(0, 0);
        var request = new NavigationRequest(TREKKING_PROFILE, DESTINATION,
                route.track.get(route.track.size() - 1), Collections.emptyList());
        var state = new NavigationSessionRouteState();
        assertTrue(state.applyRouteResult(resources, snapshot(request, start), route,
                location(start.lat, start.lon, 1_000), 5f, false, 1_000, 2_000, true).isEmpty());
        state.clearMotionEvidence(false);
        state.evaluateLocation(location(0, 0.0007, 12_000), 5f, 3f, 90.0, 12_000, 0);
        return state;
    }

    @Test
    public void skippingRouteStartApproachHoldsRoadInstructionsUntilRejoining() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = new NavigationRequest(
                TREKKING_PROFILE,
                DESTINATION,
                new LatLon(0.0, 0.003),
                Collections.emptyList()
        );
        NavigationLocation requestedStart = location(0.0, 0.0, 1_000L);
        state.applyRouteResult(
                context,
                snapshot(request, new LatLon(0.0, 0.0)),
                routeStartingAwayFromRequestedStart(),
                requestedStart,
                1.4f,
                500L
        );

        assertTrue(state.performBlockedRoadAction(requestedStart, 1_500L).isTargetSkipped());
        NavState skippedState = buildState(context, state, requestedStart, 1_500L);
        assertEquals(context.getString(R.string.notification_off_route_title), skippedState.routeStatus.guidance.nextLine);
        assertNull(skippedState.routeStatus.compassState.routeStartApproachProjection);

        var rejoined = location(0.0, 0.001, 4_000L);
        state.evaluateLocation(rejoined, 1.4f, 3f, 90.0, 4_000L, 0);
        NavState joinedState = buildState(context, state, rejoined, 4_000L);
        assertTrue(joinedState.routeStatus.guidance.nextLine.contains(context.getString(R.string.direction_turn_left)));
    }

    @Test
    public void brouterRouteStartApproachClearsWhenUserJoinsLaterRouteSegment() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = new NavigationRequest(
                TREKKING_PROFILE,
                DESTINATION,
                new LatLon(0.0, 0.0025),
                Collections.emptyList()
        );
        NavigationLocation requestedStart = location(0.0, 0.0, 1_000L);

        state.applyRouteResult(
                context,
                snapshot(request, new LatLon(0.0, 0.0)),
                routeWithLaterJoinSegment(),
                requestedStart,
                1.4f,
                500L
        );

        NavigationLocation laterRoutePoint = location(0.0, 0.0016, 2_000L);
        NavigationRouteEvaluation reachedEvaluation = state.evaluateLocation(
                laterRoutePoint,
                1.4f,
                3f,
                90.0,
                2_000L,
                0L
        );
        NavState reachedState = buildState(context, state, laterRoutePoint, 2_000L);

        assertFalse(reachedEvaluation.shouldRecalculateRoute());
        assertTrue(reachedEvaluation.isStableOnRouteSample());
        assertFalse(reachedState.routeStatus.guidance.nextLine.contains(context.getString(R.string.direction_beeline)));
        assertNotNull(reachedState.routeStatus.compassState);
        assertNull(reachedState.routeStatus.compassState.routeStartApproachProjection);
    }

    @Test
    public void routeStartApproachBearingUsesBeelineTargetUntilUserReachesRoute() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = new NavigationRequest(
                TREKKING_PROFILE,
                DESTINATION,
                new LatLon(0.001, 0.001),
                Collections.emptyList()
        );
        NavigationLocation requestedStart = location(0.0, 0.0, 1_000L);

        state.applyRouteResult(
                context,
                snapshot(request, new LatLon(0.0, 0.0)),
                routeStartingEastThenHeadingNorth(),
                requestedStart,
                0f,
                true,
                500L,
                requestedStart.getElapsedRealtimeOrTimeMs()
        );

        assertEquals(0.0, state.currentSegmentBearingDegrees(requestedStart), 1.0);
        assertEquals(90.0, state.currentRouteBearingDegrees(requestedStart), 1.0);

        NavigationLocation routeStart = location(0.0, 0.001, 2_000L);
        state.evaluateLocation(
                routeStart,
                0f,
                true,
                3f,
                null,
                2_000L,
                0L
        );

        assertEquals(0.0, state.currentRouteBearingDegrees(routeStart), 1.0);
    }

    @Test
    public void brouterRouteStartApproachDoesNotRefreshWithoutConfirmedMovementAwayFromTarget() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = new NavigationRequest(
                TREKKING_PROFILE,
                DESTINATION,
                new LatLon(0.0, 0.003),
                Collections.emptyList()
        );
        NavigationLocation requestedStart = location(0.0, 0.0, 1_000L);

        state.applyRouteResult(
                context,
                snapshot(request, new LatLon(0.0, 0.0)),
                routeStartingAwayFromRequestedStart(),
                requestedStart,
                1.4f,
                500L
        );

        NavigationLocation settledFix = location(0.0003, 0.0, 2_000L);
        NavigationRouteEvaluation evaluation = state.evaluateLocation(
                settledFix,
                1.4f,
                5f,
                90.0,
                2_000L,
                0L
        );

        assertFalse(evaluation.shouldRecalculateRoute());
        assertFalse(evaluation.shouldSpeculativelyRecalculateRoute());
        assertEquals(NavigationRouteRecalculationReason.BEELINE_RECOVERY, evaluation.recalculationReason);
    }

    @Test
    public void routeStartApproachUsesCurrentAccuracyWhenItOverlapsStreetThreshold() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = new NavigationRequest(
                TREKKING_PROFILE,
                DESTINATION,
                new LatLon(0.0, 0.003),
                Collections.emptyList()
        );
        NavigationLocation requestedStart = location(0.0, 0.0, 1_000L);

        state.applyRouteResult(
                context,
                snapshot(request, new LatLon(0.0, 0.0)),
                routeStartingAwayFromRequestedStart(),
                requestedStart,
                1.4f,
                500L
        );
        state.evaluateLocation(requestedStart, 1.4f, 3f, 90.0, 1_000L, 0L);

        NavigationLocation overlappingFix = location(0.00027, 0.001, 2_000L, 40f);
        NavigationRouteEvaluation evaluation = state.evaluateLocation(
                overlappingFix,
                1.4f,
                true,
                40f,
                90.0,
                2_000L,
                0L
        );
        NavState display = buildState(context, state, overlappingFix, 2_000L);

        assertFalse(evaluation.shouldRecalculateRoute());
        assertTrue(evaluation.isStableOnRouteSample());
        assertFalse(display.routeStatus.guidance.nextLine.contains(
                context.getString(R.string.direction_beeline)
        ));

        NavigationRouteEvaluation stationaryFollowUp = state.evaluateLocation(
                location(0.00027, 0.001, 12_000L, 3f),
                0f,
                true,
                3f,
                90.0,
                12_000L,
                0L
        );
        NavigationRouteEvaluation laterStationaryFollowUp = state.evaluateLocation(
                location(0.00027, 0.001, 20_000L, 3f),
                0f,
                true,
                3f,
                90.0,
                20_000L,
                0L
        );

        assertFalse(stationaryFollowUp.shouldRecalculateRoute());
        assertFalse(stationaryFollowUp.shouldSpeculativelyRecalculateRoute());
        assertFalse(laterStationaryFollowUp.shouldRecalculateRoute());
        assertFalse(laterStationaryFollowUp.shouldSpeculativelyRecalculateRoute());
    }

    @Test
    public void roundTripRouteStartApproachIgnoresClosedLoopFinalSegment() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = new NavigationRequest(
                NavigationRoutingMode.ROUND_TRIP,
                TREKKING_PROFILE,
                null,
                null,
                null,
                Collections.emptyList(),
                15_000
        );
        NavigationLocation requestedStart = location(0.0, 0.0, 1_000L);

        state.applyRouteResult(
                context,
                snapshot(request, new LatLon(0.0, 0.0)),
                roundTripRouteStartingAwayAndEndingAtRequestedStart(),
                requestedStart,
                1.4f,
                500L
        );
        NavigationRouteEvaluation approachEvaluation = state.evaluateLocation(
                requestedStart,
                1.4f,
                3f,
                90.0,
                1_000L,
                0L
        );
        NavState approachState = buildState(context, state, requestedStart, 1_000L);

        assertFalse(approachEvaluation.shouldRecalculateRoute());
        assertFalse(approachEvaluation.isStableOnRouteSample());
        assertTrue(approachEvaluation.turnEvents.isEmpty());
        assertTrue(approachState.routeStatus.guidance.nextLine.contains(context.getString(R.string.direction_beeline)));
        assertNotNull(approachState.routeStatus.compassState);
        assertNotNull(approachState.routeStatus.compassState.routeStartApproachProjection);
    }

    @Test
    public void roundTripRouteStartApproachDoesNotRefreshFromSettledStartupFix() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = new NavigationRequest(
                NavigationRoutingMode.ROUND_TRIP,
                TREKKING_PROFILE,
                null,
                null,
                null,
                Collections.emptyList(),
                15_000
        );
        NavigationLocation requestedStart = location(0.0, 0.0, 1_000L);

        state.applyRouteResult(
                context,
                snapshot(request, new LatLon(0.0, 0.0)),
                roundTripRouteStartingAwayAndEndingAtRequestedStart(),
                requestedStart,
                1.4f,
                500L
        );
        NavigationRouteEvaluation evaluation = state.evaluateLocation(
                location(0.0003, 0.0, 2_000L),
                1.4f,
                5f,
                90.0,
                2_000L,
                0L
        );

        assertFalse(evaluation.shouldRecalculateRoute());
        assertTrue(evaluation.turnEvents.isEmpty());
    }

    @NonNull
    private static NavState buildState(
            @NonNull NavigationTextResources context,
            @NonNull NavigationSessionRouteState state,
            @NonNull NavigationLocation location,
            long nowMs
    ) {
        return state.buildState(
                context,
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

    @NonNull
    private static GeoJsonRoute routeStartingAwayFromRequestedStart() {
        return new GeoJsonRoute(
                Arrays.asList(
                        new LatLon(0.0, 0.001),
                        new LatLon(0.0, 0.002),
                        new LatLon(0.0, 0.003)
                ),
                Collections.singletonList(new VoiceHint(1, 2, 0, 0.0, 0)),
                120.0,
                222.0
        );
    }

    @NonNull
    private static GeoJsonRoute routeWithLaterJoinSegment() {
        return new GeoJsonRoute(
                Arrays.asList(
                        new LatLon(0.0, 0.0010),
                        new LatLon(0.0, 0.0013),
                        new LatLon(0.0, 0.0025)
                ),
                Collections.singletonList(new VoiceHint(1, 5, 0, 0.0, 0)),
                120.0,
                222.0
        );
    }

    @NonNull
    private static GeoJsonRoute routeStartingEastThenHeadingNorth() {
        return new GeoJsonRoute(
                Arrays.asList(
                        new LatLon(0.0, 0.001),
                        new LatLon(0.001, 0.001),
                        new LatLon(0.001, 0.002)
                ),
                Collections.singletonList(new VoiceHint(1, 2, 0, 0.0, 0)),
                120.0,
                268.0
        );
    }

    @NonNull
    private static GeoJsonRoute roundTripRouteStartingAwayAndEndingAtRequestedStart() {
        return new GeoJsonRoute(
                Arrays.asList(
                        new LatLon(0.0, 0.001),
                        new LatLon(0.001, 0.001),
                        new LatLon(0.0, 0.0)
                ),
                Collections.emptyList(),
                180.0,
                268.0
        );
    }

    @NonNull
    private static NavigationRouteRequestSnapshot snapshot(
            @NonNull NavigationRequest request,
            @NonNull LatLon start
    ) {
        return new NavigationRouteRequestSnapshot(
                1,
                1,
                request.routingMode,
                start,
                request.stops,
                request.destination,
                request.profile,
                request.customProfile,
                request.profileParameters,
                Collections.emptyList(),
                request.roundTripDistanceMeters,
                request.roundTripDirectionDegrees
        );
    }

    @NonNull
    private static NavigationLocation location(double lat, double lon, long timeMs) {
        return location(lat, lon, timeMs, 3f);
    }

    @NonNull
    private static NavigationLocation location(double lat, double lon, long timeMs, float accuracyMeters) {
        NavigationLocation location = new NavigationLocation("gps");
        location.setLatitude(lat);
        location.setLongitude(lon);
        location.setTime(timeMs);
        location.setAccuracy(accuracyMeters);
        return location;
    }
}
