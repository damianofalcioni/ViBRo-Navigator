package vibro.navigator.nav.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import vibro.navigator.R;
import vibro.navigator.brouter.BRouterRouteException;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.foreground.NavigationNotificationText;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.model.NavGuidanceStatus;
import vibro.navigator.nav.model.NavState;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.VoiceHint;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class NavigationOngoingBlockedRoadTest {
    private static final long FIX_INTERVAL_MS = 3_000;
    private static final LatLon DESTINATION = point(100, 200);

    private final Context context = ApplicationProvider.getApplicationContext();
    private final NavigationSession session = new NavigationSession();
    private long nowMs = 100_000;

    @Before
    public void approachIntersection() {
        session.loadRequest(new NavigationRequest("trekking", "Destination", DESTINATION, List.of()));
        assertTrue(NavigationSessionResourceAdapter.start(session,
                NavigationSessionContextResources.textResources(session, context), nowMs));
        fix(0, 0, 90);
        install(route(List.of(point(0, 0), point(100, 0), DESTINATION), 1));
        for (int east = 15; east <= 90; east += 15) {
            fix(east, 0, 90);
        }
        assertTrue(background().title().contains(context.getString(R.string.direction_turn_left)));
    }

    @Test
    public void failedRerouteHidesTurnIntoClosureEvenAfterFailureNoticeClears() {
        var action = session.performBlockedRoadAction(nowMs);
        assertTrue(action.hasBlockedPoints());
        assertTrue(action.addedBlockedPoints.get(0).lat > point(0, 5).lat);
        assertStatus(R.string.action_blocked_road);

        var request = session.prepareRouteRequest(true, nowMs,
                context.getString(R.string.nav_route_notice_blocked_road_recalculating));
        assertNotNull(request);
        assertStatus(R.string.nav_calculating_route_title);
        assertTrue(session.applyRouteFailure(context, request, BRouterRouteException.fromTextResponse("no track found")));
        assertStatus(R.string.action_blocked_road);
        assertTrue(screen().routeStatus.progress.displayStatusBlock().contains(
                context.getString(R.string.nav_route_notice_no_alternative_keep_current)));

        fix(91, 0, 90);
        assertFalse(screen().routeStatus.progress.displayStatusBlock().contains(
                context.getString(R.string.nav_route_notice_no_alternative_keep_current)));
        assertStatus(R.string.action_blocked_road);

        for (int north = 5; north <= 65; north += 15) {
            fix(100, north, 0);
        }
        assertTrue(background().title().contains(context.getString(R.string.label_destination)));
        assertEquals(background(), ongoing(screen().routeStatus.guidance));
    }

    @Test
    public void replacementOnlyWithholdsThePreviewIfTheFirstTurnIsClear() {
        assertTrue(session.performBlockedRoadAction(nowMs).hasBlockedPoints());
        // The new route first heads away, but later crosses the same closure before rejoining.
        install(route(List.of(point(90, 0), point(90, -45), point(135, -45), point(135, 10),
                point(100, 10), DESTINATION), 1, 4));
        var displayed = screen().routeStatus.guidance;
        assertFalse(displayed.afterNextLine.isEmpty());
        assertEquals(NavigationNotificationText.instructions(displayed.nextLine, ""), background());
        assertEquals(background(), ongoing(displayed));

        // A usable detour rejoins the old road beyond the circle.
        install(route(List.of(point(90, 0), point(90, -45), point(135, -45), point(135, 45),
                point(100, 45), DESTINATION), 1, 4));
        displayed = screen().routeStatus.guidance;
        assertEquals(NavigationNotificationText.instructions(displayed.nextLine, displayed.afterNextLine), background());
        assertEquals(background(), ongoing(displayed));
    }

    @Test
    public void withholdsTurnWhenTheClosureStartsJustBeyondTheIntersection() {
        fix(98, 0, 90);
        assertTrue(background().title().contains(context.getString(R.string.direction_turn_left)));

        var action = session.performBlockedRoadAction(nowMs);
        assertTrue(action.hasBlockedPoints());
        var circle = action.addedBlockedPoints.get(0);
        assertTrue(circle.lat > point(0, circle.radiusMeters).lat);
        assertStatus(R.string.action_blocked_road);
    }

    @Test
    public void keepsAnActiveBeelineButWithholdsItsBlockedRoadPreview() {
        assertTrue(session.performBlockedRoadAction(nowMs).hasBlockedPoints());
        install(route(List.of(point(100, -60), point(100, 40), DESTINATION), 1));

        var displayed = screen().routeStatus.guidance;
        assertTrue(displayed.nextLine.contains(context.getString(R.string.direction_beeline)));
        assertFalse(displayed.afterNextLine.isEmpty());
        assertEquals(NavigationNotificationText.instructions(displayed.nextLine, ""), background());
        assertEquals(background(), ongoing(displayed));
    }

    private void install(GeoJsonRoute route) {
        var request = session.prepareRouteRequest(true, nowMs);
        assertNotNull(request);
        session.applyRouteResult(context, request, route, nowMs, nowMs);
    }

    private void assertStatus(int resource) {
        var expected = new NavigationNotificationText(context.getString(resource));
        assertEquals(expected, background());
        assertEquals(expected, ongoing(screen().routeStatus.guidance));
    }

    private NavigationNotificationText background() {
        return ongoing(null);
    }

    private NavigationNotificationText ongoing(NavGuidanceStatus visibleGuidance) {
        return NavigationSessionContextResources.buildOngoingInstruction(session, context, nowMs, false, visibleGuidance);
    }

    private NavState screen() {
        return session.buildState(context, NavState.NO_DEADLINE, nowMs, null, null, null);
    }

    private void fix(double east, double north, float bearing) {
        nowMs += FIX_INTERVAL_MS;
        var point = point(east, north);
        var location = new NavigationLocation("gps");
        location.setLatitude(point.lat);
        location.setLongitude(point.lon);
        location.setAccuracy(3);
        location.setSpeed(5);
        location.setSpeedAccuracyMetersPerSecond(0.2f);
        location.setBearing(bearing);
        location.setBearingAccuracyDegrees(3);
        location.setTime(nowMs, nowMs);
        session.onRawLocationChanged(context, location, nowMs, FIX_INTERVAL_MS);
    }

    private static GeoJsonRoute route(List<LatLon> points, int... turns) {
        var hints = new ArrayList<VoiceHint>();
        for (int turn : turns) {
            hints.add(new VoiceHint(turn, 2, 0, 0, -90));
        }
        return new GeoJsonRoute(points, hints, 60, new PolylineIndex(points).totalLengthMeters());
    }

    private static LatLon point(double east, double north) {
        return new LatLon(north / 111_320, east / 111_320);
    }
}
