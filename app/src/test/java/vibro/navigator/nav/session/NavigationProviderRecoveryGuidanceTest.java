package vibro.navigator.nav.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static vibro.navigator.nav.location.NavigationLocationController.DEFAULT_UPDATE_INTERVAL_MS;
import static vibro.navigator.nav.location.NavigationLocationProviders.GPS_PROVIDER;
import static vibro.navigator.nav.location.NavigationLocationProviders.NETWORK_PROVIDER;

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
import vibro.navigator.nav.route.RouteStartApproach;
import vibro.navigator.nav.route.VoiceHint;

public class NavigationProviderRecoveryGuidanceTest {
    private static final TestNavigationTextResources TEXT = TestNavigationTextResources.metric();
    private static final double TURN_LONGITUDE = .001;
    private static final BeelineHandoff CYCLING_HANDOFF = new BeelineHandoff(.00117, .000171, 5, 4_000, .001025, .000075);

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
    public void forwardRecoveryPastAJunctionRetiresTheTurnEvenWithAnIncomingBearing() {
        assertForwardRecoveryPastAJunction(18);
    }

    @Test
    public void preciseForwardRecoveryCanRetireATurnWhileBearingDirectionIsHeld() {
        assertForwardRecoveryPastAJunction(5);
    }

    @Test
    public void recoveryWithAnIncomingBearingAlertsForTheSecondOfTwoCloseTurns() {
        var route = new GeoJsonRoute(List.of(new LatLon(0, 0), new LatLon(0, TURN_LONGITUDE),
                new LatLon(.00038, TURN_LONGITUDE), new LatLon(.00038, .003)),
                List.of(new VoiceHint(1, 2, 0, 0, -75), new VoiceHint(2, 5, 0, 0, 75)), 65, 380);
        for (boolean recover : new boolean[] {false, true}) {
            var trip = new Fixture(route);
            trip.approachFirstTurn();
            assertTrue(hasFinalAlert(trip.accept(26_000, .0009)));

            var betweenTurns = fix(31_000, .00022, TURN_LONGITUDE);
            betweenTurns.setAccuracy(5);
            betweenTurns.setBearing(90);
            betweenTurns.setBearingAccuracyDegrees(3);
            var atSecondTurn = recover ? trip.recover(betweenTurns) : trip.accept(betweenTurns);
            var afterBothTurns = fix(36_000, .00038, .00123);
            afterBothTurns.setBearing(90);
            afterBothTurns.setBearingAccuracyDegrees(3);
            assertTrue(atSecondTurn.turnEvents.stream().anyMatch(event -> event.type == NavigationTurnEvent.Type.PASSED
                    && event.hint.indexInTrack == 1));
            assertTrue("recovery=" + recover, atSecondTurn.turnEvents.stream().anyMatch(
                    event -> event.type == NavigationTurnEvent.Type.IMMINENT && event.timeSeconds <= 5
                            && event.hint.indexInTrack == 2));
            assertFalse(hasFinalAlert(trip.accept(afterBothTurns)));
        }
    }

    private static void assertForwardRecoveryPastAJunction(float accuracy) {
        var route = new GeoJsonRoute(List.of(new LatLon(0, 0), new LatLon(0, TURN_LONGITUDE),
                new LatLon(.00042, TURN_LONGITUDE), new LatLon(.00042, .003)),
                List.of(new VoiceHint(1, 2, 0, 0, -75), new VoiceHint(2, 5, 0, 0, 75)), 65, 380);
        for (int bearing : new int[] {0, 90, 270}) {
            var trip = new Fixture(route);
            trip.approachFirstTurn();
            assertTrue(hasFinalAlert(trip.accept(26_000, .0009)));
            assertNotNull(trip.display(26_000).routeStatus.compassState.orientationCue);

            var recovered = fix(31_000, .00021, TURN_LONGITUDE);
            recovered.setAccuracy(accuracy);
            recovered.setBearing(bearing);
            recovered.setBearingAccuracyDegrees(3);
            var update = trip.recover(recovered);

            var status = trip.display(31_000).routeStatus;
            assertTrue(status.guidance.nextLine.contains("Turn right"));
            assertEquals("bearing=" + bearing, bearing != 270, hasApproachingAlert(update));
            if (bearing == 270) {
                assertNull(status.compassState.orientationCue);
                var continuing = fix(33_000, .00034, TURN_LONGITUDE);
                continuing.setBearing(0);
                continuing.setBearingAccuracyDegrees(3);
                assertTrue(hasFinalAlert(trip.accept(continuing)));
            }
        }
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
        var recovered = positionFix(GPS_PROVIDER, 25_000, 0, .001012, 3);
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
    public void positionOnlyRecoveryUsesRecentRouteSpeedToTimeACyclingTurn() {
        String fused = LiveLocationCoordinator.FUSED_PROVIDER;
        var route = new GeoJsonRoute(List.of(new LatLon(0, 0), new LatLon(0, .00058),
                new LatLon(.00055, .00153), new LatLon(.0015, .0038)),
                List.of(new VoiceHint(1, 2, 0, 0, -30)), List.of(0d, 70d, 107d, 160d), 160, 465);
        for (boolean recover : new boolean[] {false, true}) {
            var trip = new Fixture(route, positionFix(fused, 10_000, 0, 0, 3));
            trip.accept(positionFix(fused, 14_000, 0, .000085, 3));
            trip.accept(positionFix(fused, 18_000, 0, .00017, 3));
            var before = trip.accept(positionFix(fused, 22_000, 0, .00026, 3));
            assertFalse(hasFinalAlert(before));
            var fix = positionFix(fused, 26_000, 0, .000411, 3);
            var atTurn = recover ? trip.recover(fix) : trip.accept(fix);
            assertTrue("recovery=" + recover, hasFinalAlert(atTurn));
            var afterTurn = trip.accept(positionFix(fused, 31_000, .000049, .000665, 3));
            assertTrue(afterTurn.filteredLocation.getLongitude() > .00058);
            assertFalse(hasFinalAlert(afterTurn));
        }
    }

    @Test
    public void positionOnlyRecoveryStillAlertsAfterElevenSeconds() {
        String fused = LiveLocationCoordinator.FUSED_PROVIDER;
        double turnLongitude = .000615;
        var route = new GeoJsonRoute(List.of(new LatLon(0, 0), new LatLon(0, turnLongitude),
                new LatLon(.00055, .00153), new LatLon(.0015, .0038)),
                List.of(new VoiceHint(1, 2, 0, 0, -30)), List.of(0d, 70d, 107d, 160d), 160, 465);
        for (boolean recover : new boolean[] {false, true}) {
            var trip = new Fixture(route, positionFix(fused, 10_000, 0, 0, 3));
            trip.accept(positionFix(fused, 14_000, 0, .000085, 3));
            trip.accept(positionFix(fused, 18_000, 0, .00017, 3));
            assertFalse(hasFinalAlert(trip.accept(positionFix(fused, 22_000, 0, .00026, 3))));

            var fix = positionFix(fused, 33_000, 0, .00053, 3);
            assertTrue("final alert after 11 seconds, paused=" + recover,
                    hasFinalAlert(recover ? trip.recover(fix) : trip.accept(fix)));
            var afterTurn = trip.accept(positionFix(fused, 38_000, .000049, .00072, 3));
            assertTrue(afterTurn.filteredLocation.getLongitude() > turnLongitude);
            assertFalse(hasFinalAlert(afterTurn));
        }
    }

    @Test
    public void positionOnlyRecoveryTimesTheFirstRoadTurnAtTheBeelineHandoff() {
        new BeelineHandoff(.00111, .000112, 8, 4_000, .001014, .000045).assertFinalAlert(3);
    }

    @Test
    public void positionOnlyRecoveryTimesTheFirstRoadTurnAtCyclingPaceAcrossCadences() {
        CYCLING_HANDOFF.assertFinalAlert(3);
        var fixedCadence = new BeelineHandoff(.00117, .00004275, 20, 1_000, .001025, .000075);
        fixedCadence.assertFinalAlert(3);
        fixedCadence.assertFinalAlert(5);
    }

    @Test
    public void beelineHandoffDoesNotInferRecoverySpeedAcrossProviders() {
        var trip = CYCLING_HANDOFF.approach(3);
        trip.session.setActiveLocationProviders("gps+network");
        var handoff = trip.recover(CYCLING_HANDOFF.handoffFix(NETWORK_PROVIDER, 3));

        assertFalse(hasFinalAlert(handoff));
        assertNull(trip.display(CYCLING_HANDOFF.timeMs()).routeStatus.compassState.routeStartApproachProjection);
    }

    private record BeelineHandoff(double turnLongitude, double stepLongitude, int approachSteps, long intervalMs,
            double handoffLongitude, double afterTurnLatitude) {

        long timeMs() {
            return 14_000 + intervalMs * approachSteps;
        }

        NavigationLocation handoffFix(String provider, float accuracyMeters) {
            return positionFix(provider, timeMs(), 0, handoffLongitude, accuracyMeters);
        }

        void assertFinalAlert(float accuracyMeters) {
            for (boolean recover : new boolean[] {false, true}) {
                var trip = approach(accuracyMeters);
                var handoff = handoffFix(GPS_PROVIDER, accuracyMeters);
                var result = recover ? trip.recover(handoff) : trip.accept(handoff, intervalMs);

                assertTrue("intervalMs=" + intervalMs + ", accuracy=" + accuracyMeters + ", recovery=" + recover,
                        hasFinalAlert(result));
                assertNull(trip.display(timeMs()).routeStatus.compassState.routeStartApproachProjection);
                assertFalse(hasFinalAlert(trip.accept(positionFix(GPS_PROVIDER,
                        timeMs() + 5_000, afterTurnLatitude, turnLongitude, accuracyMeters))));
            }
        }

        Fixture approach(float accuracyMeters) {
            var route = new GeoJsonRoute(List.of(new LatLon(0, 0), new LatLon(0, .001),
                    new LatLon(0, turnLongitude), new LatLon(.002, turnLongitude)),
                    List.of(new VoiceHint(0, RouteStartApproach.BEELINE_COMMAND, 0, 111, 0),
                            new VoiceHint(2, 2, 0, 0, -90)),
                    List.of(0d, 80d, 95d, 250d), 250, 346);
            var trip = new Fixture(route, positionFix(GPS_PROVIDER, 10_000, 0, 0, accuracyMeters));
            for (int step = 1; step <= approachSteps; step++) {
                var fix = positionFix(GPS_PROVIDER, 10_000 + intervalMs * step, 0, stepLongitude * step, accuracyMeters);
                var update = trip.accept(fix, intervalMs);
                assertFalse(hasFinalAlert(update));
            }
            assertNotNull(trip.display(timeMs() - 4_000).routeStatus.compassState.routeStartApproachProjection);
            return trip;
        }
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
    public void networkRecoveryKeepsTurnTimingAvailableForTheNextGpsFix() {
        for (float accuracy : new float[] {20, 80}) {
            var trip = cyclingApproach();
            trip.session.setActiveLocationProviders("gps+network");
            var network = trip.recover(positionFix(NETWORK_PROVIDER, 24_000, 0, .000945, accuracy));
            assertEquals(NETWORK_PROVIDER, network.filteredLocation.getProvider());
            assertFalse(hasFinalAlert(network));

            assertTrue("network accuracy=" + accuracy, hasFinalAlert(trip.accept(25_000, .001012)));
            assertFalse(hasFinalAlert(trip.accept(fix(28_000, .000014, .001225))));
        }
    }

    @Test
    public void firstRecoveryFixWithoutSpeedAccuracyCanLeaveTimingForTheNextGpsFix() {
        var trip = cyclingApproach();
        var early = positionFix(GPS_PROVIDER, 24_000, 0, .00086, 3);
        early.setSpeed(7);
        assertFalse(hasFinalAlert(trip.recover(early)));

        assertTrue(hasFinalAlert(trip.accept(27_000, .00104)));
        assertFalse(hasFinalAlert(trip.accept(fix(30_000, .00002, .001234))));
    }

    @Test
    public void recoveryTimingExpiresRelativeToTheLastFixBeforeThePause() {
        for (long gpsTime : new long[] {36_000, 37_000}) {
            var trip = cyclingApproach();
            trip.session.setActiveLocationProviders("gps+network");
            trip.recover(positionFix(NETWORK_PROVIDER, 33_000, 0, .000945, 80));

            assertEquals(gpsTime < 37_000, hasFinalAlert(trip.accept(gpsTime, .001012)));
        }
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
            approachFirstTurn();
        }

        void approachFirstTurn() {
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
            return accept(fix, DEFAULT_UPDATE_INTERVAL_MS);
        }

        NavigationLocationUpdateResult accept(NavigationLocation fix, long intervalMs) {
            var result = NavigationSessionResourceAdapter.onRawLocationChanged(
                    session, TEXT, fix, fix.getElapsedRealtimeMs(), intervalMs);
            assertFalse(result.isDropped());
            return result;
        }

        NavState display(long now) {
            return NavigationSessionResourceAdapter.buildState(session, TEXT, NavState.NO_DEADLINE, now,
                    null, 90.0, 5f);
        }
    }

    private static NavigationLocation fix(long time, double latitude, double longitude) {
        var location = positionFix(GPS_PROVIDER, time, latitude, longitude, 3);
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
