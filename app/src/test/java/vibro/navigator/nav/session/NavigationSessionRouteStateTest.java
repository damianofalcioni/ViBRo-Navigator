package vibro.navigator.nav.session;


import vibro.navigator.nav.routing.NavigationRouteRequestSnapshot;
import vibro.navigator.nav.guidance.NavigationTurnEvent;
import vibro.navigator.nav.guidance.RouteDeviationPolicy;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.model.NavState;
import vibro.navigator.nav.model.NavigationRoutingMode;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import vibro.navigator.nav.location.NavigationLocation;

import androidx.annotation.NonNull;

import vibro.navigator.R;
import vibro.navigator.brouter.BRouterRouteException;
import vibro.navigator.brouter.NogoPoint;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.compass.CompassRouteGeometry;
import vibro.navigator.nav.format.NavigationTextResources;
import vibro.navigator.nav.format.TestNavigationTextResources;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.VoiceHint;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class NavigationSessionRouteStateTest extends NavigationSessionRouteStateTestSupport {
    @Test
    public void evaluateLocation_waitsForAccurateStartupFixBeforeFirstRoute() {
        NavigationSessionRouteState state = new NavigationSessionRouteState();

        NavigationRouteEvaluation evaluation = state.evaluateLocation(
                location(0.0, 0.0, 1_000L, 30f),
                0f,
                30f,
                null,
                1_000L,
                0L
        );

        assertFalse(evaluation.shouldRecalculateRoute());
        assertFalse(evaluation.isStableOnRouteSample());
        assertEquals(1_000L, evaluation.getSuggestedUpdateIntervalMs());
        assertTrue(evaluation.turnEvents.isEmpty());
    }

    @Test
    public void evaluateLocation_requestsFirstRouteWithAccurateStartupFix() {
        NavigationSessionRouteState state = new NavigationSessionRouteState();

        NavigationRouteEvaluation evaluation = state.evaluateLocation(
                location(0.0, 0.0, 1_000L, 25f),
                0f,
                25f,
                null,
                1_000L,
                0L
        );

        assertTrue(evaluation.shouldRecalculateRoute());
    }

    @Test
    public void applyRouteResult_buildsInitialTurnEventAndRenderableState() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = new NavigationRequest(
                "trekking",
                "Destination",
                new LatLon(0.0, 0.001),
                Collections.emptyList()
        );

        List<NavigationTurnEvent> turnEvents = state.applyRouteResult(
                context,
                snapshot(request),
                routeWithHint(),
                location(0.0, 0.0, 1_000L),
                5f,
                500L
        );
        NavState navState = state.buildState(
                context,
                location(0.0, 0.0, 1_000L),
                5f,
                false,
                5f,
                null,
                null,
                null,
                NavState.NO_DEADLINE,
                1_000L,
                false,
                null,
                null
        );

        assertEquals(1, turnEvents.size());
        assertEquals(NavigationTurnEvent.Type.INITIAL, turnEvents.get(0).type);
        assertFalse(navState.routeStatus.guidance.nextLine.isEmpty());
        assertTrue(navState.routeStatus.progress.destinationLine.contains(context.getString(R.string.nav_destination_label)));
        assertTrue(navState.routeStatus.progress.stopProgressBlock.isEmpty());
    }

    @Test
    public void applyRouteResult_keepsPassedCompassSegmentsAcrossSubsequentRecalculations() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();

        state.applyRouteResult(
                context,
                snapshotForRoute(new LatLon(0.0, 0.0), new LatLon(0.0, 0.004)),
                routeFrom(
                        new LatLon(0.0, 0.0),
                        new LatLon(0.0, 0.001),
                        new LatLon(0.0, 0.002)
                ),
                location(0.0, 0.0, 1_000L),
                5f,
                500L
        );
        state.applyRouteResult(
                context,
                snapshotForRoute(new LatLon(0.0, 0.0015), new LatLon(0.0, 0.004)),
                routeFrom(
                        new LatLon(0.0, 0.0015),
                        new LatLon(0.0, 0.0025),
                        new LatLon(0.0, 0.004)
                ),
                location(0.0, 0.0015, 2_000L),
                5f,
                1_500L
        );
        state.applyRouteResult(
                context,
                snapshotForRoute(new LatLon(0.0, 0.0025), new LatLon(0.0, 0.004)),
                routeFrom(
                        new LatLon(0.0, 0.0025),
                        new LatLon(0.0, 0.003),
                        new LatLon(0.0, 0.004)
                ),
                location(0.0, 0.0025, 3_000L),
                5f,
                2_500L
        );

        NavState navState = state.buildState(
                context,
                location(0.0, 0.0025, 3_000L),
                0f,
                true,
                5f,
                null,
                0.0,
                null,
                NavState.NO_DEADLINE,
                3_000L,
                false,
                null,
                null
        );

        assertNotNull(navState.routeStatus.compassState);
        CompassRouteGeometry geometry = navState.routeStatus.compassState.routeGeometry();
        assertNotNull(geometry);
        assertEquals(2, geometry.archivedPassedRouteSegments().segmentCount());
        assertTrue(geometry.archivedPassedRouteSegments().samplePointCount(0) >= 2);
        assertTrue(geometry.archivedPassedRouteSegments().samplePointCount(1) >= 2);
        // Contiguous route replacements do not introduce an artificial backward connector.
        assertEquals(0, geometry.recalculationBridgeSegments().segmentCount());
        assertTrue(navState.routeStatus.compassState.passedRoutePoints.size()
                > navState.routeStatus.compassState.passedRouteSamplePointCount());
    }

    @Test
    public void offTrackRecalculation_usesAcceptedFixPathInCompassAndExport() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        state.applyRouteResult(
                context,
                snapshotForRoute(new LatLon(0.0, 0.0), new LatLon(0.001, 0.004)),
                routeFrom(
                        new LatLon(0.0, 0.0),
                        new LatLon(0.0, 0.001),
                        new LatLon(0.0, 0.002)
                ),
                location(0.0, 0.0, 1_000L),
                5f,
                500L
        );
        NavigationLocation lastOnRoute = location(0.0, 0.001, 2_000L);
        NavigationLocation offRoute = location(0.001, 0.0015, 3_000L);
        state.evaluateLocation(lastOnRoute, 5f, 5f, 90.0, 2_000L, 0L);
        state.recordRecalculationFixPath(
                lastOnRoute,
                NavigationRouteEvaluation.keepRoute(Collections.emptyList(), 3_000L, true),
                false
        );
        state.recordRecalculationFixPath(
                offRoute,
                NavigationRouteEvaluation.requestRecalculation(
                        null,
                        vibro.navigator.nav.routing.NavigationRouteRecalculationReason.ROUTE_DEVIATION
                ),
                true
        );
        state.applyRouteResult(
                context,
                snapshotForRoute(new LatLon(0.001, 0.0015), new LatLon(0.001, 0.004)),
                routeFrom(
                        new LatLon(0.001, 0.0015),
                        new LatLon(0.001, 0.0025),
                        new LatLon(0.001, 0.004)
                ),
                offRoute,
                5f,
                2_500L
        );
        NavigationLocation firstOnNewRoute = location(0.001, 0.0025, 4_000L);
        state.evaluateLocation(firstOnNewRoute, 5f, 5f, 90.0, 4_000L, 0L);
        state.recordRecalculationFixPath(
                firstOnNewRoute,
                NavigationRouteEvaluation.keepRoute(Collections.emptyList(), 3_000L, true),
                false
        );

        NavState navState = state.buildState(
                context,
                firstOnNewRoute,
                5f,
                false,
                5f,
                null,
                null,
                null,
                NavState.NO_DEADLINE,
                4_000L,
                false,
                null,
                null
        );

        assertNotNull(navState.routeStatus.compassState);
        CompassRouteGeometry geometry = navState.routeStatus.compassState.routeGeometry();
        assertNotNull(geometry);
        assertEquals(1, geometry.recalculationBridgeSegments().segmentCount());
        assertEquals(3, geometry.recalculationBridgeSegments().samplePointCount(0));
        assertEquals(0.0, geometry.recalculationBridgeSegments().samplePointAt(0, 0).lat, 0.0);
        assertEquals(0.001, geometry.recalculationBridgeSegments().samplePointAt(0, 0).lon, 0.0);
        assertEquals(0.001, geometry.recalculationBridgeSegments().samplePointAt(0, 1).lat, 0.0);
        assertEquals(0.0015, geometry.recalculationBridgeSegments().samplePointAt(0, 1).lon, 0.0);
        assertEquals(1, state.historyForExport().recalculationBridgeSegmentsSnapshot().size());
        assertEquals(3, state.historyForExport().recalculationBridgeSegmentsSnapshot().get(0).size());
    }

    @Test
    public void buildState_keepsOrangeTurnVisibleAndAlertsWhenMatchedProgressIsStable() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = new NavigationRequest(
                TREKKING_PROFILE,
                DESTINATION,
                new LatLon(0.0, 0.002),
                Collections.emptyList()
        );
        GeoJsonRoute route = new GeoJsonRoute(
                Arrays.asList(
                        new LatLon(0.0, 0.0),
                        new LatLon(0.0, 0.001),
                        new LatLon(0.0, 0.002)
                ),
                Collections.singletonList(new VoiceHint(1, 2, 0, 0.0, -75)),
                30.0,
                222.0
        );
        state.applyRouteResult(
                context,
                snapshot(request),
                route,
                location(0.0, 0.0, 1_000L),
                5f,
                500L
        );

        NavigationLocation approachingTurn = location(0.0, 0.00082, 2_000L);
        NavigationRouteEvaluation coarseEvaluation = state.evaluateLocation(
                approachingTurn,
                5f,
                25f,
                90.0,
                2_000L,
                0L
        );
        NavState coarseState = state.buildState(
                context,
                approachingTurn,
                5f,
                false,
                25f,
                null,
                120.0,
                null,
                NavState.NO_DEADLINE,
                2_000L,
                false,
                null,
                null
        );

        assertEquals(1, coarseEvaluation.turnEvents.size());
        assertEquals(NavigationTurnEvent.Type.IMMINENT, coarseEvaluation.turnEvents.get(0).type);
        assertTrue(coarseState.routeStatus.guidance.nextUncertain);
        assertNotNull(coarseState.routeStatus.compassState);
        assertNotNull(coarseState.routeStatus.compassState.orientationCue);

        NavigationRouteEvaluation approachingEvaluation = state.evaluateLocation(
                approachingTurn, 5f, 5f, 90.0, 2_050L, 0L);
        NavState approachingState = state.buildState(
                context, approachingTurn, 5f, false, 5f, null, 120.0, null,
                NavState.NO_DEADLINE, 2_050L, false, null, null);

        assertTrue(approachingEvaluation.turnEvents.isEmpty());
        assertFalse(approachingState.routeStatus.guidance.nextUncertain);
        assertTrue(approachingState.routeStatus.guidance.nextLine.contains("Turn left"));
        assertNotNull(approachingState.routeStatus.compassState);
        assertNotNull(approachingState.routeStatus.compassState.orientationCue);
        assertEquals(
                15.0f,
                approachingState.routeStatus.compassState.orientationCue.targetHeadingDegrees,
                0.01f
        );
        NavState rotatedHeadingState = state.buildState(
                context,
                approachingTurn,
                5f,
                false,
                25f,
                null,
                45.0,
                null,
                NavState.NO_DEADLINE,
                2_100L,
                false,
                null,
                null
        );

        assertNotNull(rotatedHeadingState.routeStatus.compassState);
        assertNotNull(rotatedHeadingState.routeStatus.compassState.orientationCue);
        assertEquals(
                15.0f,
                rotatedHeadingState.routeStatus.compassState.orientationCue.targetHeadingDegrees,
                0.01f
        );
        NavigationLocation justAfterTurn = location(0.0, 0.00101, 2_500L);
        state.evaluateLocation(
                justAfterTurn,
                5f,
                5f,
                90.0,
                2_500L,
                0L
        );
        NavState justAfterTurnState = state.buildState(
                context,
                justAfterTurn,
                5f,
                false,
                5f,
                null,
                90.0,
                null,
                NavState.NO_DEADLINE,
                2_500L,
                false,
                null,
                null
        );

        assertNotNull(justAfterTurnState.routeStatus.compassState);
        assertNull(justAfterTurnState.routeStatus.compassState.orientationCue);

        NavigationLocation passedTurn = location(0.0, 0.0011, 3_000L);
        state.evaluateLocation(
                passedTurn,
                5f,
                5f,
                90.0,
                3_000L,
                0L
        );
        NavState passedState = state.buildState(
                context,
                passedTurn,
                5f,
                false,
                5f,
                null,
                90.0,
                null,
                NavState.NO_DEADLINE,
                3_000L,
                false,
                null,
                null
        );

        assertNotNull(passedState.routeStatus.compassState);
        assertNull(passedState.routeStatus.compassState.orientationCue);
    }

    @Test
    public void evaluateLocation_emitsArrivalEventAndReachedStateInsideDestinationRadius() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = new NavigationRequest(
                TREKKING_PROFILE,
                DESTINATION,
                new LatLon(0.0, 0.001),
                Collections.emptyList()
        );
        state.applyRouteResult(
                context,
                snapshot(request),
                routeWithHint(),
                location(0.0, 0.0, 1_000L),
                5f,
                500L
        );

        state.evaluateLocation(
                location(0.0, 0.001, 2_000L),
                0f,
                5f,
                90.0,
                2_000L,
                0L
        );
        NavigationRouteEvaluation arrivalEvaluation = state.evaluateLocation(
                location(0.0, 0.001, 5_000L),
                0f,
                5f,
                90.0,
                5_000L,
                0L
        );
        NavigationRouteEvaluation repeatedEvaluation = state.evaluateLocation(
                location(0.0, 0.001, 6_000L),
                0f,
                5f,
                90.0,
                6_000L,
                0L
        );
        NavState navState = state.buildState(
                context,
                location(0.0, 0.001, 6_000L),
                0f,
                true,
                5f,
                null,
                null,
                null,
                NavState.NO_DEADLINE,
                6_000L,
                false,
                null,
                null
        );

        assertFalse(arrivalEvaluation.shouldRecalculateRoute());
        assertEquals(1, arrivalEvaluation.turnEvents.size());
        assertEquals(NavigationTurnEvent.Type.IMMINENT, arrivalEvaluation.turnEvents.get(0).type);
        assertEquals(100, arrivalEvaluation.turnEvents.get(0).hint.command);
        assertTrue(repeatedEvaluation.turnEvents.isEmpty());
        assertEquals("■ Destination reached", navState.routeStatus.guidance.nextLine);
        assertEquals(context.getString(R.string.nav_destination_reached), navState.routeStatus.progress.destinationLine);
        assertTrue(navState.routeStatus.progress.stopProgressBlock.isEmpty());
    }

    @Test
    public void roundTripRouteDoesNotEmitArrivalAtRouteStart() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = roundTripRequest();
        GeoJsonRoute loopRoute = roundTripLoopRoute(Collections.<VoiceHint>emptyList(), 380.0);

        List<NavigationTurnEvent> initialEvents = state.applyRouteResult(
                context,
                snapshot(request),
                loopRoute,
                location(0.0, 0.0, 1_000L),
                0f,
                500L
        );
        NavigationRouteEvaluation evaluation = state.evaluateLocation(
                location(0.0, 0.0, 2_000L),
                0f,
                5f,
                90.0,
                2_000L,
                0L
        );
        NavState navState = state.buildState(
                context,
                location(0.0, 0.0, 2_000L),
                0f,
                true,
                5f,
                null,
                null,
                null,
                NavState.NO_DEADLINE,
                2_000L,
                false,
                null,
                null
        );

        assertTrue(initialEvents.isEmpty());
        assertTrue(evaluation.turnEvents.isEmpty());
        assertFalse(navState.routeStatus.progress.destinationLine.equals(
                context.getString(R.string.nav_destination_reached)
        ));
    }

    @Test
    public void roundTripRouteDoesNotEmitArrivalWhenStartMatchesFinalSegment() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        GeoJsonRoute loopRoute = roundTripLoopRoute(
                Collections.singletonList(new VoiceHint(3, 100, 0, 0.0, 0)),
                380.0
        );
        NavigationLocation ambiguousStart = location(0.000005, 0.000005, 1_000L);

        state.applyRouteResult(
                context,
                snapshot(roundTripRequest()),
                loopRoute,
                ambiguousStart,
                0f,
                500L
        );
        NavigationRouteEvaluation evaluation = state.evaluateLocation(
                ambiguousStart,
                0f,
                5f,
                90.0,
                2_000L,
                0L
        );
        NavState navState = state.buildState(
                context,
                ambiguousStart,
                0f,
                true,
                5f,
                null,
                null,
                null,
                NavState.NO_DEADLINE,
                2_000L,
                false,
                null,
                null
        );

        assertTrue(evaluation.turnEvents.isEmpty());
        assertFalse(navState.routeStatus.guidance.nextLine.equals("■ Destination reached"));
        assertFalse(navState.routeStatus.progress.destinationLine.equals(
                context.getString(R.string.nav_destination_reached)
        ));
    }

    @Test
    public void roundTripRouteDoesNotEmitArrivalAtRouteStartWhenTrackLengthMetadataIsMissing() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();

        state.applyRouteResult(
                context,
                snapshot(roundTripRequest()),
                roundTripLoopRoute(Collections.<VoiceHint>emptyList(), 0.0),
                location(0.0, 0.0, 1_000L),
                0f,
                500L
        );
        NavigationRouteEvaluation evaluation = state.evaluateLocation(
                location(0.0, 0.0, 2_000L),
                0f,
                5f,
                90.0,
                2_000L,
                0L
        );

        assertTrue(evaluation.turnEvents.isEmpty());
    }

    @Test
    public void roundTripRouteDoesNotTreatStartupGpsJitterAsDepartureAndArrival() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();

        state.applyRouteResult(
                context,
                snapshot(roundTripRequest()),
                roundTripLoopRoute(Collections.<VoiceHint>emptyList(), 380.0),
                location(0.0, 0.0, 1_000L),
                0f,
                500L
        );
        state.evaluateLocation(
                location(0.00014, 0.0, 2_000L),
                0f,
                5f,
                90.0,
                2_000L,
                0L
        );
        NavigationRouteEvaluation evaluation = state.evaluateLocation(
                location(0.0, 0.0, 3_000L),
                0f,
                5f,
                90.0,
                3_000L,
                0L
        );

        assertTrue(evaluation.turnEvents.isEmpty());
    }

    @Test
    public void roundTripRouteEmitsArrivalAfterLeavingAndReturningToRouteEnd() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        GeoJsonRoute loopRoute = roundTripLoopRoute(Collections.<VoiceHint>emptyList(), 380.0);

        state.applyRouteResult(
                context,
                snapshot(roundTripRequest()),
                loopRoute,
                location(0.0, 0.0, 1_000L),
                0f,
                500L
        );
        // Ride the loop rather than teleporting from the outbound road to the finish.
        var track = new PolylineIndex(loopRoute.track);
        double end = track.totalLengthMeters();
        long time = 2_000L;
        for (double along = 12; along < end - 14; along += 12, time += 3_000L) {
            var p = track.pointAtDistance(along);
            state.evaluateLocation(location(p.lat, p.lon, time), 4f, 5f, null, time, 0L);
        }
        state.evaluateLocation(location(0.000005, 0.000005, time), 0f, 5f, null, time, 0L);
        time += 3_000L;
        NavigationRouteEvaluation arrivalEvaluation = state.evaluateLocation(
                location(0.000005, 0.000005, time), 0f, 5f, null, time, 0L);

        assertEquals(1, arrivalEvaluation.turnEvents.size());
        assertEquals(100, arrivalEvaluation.turnEvents.get(0).hint.command);
    }

    @Test
    public void evaluateLocation_usesRouteThresholdForDestinationArrivalRadius() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = new NavigationRequest(
                TREKKING_PROFILE,
                DESTINATION,
                new LatLon(0.0, 0.001),
                Collections.emptyList()
        );
        state.applyRouteResult(
                context,
                snapshot(request),
                routeWithHint(),
                location(0.0, 0.0, 1_000L),
                5f,
                500L
        );

        state.evaluateLocation(
                location(0.0, 0.0009, 2_000L),
                0f,
                5f,
                90.0,
                2_000L,
                0L
        );
        NavigationRouteEvaluation arrivalEvaluation = state.evaluateLocation(
                location(0.0, 0.0009, 5_000L),
                0f,
                5f,
                90.0,
                5_000L,
                0L
        );

        assertFalse(arrivalEvaluation.shouldRecalculateRoute());
        assertEquals(1, arrivalEvaluation.turnEvents.size());
        assertEquals(100, arrivalEvaluation.turnEvents.get(0).hint.command);
    }

    @Test
    public void evaluateLocation_emitsIntermediateArrivalEventOnceAndKeepsDestinationActive() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = new NavigationRequest(
                TREKKING_PROFILE,
                DESTINATION,
                new LatLon(0.0, 0.003),
                Collections.singletonList(new LatLon(0.0, 0.001))
        );
        state.applyRouteResult(
                context,
                snapshot(request),
                routeWithoutHints(),
                location(0.0, 0.0, 1_000L),
                5f,
                500L
        );

        state.evaluateLocation(
                location(0.0, 0.001, 2_000L),
                0f,
                5f,
                90.0,
                2_000L,
                0L
        );
        NavigationRouteEvaluation stopEvaluation = state.evaluateLocation(
                location(0.0, 0.001, 5_000L),
                0f,
                5f,
                90.0,
                5_000L,
                0L
        );
        NavigationRouteEvaluation repeatedEvaluation = state.evaluateLocation(
                location(0.0, 0.001, 6_000L),
                0f,
                5f,
                90.0,
                6_000L,
                0L
        );
        NavState navState = state.buildState(
                context,
                location(0.0, 0.001, 6_000L),
                0f,
                true,
                5f,
                null,
                null,
                null,
                NavState.NO_DEADLINE,
                6_000L,
                false,
                null,
                null
        );

        assertFalse(stopEvaluation.shouldRecalculateRoute());
        assertEquals(1, stopEvaluation.turnEvents.size());
        assertEquals(NavigationTurnEvent.Type.IMMINENT, stopEvaluation.turnEvents.get(0).type);
        assertEquals(101, stopEvaluation.turnEvents.get(0).hint.command);
        assertTrue(repeatedEvaluation.turnEvents.isEmpty());
        assertTrue(navState.routeStatus.guidance.nextLine.contains(context.getString(R.string.direction_arrive)));
        assertEquals("", navState.routeStatus.guidance.afterNextLine);
        assertTrue(navState.routeStatus.progress.destinationLine.contains(context.getString(R.string.nav_destination_label)));
        assertFalse(navState.routeStatus.progress.destinationLine.equals(context.getString(R.string.nav_destination_reached)));
        assertTrue(navState.routeStatus.progress.stopProgressBlock.isEmpty());
    }

    @Test
    public void evaluateLocation_usesRouteThresholdForIntermediateArrivalRadius() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = new NavigationRequest(
                TREKKING_PROFILE,
                DESTINATION,
                new LatLon(0.0, 0.003),
                Collections.singletonList(new LatLon(0.0, 0.001))
        );
        state.applyRouteResult(
                context,
                snapshot(request),
                routeWithoutHints(),
                location(0.0, 0.0, 1_000L),
                5f,
                500L
        );

        state.evaluateLocation(
                location(0.0, 0.0009, 2_000L),
                0f,
                5f,
                90.0,
                2_000L,
                0L
        );
        NavigationRouteEvaluation stopEvaluation = state.evaluateLocation(
                location(0.0, 0.0009, 5_000L),
                0f,
                5f,
                90.0,
                5_000L,
                0L
        );

        assertFalse(stopEvaluation.shouldRecalculateRoute());
        assertEquals(1, stopEvaluation.turnEvents.size());
        assertEquals(101, stopEvaluation.turnEvents.get(0).hint.command);
    }

    @Test
    public void applyRouteResultRequiresIndependentFixBeforeIntermediateArrival() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = new NavigationRequest(
                TREKKING_PROFILE,
                DESTINATION,
                new LatLon(0.0, 0.003),
                Collections.singletonList(new LatLon(0.0, 0.001))
        );

        List<NavigationTurnEvent> turnEvents = state.applyRouteResult(
                context,
                snapshot(request),
                routeWithoutHints(),
                location(0.0, 0.001, 1_000L),
                5f,
                500L
        );

        assertTrue(turnEvents.isEmpty());
        turnEvents = state.evaluateLocation(location(0.0, 0.001, 4_000L),
                0f, 5f, 90.0, 4_000L, 0L).turnEvents;
        assertEquals(1, turnEvents.size());
        assertEquals(NavigationTurnEvent.Type.IMMINENT, turnEvents.get(0).type);
        assertEquals(101, turnEvents.get(0).hint.command);
    }

    @Test
    public void remainingIntermediateStops_excludesReachedStopsAfterArrival() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        List<LatLon> stops = Arrays.asList(new LatLon(0.0, 0.001), new LatLon(0.0, 0.002));
        NavigationRequest request = new NavigationRequest(
                TREKKING_PROFILE,
                DESTINATION,
                new LatLon(0.0, 0.003),
                stops
        );
        state.applyRouteResult(
                context,
                snapshot(request),
                routeWithoutHints(),
                location(0.0, 0.0, 1_000L),
                5f,
                500L
        );

        state.evaluateLocation(
                location(0.0, 0.001, 2_000L),
                0f,
                5f,
                90.0,
                2_000L,
                0L
        );
        state.evaluateLocation(
                location(0.0, 0.001, 5_000L),
                0f,
                5f,
                90.0,
                5_000L,
                0L
        );

        List<LatLon> remainingStops = state.remainingIntermediateStops(stops);

        assertEquals(1, remainingStops.size());
        assertEquals(0.002, remainingStops.get(0).lon, 0.0);
    }

    @Test
    public void coarseObservationNearDestinationDoesNotDeclareArrival() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = new NavigationRequest(
                TREKKING_PROFILE,
                DESTINATION,
                new LatLon(0.0, 0.001),
                Collections.emptyList()
        );
        state.applyRouteResult(
                context,
                snapshot(request),
                routeWithHint(),
                location(0.0, 0.0, 1_000L),
                5f,
                500L
        );

        NavigationRouteEvaluation evaluation = state.evaluateLocation(
                location(0.00018, 0.001, 2_000L, 30f),
                1f,
                30f,
                90.0,
                2_000L,
                0L
        );

        assertFalse(evaluation.shouldRecalculateRoute());
        assertTrue(evaluation.turnEvents.stream().noneMatch(event -> event.hint.command == 100));
    }

    @Test
    public void buildState_usesSmoothedSlowProgressForEtaOnCurrentSegment() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = new NavigationRequest(
                TREKKING_PROFILE,
                DESTINATION,
                new LatLon(0.0, 0.001),
                Collections.emptyList()
        );
        NavigationLocation startLocation = locationWithSpeed(0.0, 0.0, 1_000L, 0.4f);
        state.applyRouteResult(
                context,
                snapshot(request),
                new GeoJsonRoute(
                        Arrays.asList(new LatLon(0.0, 0.0), new LatLon(0.0, 0.001)),
                        Collections.singletonList(new VoiceHint(1, 2, 0, 0.0, 0)),
                        10.0,
                        111.0
                ),
                startLocation,
                0.4f,
                false,
                500L,
                1_000L
        );

        state.evaluateLocation(
                locationWithSpeed(0.0, 0.000003, 1_500L, 0.4f),
                0.4f,
                false,
                5f,
                90.0,
                1_500L,
                0L
        );
        NavigationLocation progressedLocation = locationWithSpeed(0.0, 0.000015, 4_000L, 0.4f);
        state.evaluateLocation(
                progressedLocation,
                0.4f,
                false,
                5f,
                90.0,
                4_000L,
                0L
        );
        NavState navState = state.buildState(
                context,
                progressedLocation,
                0.4f,
                false,
                5f,
                null,
                null,
                null,
                NavState.NO_DEADLINE,
                4_000L,
                false,
                null,
                null
        );

        assertTrue(navState.routeStatus.guidance.nextLine.contains("min"));
        assertFalse(navState.routeStatus.guidance.nextLine.contains("10 s"));
    }

    @Test
    public void applyRouteResult_initialTurnEventUsesRouteTimingWhenLiveEtaSpeedIsUnavailable() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = new NavigationRequest(
                TREKKING_PROFILE,
                DESTINATION,
                new LatLon(0.0, 0.001),
                Collections.emptyList()
        );

        List<NavigationTurnEvent> turnEvents = state.applyRouteResult(
                context,
                snapshot(request),
                new GeoJsonRoute(
                        Arrays.asList(new LatLon(0.0, 0.0), new LatLon(0.0, 0.001)),
                        Collections.singletonList(new VoiceHint(1, 2, 0, 0.0, 0)),
                        Arrays.asList(0.0, 42.0),
                        42.0,
                        111.0
                ),
                location(0.0, 0.0, 1_000L),
                0f,
                false,
                500L,
                1_000L
        );

        assertEquals(1, turnEvents.size());
        assertEquals(NavigationTurnEvent.Type.INITIAL, turnEvents.get(0).type);
        assertEquals(42.0, turnEvents.get(0).timeSeconds, 0.0);
    }

    @NonNull
    private static NavigationRequest roundTripRequest() {
        return new NavigationRequest(
                NavigationRoutingMode.ROUND_TRIP,
                TREKKING_PROFILE,
                null,
                null,
                null,
                Collections.emptyList(),
                15_000
        );
    }

    @NonNull
    private static NavigationRouteRequestSnapshot snapshotForRoute(
            @NonNull LatLon start,
            @NonNull LatLon destination
    ) {
        return new NavigationRouteRequestSnapshot(
                1,
                1,
                start,
                Collections.emptyList(),
                destination,
                TREKKING_PROFILE,
                null,
                Collections.emptyList()
        );
    }

    @NonNull
    private static GeoJsonRoute routeFrom(@NonNull LatLon... points) {
        return new GeoJsonRoute(
                Arrays.asList(points),
                Collections.emptyList(),
                180.0,
                333.0
        );
    }

    @NonNull
    private static GeoJsonRoute roundTripLoopRoute(
            @NonNull List<VoiceHint> voiceHints,
            double trackLengthMeters
    ) {
        return new GeoJsonRoute(
                Arrays.asList(
                        new LatLon(0.0, 0.0),
                        new LatLon(0.0, 0.001),
                        new LatLon(0.001, 0.001),
                        new LatLon(0.0, 0.0)
                ),
                voiceHints,
                300.0,
                trackLengthMeters
        );
    }
}
