package vibro.navigator.nav.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.format.TestNavigationTextResources;
import vibro.navigator.nav.guidance.NavigationTurnEvent;
import vibro.navigator.nav.location.LiveLocationCoordinator;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationLocationUpdateResult;
import vibro.navigator.nav.model.NavPauseStatus.LocationAvailability;
import vibro.navigator.nav.model.NavState;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.presentation.NavStateResourceComposer;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.VoiceHint;

public class NavigationProviderRecoveryGuidanceTest {
    private static final TestNavigationTextResources TEXT = TestNavigationTextResources.metric();
    private static final double TURN_LONGITUDE = .001;

    @Test
    public void lossOfLocationHidesTurnCueWhileKeepingTheRouteVisible() {
        Fixture trip = new Fixture();
        assertTrue(hasFinalAlert(trip.accept(26_000, .0009)));
        assertTrue(trip.session.pause());
        var paused = trip.display(27_000);
        var compass = paused.routeStatus.compassState;
        assertNotNull(compass.orientationCue);

        for (var availability : List.of(LocationAvailability.DISABLED, LocationAvailability.WAITING)) {
            var unavailable = NavStateResourceComposer.withLocationStatus(TEXT, paused, availability);
            assertTrue(unavailable.pauseStatus.paused);
            assertEquals(availability, unavailable.pauseStatus.locationAvailability);
            var visible = unavailable.routeStatus.compassState;
            assertSame(compass.routePoints, visible.routePoints);
            assertNull(visible.orientationCue);
        }
    }

    @Test
    public void firstReliableFixAfterABriefPauseRetiresAPassedTurn() {
        Fixture trip = new Fixture();
        assertTrue(hasFinalAlert(trip.accept(26_000, .0009)));
        assertNotNull(trip.display(26_000).routeStatus.compassState.orientationCue);
        var resumed = trip.recover(31_000, .0013);

        assertTrue(resumed.filteredLocation.getLongitude() > TURN_LONGITUDE);
        var guidance = trip.display(31_000).routeStatus;
        assertNull(guidance.compassState.orientationCue);
        assertFalse(guidance.guidance.nextLine.contains("Turn left"));
    }

    @Test
    public void firstReliableFixAfterABriefPauseCanIssueTheFinalAlert() {
        Fixture trip = new Fixture();
        var resumed = trip.recover(26_000, .00082);

        assertTrue(hasFinalAlert(resumed));
        var next = trip.accept(29_000, .0011);
        assertTrue(next.filteredLocation.getLongitude() > TURN_LONGITUDE);
        assertTrue(next.turnEvents.stream().noneMatch(event -> event.type == NavigationTurnEvent.Type.IMMINENT));
    }

    @Test
    public void firstFixAlertsInTimeWhenTheRiderIsMovingFasterThanTheRouteEstimate() {
        var trip = cyclingApproach();

        var resumed = trip.recover(25_000, .001012);
        assertTrue(hasFinalAlert(resumed));
        var next = trip.accept(fix(28_000, .000007, .001212));
        assertTrue(next.filteredLocation.getLongitude() > .0012);
        assertFalse(hasFinalAlert(next));
    }

    @Test
    public void firstFixWithoutSpeedAccuracyCanUseRecentForwardProgress() {
        var trip = cyclingApproach();
        var recovered = positionFix("gps", 25_000, 0, .001012, 3);
        recovered.setSpeed(7);

        assertTrue(hasFinalAlert(trip.recover(recovered)));
    }

    @Test
    public void positionOnlyRecoveryCanUseRecentSameProviderForwardProgress() {
        var destination = new LatLon(.0015, .0038);
        var route = new GeoJsonRoute(List.of(new LatLon(0, 0), new LatLon(0, .00045),
                new LatLon(.00055, .0014), destination), List.of(new VoiceHint(1, 2, 0, 0, -30)),
                List.of(0d, 60d, 105d, 200d), 200, 465);
        String fused = LiveLocationCoordinator.FUSED_PROVIDER;
        var trip = new Fixture(route, positionFix(fused, 10_000, 0, 0, 3));
        trip.accept(positionFix(fused, 14_000, 0, .00009, 3));
        trip.accept(positionFix(fused, 18_000, 0, .00018, 3));
        trip.accept(positionFix(fused, 22_000, 0, .00027, 3));

        assertTrue(hasFinalAlert(trip.recover(positionFix(fused, 26_000, 0, .000365, 3))));
    }

    @Test
    public void recoveryDoesNotAnnounceATurnWhenTheRiderIsHeadingAway() {
        var trip = new Fixture(cyclingRoute());
        trip.accept(14_000, .00027);
        trip.accept(18_000, .00054);
        assertFalse(hasFinalAlert(trip.accept(22_000, .00078)));
        var slowing = fix(26_000, 0, .00094);
        slowing.setSpeed(4.5f);
        assertFalse(hasFinalAlert(trip.accept(slowing)));
        var nearTurn = fix(29_000, 0, .0010);
        nearTurn.setSpeed(1.7f);
        assertFalse(hasFinalAlert(trip.accept(nearTurn)));

        var headingAway = fix(35_000, 0, .000915);
        headingAway.setAccuracy(18);
        headingAway.setBearing(270);
        headingAway.setBearingAccuracyDegrees(3);
        assertFalse(hasApproachingAlert(trip.recover(headingAway)));
    }

    @Test
    public void coarseNetworkRecoveryLeavesTurnTimingAvailableForTheFirstPreciseFix() {
        var trip = cyclingApproach();
        trip.session.setActiveLocationProviders("gps+network");
        var coarse = trip.recover(positionFix("network", 24_000, 0, .000945, 80));
        assertEquals("network", coarse.filteredLocation.getProvider());
        assertFalse(hasFinalAlert(coarse));

        assertTrue(hasFinalAlert(trip.accept(25_000, .001012)));
        assertFalse(hasFinalAlert(trip.accept(fix(28_000, .000014, .001225))));
    }

    private static Fixture cyclingApproach() {
        var trip = new Fixture(cyclingRoute());
        trip.accept(14_000, .00027);
        var earlier = trip.accept(18_000, .00054);
        var beforePause = trip.accept(22_000, .00081);
        assertTrue(hasApproachingAlert(earlier) || hasApproachingAlert(beforePause));
        assertFalse(hasFinalAlert(earlier));
        assertFalse(hasFinalAlert(beforePause));
        return trip;
    }

    private static GeoJsonRoute cyclingRoute() {
        var destination = new LatLon(.0015, .0038);
        return new GeoJsonRoute(List.of(new LatLon(0, 0), new LatLon(0, .0012),
                new LatLon(.00055, .00215), destination), List.of(new VoiceHint(1, 2, 0, 0, -30)),
                List.of(0d, 39d, 75d, 132d), 132, 465);
    }

    private static boolean hasFinalAlert(NavigationLocationUpdateResult result) {
        return result.turnEvents.stream().anyMatch(event -> event.type == NavigationTurnEvent.Type.IMMINENT
                && event.timeSeconds <= 5);
    }

    private static boolean hasApproachingAlert(NavigationLocationUpdateResult result) {
        return result.turnEvents.stream().anyMatch(event -> event.type == NavigationTurnEvent.Type.IMMINENT);
    }

    private static final class Fixture {
        private final NavigationSession session = new NavigationSession();

        Fixture() {
            this(new GeoJsonRoute(List.of(new LatLon(0, 0), new LatLon(0, TURN_LONGITUDE),
                    new LatLon(0, .002), new LatLon(0, .004)),
                    List.of(new VoiceHint(1, 2, 0, 0, -75)), 80, 444));
            accept(14_000, .0002);
            accept(18_000, .00045);
            accept(22_000, .00063);
        }

        Fixture(GeoJsonRoute route) {
            this(route, fix(10_000, 0, 0));
        }

        Fixture(GeoJsonRoute route, NavigationLocation start) {
            session.loadRequest(new NavigationRequest("trekking", "Target", route.track.get(route.track.size() - 1), List.of()));
            assertTrue(NavigationSessionResourceAdapter.start(session, TEXT, 10_000));
            accept(start);
            NavigationSessionResourceAdapter.applyRouteResult(session, TEXT, session.prepareRouteRequest(true, 10_000),
                    route, 10_000, 10_000);
        }

        NavigationLocationUpdateResult recover(long time, double longitude) {
            return recover(fix(time, 0, longitude));
        }

        NavigationLocationUpdateResult recover(NavigationLocation fix) {
            assertTrue(session.pause());
            NavigationSessionContextResources.prepareProviderRecovery(session);
            var result = session.components.locationEvaluator.onRecoveryLocation(TEXT, session.currentNavigationRequest(),
                    fix, fix.getElapsedRealtimeMs(), 1_000L, () -> assertTrue(session.resume()));
            assertFalse(result.isDropped());
            assertFalse(session.isPaused());
            return result;
        }

        NavigationLocationUpdateResult accept(long time, double longitude) {
            return accept(fix(time, 0, longitude));
        }

        NavigationLocationUpdateResult accept(NavigationLocation fix) {
            var result = NavigationSessionResourceAdapter.onRawLocationChanged(session, TEXT, fix, fix.getElapsedRealtimeMs());
            assertFalse(result.isDropped());
            return result;
        }

        NavState display(long now) {
            return NavigationSessionResourceAdapter.buildState(session, TEXT, NavState.NO_DEADLINE, now,
                    null, 90.0, 5f);
        }
    }

    private static NavigationLocation fix(long time, double latitude, double longitude) {
        var location = positionFix("gps", time, latitude, longitude, 3);
        location.setSpeed(7);
        location.setSpeedAccuracyMetersPerSecond(0.2f);
        return location;
    }

    private static NavigationLocation positionFix(String provider, long time, double latitude, double longitude, float accuracy) {
        var location = new NavigationLocation(provider);
        location.setTime(time, time);
        location.setLatitude(latitude);
        location.setLongitude(longitude);
        location.setAccuracy(accuracy);
        return location;
    }
}
