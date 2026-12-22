package vibro.navigator.nav.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;

import vibro.navigator.R;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.foreground.NavigationNotificationText;
import vibro.navigator.nav.guidance.RouteDeviationPolicy;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.model.NavGuidanceStatus;
import vibro.navigator.nav.model.NavState;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.model.NavigationRoutingMode;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.VoiceHint;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class NavigationOngoingRouteGuidanceTest {
    private static final long START_MS = 1_000;
    private static final LatLon DESTINATION = new LatLon(0.001, 0.002);

    private final Context context = ApplicationProvider.getApplicationContext();
    private final NavigationSession session = new NavigationSession();

    @Test
    public void routeDepartureHoldsOldInstructionsBeforeAndAfterFailedCalculation() {
        startAt(new LatLon(0, 0));
        assertInstructionMatchesScreen(START_MS);

        var suspected = session.onRawLocationChanged(context, fix(new LatLon(0.0003, 0), 3_000), 3_000);
        assertFalse(suspected.shouldRecalculateRoute());
        assertStatus(R.string.notification_off_route_title, 3_000);
        var confirmed = session.onRawLocationChanged(context, fix(new LatLon(0.0003, 0.0002), 4_000), 4_000);
        assertTrue(confirmed.shouldRecalculateRoute());
        var reroute = session.prepareRouteRequest(true, 4_000);
        assertNotNull(reroute);
        assertStatus(R.string.nav_calculating_route_title, 4_000);
        assertTrue(session.applyRouteFailure(context, reroute, new IllegalStateException("Route unavailable")));
        assertStatus(R.string.notification_off_route_title, 4_000);

        var replacement = session.prepareRouteRequest(true, 5_000);
        assertNotNull(replacement);
        session.applyRouteResult(context, replacement, route(replacement.start), 5_000, 5_000);
        assertInstructionMatchesScreen(5_000);
    }

    @Test
    public void activeRouteStartBeelineIsNotTreatedAsAnOffRouteRoadInstruction() {
        startAt(new LatLon(0.0003, 0));
        assertInstructionMatchesScreen(START_MS);
        assertTrue(ongoing(START_MS).title().contains(context.getString(R.string.direction_beeline)));
    }

    @Test
    public void confirmedRoundTripReversalHoldsRoadGuidanceUntilForwardProgress() {
        LatLon origin = eastOfStart(0);
        var points = List.of(origin, eastOfStart(200), new LatLon(0.002, 0.0018), new LatLon(0.002, 0), origin);
        var loop = new GeoJsonRoute(points, List.of(new VoiceHint(1, 2, 0, 200, -90)),
                160, new PolylineIndex(points).totalLengthMeters());
        session.loadRequest(new NavigationRequest(NavigationRoutingMode.ROUND_TRIP, "trekking", null,
                "Loop", origin, List.of(), 1400));
        long nowMs = 100_000;
        assertTrue(NavigationSessionResourceAdapter.start(session,
                NavigationSessionContextResources.textResources(session, context), nowMs));
        travel(0, 90, nowMs);
        var request = session.prepareRouteRequest(true, nowMs);
        assertNotNull(request);
        session.applyRouteResult(context, request, loop, nowMs, nowMs);
        for (int i = 1; i <= 10; i++) {
            travel(i * 15, 90, nowMs += 3_000);
        }
        travel(140, 270, nowMs += 2_000);
        assertEquals(NavGuidanceStatus.RoadState.NORMAL, guidance(nowMs).roadState);

        boolean confirmed = false;
        for (int east = 130; east >= 70; east -= 10) {
            var update = travel(east, 270, nowMs += 2_000);
            assertFalse(update.shouldRecalculateRoute());
            confirmed |= update.getRerouteNotice() != null
                    && update.getRerouteNotice().reason == RouteDeviationPolicy.Reason.BEARING_MISMATCH;
            if (confirmed) {
                assertStatus(R.string.notification_wrong_direction_title, nowMs);
                assertTrue(guidance(nowMs).maneuvers.isEmpty());
            }
        }
        assertTrue(confirmed);
        var stationary = fix(eastOfStart(70), nowMs += 3_000);
        stationary.setSpeed(0);
        session.onRawLocationChanged(context, stationary, nowMs);
        assertStatus(R.string.notification_wrong_direction_title, nowMs);

        for (int east = 80; east <= 140; east += 10) {
            travel(east, 90, nowMs += 2_000);
        }
        assertEquals(NavGuidanceStatus.RoadState.NORMAL, guidance(nowMs).roadState);
        assertTrue(ongoing(nowMs).title().contains(context.getString(R.string.direction_turn_left)));
    }

    private vibro.navigator.nav.location.NavigationLocationUpdateResult travel(double east, float bearing, long nowMs) {
        var location = fix(eastOfStart(east), nowMs);
        location.setAccuracy(3);
        location.setSpeedAccuracyMetersPerSecond(0.2f);
        location.setBearing(bearing);
        location.setBearingAccuracyDegrees(3);
        return session.onRawLocationChanged(context, location, nowMs, 3_000);
    }

    private static LatLon eastOfStart(double meters) {
        return new LatLon(0, meters / 111_320);
    }

    private NavGuidanceStatus guidance(long nowMs) {
        return session.buildState(context, NavState.NO_DEADLINE, nowMs, null, null, null).routeStatus.guidance;
    }

    private void startAt(LatLon point) {
        session.loadRequest(new NavigationRequest("trekking", "Destination", DESTINATION, List.of()));
        assertTrue(NavigationSessionResourceAdapter.start(session,
                NavigationSessionContextResources.textResources(session, context), START_MS));
        session.onRawLocationChanged(context, fix(point, START_MS), START_MS);
        var request = session.prepareRouteRequest(true, START_MS);
        assertNotNull(request);
        session.applyRouteResult(context, request, route(new LatLon(0, 0)), START_MS, START_MS);
    }

    private void assertInstructionMatchesScreen(long nowMs) {
        var displayed = guidance(nowMs);
        assertFalse(displayed.maneuvers.isEmpty());
        var notification = ongoing(nowMs);
        var resources = NavigationSessionContextResources.textResources(session, context);
        assertEquals(vibro.navigator.nav.foreground.NavigationOngoingInstructionText.from(resources, displayed), notification);
        assertEquals(notification, NavigationSessionContextResources.buildOngoingInstruction(
                session, context, nowMs, false, displayed));
    }

    private void assertStatus(int resource, long nowMs) {
        assertEquals(new NavigationNotificationText(context.getString(resource)), ongoing(nowMs));
    }

    private NavigationNotificationText ongoing(long nowMs) {
        return NavigationSessionContextResources.buildOngoingInstruction(session, context, nowMs, false, null);
    }

    private static NavigationLocation fix(LatLon point, long nowMs) {
        var location = new NavigationLocation("gps");
        location.setLatitude(point.lat);
        location.setLongitude(point.lon);
        location.setAccuracy(5);
        location.setSpeed(5);
        location.setTime(nowMs);
        return location;
    }

    private static GeoJsonRoute route(LatLon start) {
        return new GeoJsonRoute(List.of(start, new LatLon(0, 0.001), new LatLon(0, 0.002), DESTINATION),
                List.of(new VoiceHint(2, 2, 0, 0, -90)), List.of(0.0, 40.0, 80.0, 120.0), 120, 330);
    }
}
