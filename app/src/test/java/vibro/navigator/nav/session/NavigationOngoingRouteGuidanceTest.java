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
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.model.NavState;
import vibro.navigator.nav.model.NavigationRequest;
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
        var displayed = session.buildState(context, NavState.NO_DEADLINE, nowMs, null, null, null).routeStatus.guidance;
        assertFalse(displayed.maneuvers.isEmpty());
        var notification = ongoing(nowMs);
        assertEquals(displayed.nextLine, notification.title());
        assertEquals(displayed.afterNextLine, notification.collapsedBody());
        assertEquals(displayed.nextLine + "\n" + displayed.afterNextLine, notification.expandedBody());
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
