package vibro.navigator.nav.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.format.TestNavigationTextResources;
import vibro.navigator.nav.guidance.NavigationRerouteNotice;
import vibro.navigator.nav.guidance.NavigationTurnEvent;
import vibro.navigator.nav.guidance.NavigationTurnEventDispatcher;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationLocationUpdateResult;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.VoiceHint;
import vibro.navigator.nav.routing.NavigationRouteRecalculationReason;
import vibro.navigator.nav.routing.NavigationRouteRequestSnapshot;
import vibro.navigator.nav.session.NavigationSession;
import vibro.navigator.nav.session.NavigationSessionContextResources;
import vibro.navigator.nav.session.NavigationSessionResourceAdapter;
import vibro.navigator.nav.session.NavigationSessionSpeculativeRoutes;
import static org.junit.Assert.*;

public class NavigationReadyRouteNotificationTest {
    private static final String WARNING = "warning";
    private static final String TURN = "turn";
    @Test
    public void readyRoutePostsUsefulGuidanceImmediatelyWithoutACompetingWarning() {
        Fixture fixture = new Fixture(false);
        fixture.deliver();
        fixture.confirm();
        assertEquals(Collections.singletonList(TURN), fixture.foreground.posts);
        assertEquals(3, fixture.foreground.command);
        assertEquals(1, fixture.foreground.speechStopsBeforeTurn);
        assertEquals(1, fixture.fastRequests);
        assertEquals("calculationMs=700 callbackWaitMs=100 confirmationWaitMs=200 applicationMs=0 totalMs=1050",
                fixture.snapshot.timing.applicationCompleted());
    }

    @Test
    public void readyReplacementInsideTheInitialAccuracyCircleAnnouncesTheDueTurn() {
        verifyCloseReplacement(false);
        verifyCloseReplacement(true);
    }

    private static void verifyCloseReplacement(boolean singleInstruction) {
        var reference = new Fixture(singleInstruction);
        reference.confirm();
        var at = reference.session.getLastFilteredLocation();
        // Four meters to the turn with reported 5 m accuracy, directly on its incoming road.
        var fixture = new Fixture(singleInstruction);
        fixture.deliver(Fixture.route(at.getLatitude(), at.getLongitude() + 4.0 / 111_320));
        fixture.confirm();
        assertEquals(Collections.singletonList(TURN), fixture.foreground.posts);
        assertEquals(3, fixture.foreground.command);
        assertEquals(1, fixture.fastRequests);
    }

    @Test
    public void readyRouteWithoutAnActionableInstructionRetainsTheOffRouteNotice() {
        Fixture fixture = new Fixture(true);
        fixture.deliver();
        fixture.confirm();
        assertEquals(Collections.singletonList(WARNING), fixture.foreground.posts);
        assertFalse("The route is ready; do not claim recalculation is pending",
                fixture.foreground.notice.routeRecalculationExpected);
        assertEquals(1, fixture.fastRequests);
    }

    @Test
    public void pendingRouteWarnsImmediatelyThenDeliversGuidanceWhenReady() {
        Fixture fixture = new Fixture(false);
        fixture.confirm();
        assertEquals(Collections.singletonList(WARNING), fixture.foreground.posts);
        assertTrue(fixture.foreground.notice.routeRecalculationExpected);
        assertEquals(0, fixture.fastRequests);
        fixture.deliver();
        assertEquals(Arrays.asList(WARNING, TURN), fixture.foreground.posts);
        assertEquals(1, fixture.foreground.speechStopsBeforeTurn);
        assertEquals("calculationMs=700 callbackWaitMs=500 confirmationWaitMs=0 applicationMs=0 totalMs=1250",
                fixture.snapshot.timing.applicationCompleted());
    }

    @Test
    public void pendingRouteFailureDoesNotConsumeOrReplaceTheWarning() {
        Fixture fixture = new Fixture(false);
        fixture.confirm();
        fixture.callback.onRouteFailure(fixture.snapshot, new IllegalStateException("routing unavailable"));
        assertEquals(Collections.singletonList(WARNING), fixture.foreground.posts);
        assertEquals(0, fixture.fastRequests);
    }

    @Test
    public void delayedConfirmedRouteCannotPostATurnFromAnExpiredFix() {
        Fixture fixture = new Fixture(false);
        fixture.confirm();
        fixture.nowMs = 26_000;
        fixture.snapshot.timing.resultReceived();
        fixture.callback.onRouteApplied(fixture.snapshot, Fixture.route(.0003), 12_100);
        assertEquals(Collections.singletonList(WARNING), fixture.foreground.posts);
        assertTrue(fixture.session.hasActiveRoute());
        assertEquals(1, fixture.fastRequests);
    }

    @Test
    public void rerouteAppliedDuringPauseAnnouncesTheTurnFromTheFirstFreshOnRouteFix() {
        Fixture fixture = new Fixture(false);
        fixture.confirm();
        assertTrue(fixture.session.pause());
        fixture.deliver();
        assertEquals(Collections.singletonList(WARNING), fixture.foreground.posts);

        NavigationSessionContextResources.prepareProviderRecovery(fixture.session);
        assertTrue(fixture.session.resume());
        NavigationLocationUpdateResult resumed = fixture.accept(15_000, .0003, .00025);
        assertFalse(resumed.isDropped());
        assertEquals(1, resumed.turnEvents.size());
        assertEquals(NavigationTurnEvent.Type.INITIAL, resumed.turnEvents.get(0).type);
        assertEquals(83, resumed.turnEvents.get(0).distanceMeters, 1);
        fixture.delivery.dispatch(resumed.turnEvents);
        assertEquals(Arrays.asList(WARNING, TURN), fixture.foreground.posts);

        var next = fixture.accept(17_000, .0003, .00025);
        assertTrue(next.turnEvents.stream().noneMatch(event -> event.type == NavigationTurnEvent.Type.INITIAL));
    }

    @Test
    public void rerouteAppliedDuringPauseUsesTheDueApproachingAlert() {
        Fixture fixture = new Fixture(false);
        fixture.confirm();
        assertTrue(fixture.session.pause());
        fixture.deliver();

        NavigationSessionContextResources.prepareProviderRecovery(fixture.session);
        assertTrue(fixture.session.resume());
        var resumed = fixture.accept(20_000, .0003, .0009);
        assertEquals(1, resumed.turnEvents.size());
        assertEquals(NavigationTurnEvent.Type.IMMINENT, resumed.turnEvents.get(0).type);
        fixture.delivery.dispatch(resumed.turnEvents);
        var next = fixture.accept(21_000, .0003, .00091);
        assertTrue(next.turnEvents.isEmpty());
        assertEquals(Arrays.asList(WARNING, TURN), fixture.foreground.posts);
    }

    @Test
    public void rerouteAppliedDuringPauseWaitsForTrustedProgressAfterALongGap() {
        Fixture fixture = new Fixture(false);
        fixture.confirm();
        assertTrue(fixture.session.pause());
        fixture.deliver();

        NavigationSessionContextResources.prepareProviderRecovery(fixture.session);
        assertTrue(fixture.session.resume());
        var first = fixture.accept(30_000, .0003, .0009);
        assertFalse(first.isDropped());
        assertTrue(first.turnEvents.isEmpty());
        var next = fixture.accept(32_000, .0003, .00091);
        assertEquals(1, next.turnEvents.size());
        assertEquals(NavigationTurnEvent.Type.IMMINENT, next.turnEvents.get(0).type);
    }

    private static final class Fixture {
        private final NavigationSession session = new NavigationSession();
        private final Foreground foreground = new Foreground();
        private final NavigationServiceTurnEvents delivery = new NavigationServiceTurnEvents(session);
        private final NavigationServiceRouteCallback callback;
        private final NavigationRouteRequestSnapshot snapshot;
        private int fastRequests;
        private long nowMs = 12_000;
        private boolean confirmed;

        Fixture(boolean singleInstruction) {
            session.loadRequest(new NavigationRequest("trekking", "Target", new LatLon(0, .003), Collections.emptyList()));
            NavigationSessionResourceAdapter.start(session, TestNavigationTextResources.metric(), 10_000);
            accept(10_000, 0);
            NavigationRouteRequestSnapshot initial = session.prepareRouteRequest(true, 10_000);
            NavigationSessionResourceAdapter.applyRouteResult(session, TestNavigationTextResources.metric(), initial,
                    route(0), 10_000, 10_000);
            assertTrue(accept(12_000, .0003).shouldSpeculativelyRecalculateRoute());
            snapshot = session.speculativeRoutes().prepareRequest(false, 12_000,
                    NavigationRouteRecalculationReason.ROUTE_DEVIATION);
            assertNotNull(snapshot);
            snapshot.timing.start(() -> nowMs);
            nowMs = 12_700;
            snapshot.timing.calculationCompleted();
            delivery.attachDispatcher(new NavigationTurnEventDispatcher(foreground::sendImminentTurnNotification));
            callback = new NavigationServiceRouteCallback(TestNavigationTextResources.metric(), () -> singleInstruction,
                    session, NoOpNavigationOrientation.create(13_000), foreground, delivery,
                    () -> { fastRequests++; nowMs += 50; return nowMs; }, () -> { }, pending -> { }, () -> nowMs);
        }

        void deliver() {
            deliver(route(.0003));
        }

        void deliver(GeoJsonRoute replacement) {
            nowMs = confirmed ? 13_200 : 12_800;
            snapshot.timing.resultReceived();
            callback.onRouteApplied(snapshot, replacement, 12_100);
        }

        void confirm() {
            nowMs = 13_000;
            NavigationLocationUpdateResult result = accept(13_000, .0003);
            assertTrue(result.shouldRecalculateRoute());
            NavigationSessionSpeculativeRoutes.Confirmation confirmation = session.speculativeRoutes().confirmRecalculation(13_000);
            assertNotEquals(NavigationSessionSpeculativeRoutes.Confirmation.NONE, confirmation);
            confirmed = true;
            callback.onSpeculativeRouteConfirmed(result.getRerouteNotice(), confirmation);
        }

        private NavigationLocationUpdateResult accept(long time, double north) {
            return accept(time, north, time == 13_000 ? .0002 : 0);
        }

        private NavigationLocationUpdateResult accept(long time, double north, double east) {
            NavigationLocation location = new NavigationLocation("gps");
            location.setTime(time, time);
            location.setLatitude(north);
            location.setLongitude(east);
            location.setAccuracy(5);
            return NavigationSessionResourceAdapter.onRawLocationChanged(session, TestNavigationTextResources.metric(), location, time);
        }

        private static GeoJsonRoute route(double north) {
            return route(north, .001);
        }

        private static GeoJsonRoute route(double north, double turnLongitude) {
            return new GeoJsonRoute(Arrays.asList(new LatLon(north, 0), new LatLon(north, turnLongitude), new LatLon(north, .003)),
                    Collections.singletonList(new VoiceHint(1, 3, 0, 222, -90)), 300, 333);
        }
    }

    private static final class Foreground extends NoOpForegroundController {
        private final List<String> posts = new ArrayList<>();
        private NavigationRerouteNotice notice;
        private int command;
        private int speechStops;
        private int speechStopsBeforeTurn;
        @Override public void clearReplacedRouteSpeech() {
            speechStops++;
        }
        @Override public void sendOffRouteNotification(NavigationRerouteNotice notice) {
            posts.add(WARNING);
            this.notice = notice;
        }
        @Override public void sendImminentTurnNotification(VoiceHint hint, double distance, double time) {
            posts.add(TURN);
            command = hint.command;
            speechStopsBeforeTurn = speechStops;
        }
    }
}
