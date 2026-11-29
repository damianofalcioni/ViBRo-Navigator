package vibro.navigator.nav.session;

import vibro.navigator.nav.routing.NavigationRouteRequestSnapshot;
import vibro.navigator.nav.guidance.NavigationTurnEvent;
import vibro.navigator.nav.guidance.RouteDeviationPolicy;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.model.NavState;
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
import vibro.navigator.nav.format.NavigationTextResources;
import vibro.navigator.nav.format.TestNavigationTextResources;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.VoiceHint;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class NavigationSessionRouteStateDeviationTest extends NavigationSessionRouteStateTestSupport {
    @Test
    public void evaluateLocation_surfacesOffTrackRerouteNotice() {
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

        NavigationRouteEvaluation firstEvaluation = state.evaluateLocation(
                location(0.0003, 0.0, 2_000L),
                5f,
                5f,
                90.0,
                2_000L,
                0L
        );
        NavigationRouteEvaluation evaluation = state.evaluateLocation(
                location(0.0003, 0.0, 8_000L),
                5f,
                5f,
                90.0,
                8_000L,
                0L
        );

        assertFalse(firstEvaluation.shouldRecalculateRoute());
        assertTrue(firstEvaluation.isRouteDeviationConfirmationPending());
        assertTrue(firstEvaluation.shouldSpeculativelyRecalculateRoute());
        assertEquals(1_000L, firstEvaluation.getSuggestedUpdateIntervalMs());
        assertTrue(evaluation.shouldRecalculateRoute());
        assertEquals(RouteDeviationPolicy.Reason.OFF_TRACK, evaluation.rerouteNotice.reason);
        assertEquals(13.0, evaluation.rerouteNotice.offTrackThresholdMeters, 0.0);
    }

    @Test
    public void evaluateLocation_suppressesImmediateDeviationDuringReacquisition() {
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

        NavigationRouteEvaluation reacquiringEvaluation = state.evaluateLocation(
                location(0.0003, 0.0, 20_000L),
                5f,
                false,
                true,
                5f,
                90.0,
                20_000L,
                80_000L,
                true
        );
        NavigationRouteEvaluation firstFollowUpEvaluation = state.evaluateLocation(
                location(0.0003, 0.0, 21_000L),
                5f,
                5f,
                90.0,
                21_000L,
                80_000L
        );
        NavigationRouteEvaluation confirmedFollowUpEvaluation = state.evaluateLocation(
                location(0.0003, 0.0, 27_000L),
                5f,
                5f,
                90.0,
                27_000L,
                80_000L
        );

        assertFalse(reacquiringEvaluation.shouldRecalculateRoute());
        assertFalse(reacquiringEvaluation.isStableOnRouteSample());
        assertEquals(3_000L, reacquiringEvaluation.getSuggestedUpdateIntervalMs());
        assertFalse(firstFollowUpEvaluation.shouldRecalculateRoute());
        assertEquals(1_000L, firstFollowUpEvaluation.getSuggestedUpdateIntervalMs());
        assertTrue(confirmedFollowUpEvaluation.shouldRecalculateRoute());
        assertEquals(RouteDeviationPolicy.Reason.OFF_TRACK, confirmedFollowUpEvaluation.rerouteNotice.reason);
    }

    @Test
    public void evaluateLocation_surfacesBearingMismatchRerouteNotice() {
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

        NavigationRouteEvaluation seedEvaluation = state.evaluateLocation(
                location(0.0, 0.00035, 2_000L),
                5f,
                5f,
                90.0,
                2_000L,
                0L
        );
        NavigationRouteEvaluation firstMismatchEvaluation = state.evaluateLocation(
                location(0.0, 0.00018, 5_500L),
                5f,
                5f,
                270.0,
                5_500L,
                0L
        );
        NavigationRouteEvaluation secondMismatchEvaluation = state.evaluateLocation(
                location(0.0, 0.00008, 6_500L),
                5f,
                5f,
                270.0,
                6_500L,
                0L
        );

        assertFalse(seedEvaluation.shouldRecalculateRoute());
        assertFalse(firstMismatchEvaluation.shouldRecalculateRoute());
        assertFalse(firstMismatchEvaluation.isStableOnRouteSample());
        assertFalse(firstMismatchEvaluation.shouldSpeculativelyRecalculateRoute());
        assertTrue(secondMismatchEvaluation.shouldRecalculateRoute());
        assertEquals(RouteDeviationPolicy.Reason.BEARING_MISMATCH, secondMismatchEvaluation.rerouteNotice.reason);
        assertEquals(180.0, secondMismatchEvaluation.rerouteNotice.bearingDiffDegrees, 0.0);
        assertEquals(90.0, secondMismatchEvaluation.rerouteNotice.expectedBearingDegrees, 0.0);
        assertEquals(270.0, secondMismatchEvaluation.rerouteNotice.actualBearingDegrees, 0.0);
    }

    @Test
    public void evaluateLocation_requiresConfirmationForNearThresholdOffTrackSamples() {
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

        NavigationRouteEvaluation firstEvaluation = state.evaluateLocation(
                location(0.00018, 0.0001, 2_000L),
                5f,
                5f,
                90.0,
                2_000L,
                0L
        );
        NavigationRouteEvaluation secondEvaluation = state.evaluateLocation(
                location(0.00018, 0.00015, 3_000L),
                5f,
                5f,
                90.0,
                3_000L,
                0L
        );

        assertFalse(firstEvaluation.shouldRecalculateRoute());
        assertFalse(firstEvaluation.isStableOnRouteSample());
        assertEquals(1_000L, firstEvaluation.getSuggestedUpdateIntervalMs());
        assertTrue(secondEvaluation.shouldRecalculateRoute());
        assertEquals(RouteDeviationPolicy.Reason.OFF_TRACK, secondEvaluation.rerouteNotice.reason);
    }

    @Test
    public void evaluateLocation_keepsMedianCorridorButWaitsForUncertainFixes() {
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
                1.0f,
                500L
        );

        state.evaluateLocation(location(0.0, 0.00005, 2_000L), 1.0f, 5f, 90.0, 2_000L, 0L);
        state.evaluateLocation(location(0.0, 0.00010, 3_000L), 1.0f, 5f, 90.0, 3_000L, 0L);
        state.evaluateLocation(location(0.0, 0.00015, 4_000L), 1.0f, 5f, 90.0, 4_000L, 0L);

        NavigationRouteEvaluation firstEvaluation = state.evaluateLocation(
                location(0.00018, 0.00012, 5_000L, 30f),
                1.0f,
                30f,
                90.0,
                5_000L,
                0L
        );
        NavigationRouteEvaluation secondEvaluation = state.evaluateLocation(
                location(0.00018, 0.00017, 6_000L, 30f),
                1.0f,
                30f,
                90.0,
                6_000L,
                0L
        );

        assertFalse(firstEvaluation.shouldRecalculateRoute());
        assertFalse(secondEvaluation.shouldRecalculateRoute());
        assertTrue(secondEvaluation.isRouteDeviationConfirmationPending());
        assertNull(secondEvaluation.rerouteNotice);
    }

    @Test
    public void evaluateLocation_requiresConfirmationAtHigherSpeed() {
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
                10f,
                500L
        );

        NavigationRouteEvaluation firstEvaluation = state.evaluateLocation(
                location(0.00018, 0.0, 2_000L),
                10f,
                5f,
                90.0,
                2_000L,
                0L
        );
        NavigationRouteEvaluation evaluation = state.evaluateLocation(
                location(0.00018, 0.00005, 3_000L),
                10f,
                5f,
                90.0,
                3_000L,
                0L
        );

        assertFalse(firstEvaluation.shouldRecalculateRoute());
        assertEquals(1_000L, firstEvaluation.getSuggestedUpdateIntervalMs());
        assertTrue(evaluation.shouldRecalculateRoute());
        assertEquals(RouteDeviationPolicy.Reason.OFF_TRACK, evaluation.rerouteNotice.reason);
        assertEquals(13.0, evaluation.rerouteNotice.offTrackThresholdMeters, 0.0);
    }

    @Test
    public void evaluateLocation_usesForwardLookaheadBearingNearTurns() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = new NavigationRequest(
                TREKKING_PROFILE,
                DESTINATION,
                new LatLon(0.00018, 0.00018),
                Collections.emptyList()
        );
        state.applyRouteResult(
                context,
                snapshot(request),
                routeWithSharpTurn(),
                location(0.0, 0.0, 1_000L),
                1.4f,
                500L
        );

        NavigationRouteEvaluation evaluation = state.evaluateLocation(
                location(0.0, 0.00016, 2_000L),
                1.4f,
                5f,
                0.0,
                2_000L,
                0L
        );
        Double routeBearingDegrees = state.currentSegmentBearingDegrees(location(0.0, 0.00016, 2_000L));

        assertFalse(evaluation.shouldRecalculateRoute());
        assertTrue(evaluation.isStableOnRouteSample());
        assertEquals(0.0, routeBearingDegrees, 20.0);
    }

    @Test
    public void evaluateLocation_doesNotRerouteOnBearingMismatchWhenAlongTrackProgressIsForward() {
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
                1.2f,
                500L
        );

        NavigationRouteEvaluation seedEvaluation = state.evaluateLocation(
                location(0.0, 0.00008, 2_000L),
                1.2f,
                5f,
                90.0,
                2_000L,
                0L
        );
        NavigationRouteEvaluation mismatchEvaluation = state.evaluateLocation(
                location(0.0, 0.00018, 5_500L),
                1.2f,
                5f,
                180.0,
                5_500L,
                0L
        );

        assertFalse(seedEvaluation.shouldRecalculateRoute());
        assertFalse(mismatchEvaluation.shouldRecalculateRoute());
        assertTrue(mismatchEvaluation.isStableOnRouteSample());
    }

    @Test
    public void evaluateLocation_keepsRouteWhileApproachingRoadWithStalledProgress() {
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = new NavigationRequest(TREKKING_PROFILE, DESTINATION,
                new LatLon(0.0, 0.001), Collections.emptyList());
        state.applyRouteResult(TestNavigationTextResources.metric(), snapshot(request), routeWithHint(),
                location(0.0, 0.0, 1_000L), 1.2f, 500L);
        state.evaluateLocation(location(0.0, 0.00035, 2_000L), 1.2f, 5f, 90.0, 2_000L, 0L);

        for (long now : new long[]{5_500L, 6_500L}) {
            NavigationRouteEvaluation approaching = state.evaluateLocation(
                    location(0.00005, 0.00036, now), 1.2f, 5f, 180.0, now, 0L);
            assertFalse(approaching.shouldRecalculateRoute());
            assertFalse(approaching.isRouteDeviationConfirmationPending());
            assertFalse(approaching.shouldSpeculativelyRecalculateRoute());
            assertFalse(approaching.isStableOnRouteSample());
        }
    }

    @Test
    public void evaluateLocation_reroutesOnBearingMismatchWhenAlongTrackProgressIsBackward() {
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
                1.2f,
                500L
        );

        NavigationRouteEvaluation seedEvaluation = state.evaluateLocation(
                location(0.0, 0.00035, 2_000L),
                1.2f,
                5f,
                90.0,
                2_000L,
                0L
        );
        NavigationRouteEvaluation firstMismatchEvaluation = state.evaluateLocation(
                location(0.0, 0.00018, 5_500L),
                1.2f,
                5f,
                270.0,
                5_500L,
                0L
        );
        NavigationRouteEvaluation secondMismatchEvaluation = state.evaluateLocation(
                location(0.0, 0.00008, 6_500L),
                1.2f,
                5f,
                270.0,
                6_500L,
                0L
        );

        assertFalse(seedEvaluation.shouldRecalculateRoute());
        assertFalse(firstMismatchEvaluation.shouldRecalculateRoute());
        assertFalse(firstMismatchEvaluation.isStableOnRouteSample());
        assertTrue(secondMismatchEvaluation.shouldRecalculateRoute());
        assertEquals(RouteDeviationPolicy.Reason.BEARING_MISMATCH, secondMismatchEvaluation.rerouteNotice.reason);
    }

    @Test
    public void addBlockedPointsAhead_escalatesNearbyRepeatsAndReplacesOldMarkers() {
        NavigationTextResources context = TestNavigationTextResources.metric();
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = new NavigationRequest(
                TREKKING_PROFILE,
                DESTINATION,
                new LatLon(0.0, 0.003),
                Collections.emptyList()
        );
        NavigationLocation currentLocation = location(0.0, 0.0, 1_000L);
        state.applyRouteResult(
                context,
                snapshot(request),
                routeWithoutHints(),
                currentLocation,
                5f,
                500L
        );

        var selector = state.components.blockedPointSelector;
        List<NogoPoint> first = selector.addBlockedPointsAhead(currentLocation, 10_000L);
        List<NogoPoint> second = selector.addBlockedPointsAhead(currentLocation, 12_000L);

        assertEquals(1, first.size());
        assertEquals(12.0, first.get(0).radiusMeters, 0.0);
        assertEquals(2, second.size());
        assertEquals(18.0, second.get(0).radiusMeters, 0.0);
        assertEquals(18.0, second.get(1).radiusMeters, 0.0);
        assertEquals(2, state.copyBlockedPoints().size());
    }
}
