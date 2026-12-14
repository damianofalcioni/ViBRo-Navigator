package vibro.navigator.nav.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.format.TestNavigationTextResources;
import vibro.navigator.nav.guidance.RouteDeviationPolicy;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.VoiceHint;

public class NavigationHairpinGuidanceTest extends NavigationSessionRouteStateTestSupport {
    private static final double DEGREES_PER_METER = 0.000009;

    @Test
    public void displayUsesTheSameApproachLegAsTurnGuidance() {
        var state = startHairpin();
        evaluate(state, fix(72, 0, 10_000, 7f), 90.0);
        var ambiguousFix = fix(80, 4, 11_000, 7f);
        evaluate(state, ambiguousFix, 90.0);

        var display = state.advanceDisplayState(NavigationDisplaySnapshot.builder(TestNavigationTextResources.metric())
                .location(ambiguousFix, 7f, false, 5f)
                .motionState(NavigationMotionState.MOVING)
                .timing(12_000, 11_000)
                .build());
        var turn = display.routeStatus.guidance.maneuvers.get(0);
        assertEquals(1, turn.hint.indexInTrack);
        assertEquals(20.0, turn.distanceMeters, 0.1);
        assertEquals(90.0, state.currentDisplayBearingDegrees(ambiguousFix), 1.0);
    }

    @Test
    public void walkingBackwardOnTheApproachConfirmsWrongDirectionDespiteTheNearbyReturnLeg() {
        assertWrongDirectionConfirmed(6);
        assertWrongDirectionConfirmed(2.5);
    }

    @Test
    public void fixSnappedToTheFirstCornerShowsTheNextLeftAgainstTheOutgoingRoad() {
        var index = new PolylineIndex(List.of(point(0, -120), point(0, 0), point(10, 0), point(86.6, 64.28)));
        var turn = new VoiceHint(2, 2, 0, 100, -40);
        var hints = List.of(new VoiceHint(1, 5, 0, 10, 90), turn);
        var match = index.match(point(-1, 1), -1);
        assertEquals(0, match.segmentIndex);

        var cue = RoadTurnOrientationCue.resolve(turn, index, match, hints, true);
        assertNotNull(cue);
        assertEquals(90f, cue.routeReferenceHeadingDegrees, 0.1f);
        assertEquals(50f, cue.targetHeadingDegrees, 0.1f);
    }

    @Test
    public void curvedConnectorKeepsTheNextLeftArcOnTheLeft() {
        var index = new PolylineIndex(List.of(point(-100, 0), point(0, 0), point(10.65, 7.46),
                point(16.45, 5.91), point(113.04, 31.79)));
        var turn = new VoiceHint(3, 3, 0, 100, -30);
        var hints = List.of(new VoiceHint(1, 3, 0, 19, -35), turn);
        var cue = RoadTurnOrientationCue.resolve(turn, index, index.match(point(6.55, 4.59), -1), hints, true);

        assertNotNull(cue);
        assertEquals(105f, cue.routeReferenceHeadingDegrees, 0.2f);
        assertEquals(75f, cue.targetHeadingDegrees, 0.2f);
    }

    private static void assertWrongDirectionConfirmed(double legSpacingMeters) {
        var state = startHairpin(legSpacingMeters);
        evaluate(state, fix(83, 0, 10_000, 1.5f), 90.0);
        var firstBackward = evaluate(state, fix(78.5, 0, 13_000, 1.5f), 270.0);
        assertFalse(firstBackward.shouldRecalculateRoute());
        assertTrue(firstBackward.isRouteDeviationConfirmationPending());

        var confirmed = evaluate(state, fix(74, 0, 16_000, 1.5f), 270.0);
        assertTrue(confirmed.shouldRecalculateRoute());
        assertEquals(RouteDeviationPolicy.Reason.BEARING_MISMATCH, confirmed.rerouteNotice.reason);
    }

    private static NavigationSessionRouteState startHairpin() {
        return startHairpin(6);
    }

    private static NavigationSessionRouteState startHairpin(double legSpacingMeters) {
        LatLon destination = point(0, legSpacingMeters);
        var route = new GeoJsonRoute(List.of(point(0, 0), point(100, 0), point(100, legSpacingMeters), destination),
                List.of(new VoiceHint(1, 2, 0, 6, -90), new VoiceHint(2, 2, 0, 100, -90)),
                40, 206);
        var request = new NavigationRequest(TREKKING_PROFILE, DESTINATION, destination, List.of());
        var state = new NavigationSessionRouteState();
        state.applyRouteResult(TestNavigationTextResources.metric(), snapshot(request), route, null, 0f, 9_000);
        return state;
    }

    private static NavigationRouteEvaluation evaluate(NavigationSessionRouteState state, NavigationLocation fix,
            double bearing) {
        return state.evaluateLocation(fix, fix.getSpeed(), fix.getAccuracy(), bearing, fix.getElapsedRealtimeMs(), 0L);
    }

    private static NavigationLocation fix(double east, double north, long time, float speed) {
        var point = point(east, north);
        var fix = location(point.lat, point.lon, time);
        fix.setTime(time, time);
        fix.setSpeed(speed);
        fix.setSpeedAccuracyMetersPerSecond(0.2f);
        return fix;
    }

    private static LatLon point(double east, double north) {
        return new LatLon(north * DEGREES_PER_METER, east * DEGREES_PER_METER);
    }
}
