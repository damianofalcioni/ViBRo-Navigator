package vibro.navigator.nav.session;

import org.junit.Test;
import vibro.navigator.nav.format.NavigationTripStatsFormatter;
import vibro.navigator.nav.format.TestNavigationTextResources;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationLocationUpdateResult;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static vibro.navigator.nav.session.NavigationMovingEvidenceIntegrationTest.start;

public class NavigationSparseTripStatsIntegrationTest {
    @Test
    public void scheduledSparseGpsFixesRecoverMovingTimeAndDistanceInBothModes() {
        for (boolean routed : new boolean[] {false, true}) {
            NavigationSession session = startDriving(routed);
            var before = session.components.tripStatsTracker.snapshot();
            assertEquals(before.movingDurationMs + 10_000, before.movingDurationMs(30_000));

            acceptDrivingFix(session, 30_000, 20_000);
            acceptDrivingFix(session, 90_040, 60_000);

            var after = session.components.tripStatsTracker.snapshot();
            assertEquals(80_040, after.movingDurationMs - before.movingDurationMs);
            assertEquals(before.stationaryDurationMs, after.stationaryDurationMs);
            assertTrue(after.travelledDistanceMeters - before.travelledDistanceMeters > 1_900);
            assertEquals(after.travelledDistanceMeters, after.movingAverageDistanceMeters, 0.001);
            assertEquals(after.movingDurationMs, after.movingAverageDurationMs());
        }
    }

    private static void acceptDrivingFix(NavigationSession session, long time, long interval) {
        acceptDrivingFix(session, time, interval, (time - 1_000) * 0.025, 0, 13);
    }

    static NavigationLocationUpdateResult acceptDrivingFix(NavigationSession session, long time, long interval,
            double eastMeters, double northMeters, float accuracyMeters) {
        return acceptFix(session, time, interval, eastMeters, northMeters, accuracyMeters, 25);
    }

    static NavigationLocationUpdateResult acceptFix(NavigationSession session, long time, long interval,
            double eastMeters, double northMeters, float accuracyMeters, float speed) {
        return acceptFix(session, time, interval, eastMeters, northMeters, accuracyMeters, speed,
                speed < 2 ? 0.1f : 0.25f);
    }

    private static NavigationLocationUpdateResult acceptFix(NavigationSession session, long time, long interval,
            double eastMeters, double northMeters, float accuracyMeters, float speed, float speedAccuracy) {
        return acceptFix(session, time, time, interval, eastMeters, northMeters, accuracyMeters, speed, speedAccuracy);
    }

    static NavigationLocationUpdateResult acceptFix(NavigationSession session, long time, long received,
            long interval, double eastMeters, double northMeters, float accuracyMeters, float speed, float speedAccuracy) {
        NavigationLocation location = new NavigationLocation("gps");
        location.setTime(time, time);
        location.setLongitude(eastMeters / 111_320.0);
        location.setLatitude(northMeters / 111_320.0);
        location.setAccuracy(accuracyMeters);
        if (Float.isFinite(speed)) {
            location.setSpeed(speed);
        }
        if (Float.isFinite(speedAccuracy)) {
            location.setSpeedAccuracyMetersPerSecond(speedAccuracy);
        }
        var result = NavigationSessionResourceAdapter.onRawLocationChanged(session, TestNavigationTextResources.metric(),
                location, received, interval);
        assertFalse(result.isDropped());
        return result;
    }

    @Test
    public void uncorroboratedDetourIsDiscardedAndTheReturnFixStartsANewTripSegment() {
        NavigationSession session = startDriving(true);
        var before = session.components.tripStatsTracker.snapshot();
        var offRoute = acceptDrivingFix(session, 70_000, 60_000, 1_725, 60, 13);
        assertEquals(3_000, offRoute.getSuggestedUpdateIntervalMs());
        var held = session.components.tripStatsTracker.snapshot();
        assertEquals(before.movingDurationMs + 10_000, held.movingDurationMs(73_000));
        assertEquals(before.travelledDistanceMeters, held.travelledDistanceMeters, 0);

        acceptDrivingFix(session, 73_000, 3_000, 1_800, 60, 13);
        acceptDrivingFix(session, 76_000, 3_000, 1_875, 0, 5);
        var recovered = session.components.tripStatsTracker.snapshot();
        assertEquals(held.travelledDistanceMeters, recovered.travelledDistanceMeters, 0);
        assertEquals(held.movingDurationMs, recovered.movingDurationMs);
        assertEquals(held.movingDurationMs + 3_000, recovered.movingDurationMs(79_000));

        acceptDrivingFix(session, 79_000, 3_000, 1_950, 0, 5);
        var after = session.components.tripStatsTracker.snapshot();
        assertEquals(recovered.movingDurationMs + 3_000, after.movingDurationMs);
        assertEquals(75, after.travelledDistanceMeters - recovered.travelledDistanceMeters, 2);
    }

    @Test
    public void confirmedDetourRecoversShortTravelAfterTheInitialOffRouteFix() {
        NavigationSession session = startDriving(true);
        var before = session.components.tripStatsTracker.snapshot();
        acceptDrivingFix(session, 70_000, 60_000, 1_650, 75, 5);
        acceptDrivingFix(session, 73_000, 3_000, 1_725, 75, 5);
        var held = session.components.tripStatsTracker.snapshot();
        assertEquals(before.movingDurationMs + 10_000, held.movingDurationMs);
        assertEquals(before.travelledDistanceMeters, held.travelledDistanceMeters, 0);

        acceptDrivingFix(session, 76_000, 3_000, 1_800, 75, 5);
        acceptDrivingFix(session, 79_000, 3_000, 1_875, 75, 5);
        var after = session.components.tripStatsTracker.snapshot();
        assertEquals(9_000, after.movingDurationMs - held.movingDurationMs);
        assertEquals(225, after.travelledDistanceMeters - held.travelledDistanceMeters, 2);
    }

    @Test
    public void plausibleReturnCanCorroborateAShortDetour() {
        NavigationSession session = startDriving(true);
        acceptDrivingFix(session, 70_000, 60_000, 1_725, 48, 5);
        var held = session.components.tripStatsTracker.snapshot();
        acceptDrivingFix(session, 73_000, 3_000, 1_800, 48, 5);
        acceptDrivingFix(session, 76_000, 3_000, 1_800 + Math.sqrt(75 * 75 - 38 * 38), 10, 5);

        var rejoined = session.components.tripStatsTracker.snapshot();
        assertEquals(6_000, rejoined.movingDurationMs - held.movingDurationMs);
        assertEquals(150, rejoined.travelledDistanceMeters - held.travelledDistanceMeters, 2);
    }

    @Test
    public void plausibleReturnCannotCorroborateAnEarlierPositionJump() {
        NavigationSession session = startDriving(true);
        acceptDrivingFix(session, 70_000, 60_000, 1_700, 48, 5);
        var held = session.components.tripStatsTracker.snapshot();
        acceptDrivingFix(session, 73_000, 3_000, 1_800, 48, 5);
        acceptDrivingFix(session, 76_000, 3_000, 1_800 + Math.sqrt(75 * 75 - 38 * 38), 10, 5);

        var rejoined = session.components.tripStatsTracker.snapshot();
        assertEquals(held.movingDurationMs, rejoined.movingDurationMs);
        assertEquals(held.travelledDistanceMeters, rejoined.travelledDistanceMeters, 0);
    }

    @Test
    public void gradualReturnToRouteRetainsCorroboratedDetourTravel() {
        NavigationSession session = startDriving(true);
        double east = 1_705;
        acceptDrivingFix(session, 70_000, 60_000, east, 100, 5);
        var held = session.components.tripStatsTracker.snapshot();
        long time = 70_000;
        for (int north = 80; north >= 0; north -= 20) {
            time += 3_000;
            east += Math.sqrt(75 * 75 - 20 * 20);
            acceptDrivingFix(session, time, 3_000, east, north, 5);
        }
        for (int i = 1; i <= 3; i++) {
            acceptDrivingFix(session, time + i * 3_000L, 3_000, east + i * 75, 0, 5);
        }

        var after = session.components.tripStatsTracker.snapshot();
        assertEquals(24_000, after.movingDurationMs - held.movingDurationMs);
        assertEquals(600, after.travelledDistanceMeters - held.travelledDistanceMeters, 3);
    }

    @Test
    public void implausibleReturnDoesNotAddAConnectorAfterCorroboratedTravel() {
        NavigationSession session = startDriving(true);
        acceptDrivingFix(session, 70_000, 60_000, 1_705, 130, 13);
        var held = session.components.tripStatsTracker.snapshot();
        acceptDrivingFix(session, 73_000, 3_000, 1_780, 125, 13);
        acceptDrivingFix(session, 76_000, 3_000, 1_855, 120, 13);
        acceptDrivingFix(session, 79_000, 3_000, 1_930, 0, 13);
        acceptDrivingFix(session, 82_000, 3_000, 2_005, 0, 13);

        var after = session.components.tripStatsTracker.snapshot();
        assertEquals(225, after.travelledDistanceMeters - held.travelledDistanceMeters, 3);
    }

    @Test
    public void shortSparseGpsDriftAndReturnDoNotAddDistance() {
        NavigationSession session = assertSparseDriftRejected(0.1f);
        double distanceAfterCorrection = session.components.tripStatsTracker.snapshot().travelledDistanceMeters;
        acceptFix(session, 40_600, 10_000, 39.6, 0, 4, 1);
        assertEquals(10.2, session.components.tripStatsTracker.snapshot().travelledDistanceMeters
                - distanceAfterCorrection, 1);
    }

    @Test
    public void missingSpeedAccuracyRejectsDriftAndKeepsPlausibleWalkingDistance() {
        assertSparseDriftRejected(Float.NaN);

        NavigationSession session = startWalking(Float.NaN);
        double distanceBefore = session.components.tripStatsTracker.snapshot().travelledDistanceMeters;
        acceptFix(session, 20_200, 10_000, 19.2, 0, 4, 1, Float.NaN);
        acceptFix(session, 30_400, 10_000, 29.4, 0, 4, 1, Float.NaN);
        assertEquals(20.4, session.components.tripStatsTracker.snapshot().travelledDistanceMeters
                - distanceBefore, 1);
    }

    private static NavigationSession assertSparseDriftRejected(float speedAccuracy) {
        NavigationSession session = startWalking(speedAccuracy);
        var before = session.components.tripStatsTracker.snapshot();
        acceptFix(session, 20_200, 10_000, 19.2, 40, 15, 1, speedAccuracy);
        acceptFix(session, 30_400, 10_000, 29.4, 0, 4, 1, speedAccuracy);
        var after = session.components.tripStatsTracker.snapshot();
        assertEquals(before.travelledDistanceMeters, after.travelledDistanceMeters, 0);
        assertEquals(20_000, after.movingDurationMs - before.movingDurationMs);
        return session;
    }

    @Test
    public void movingAverageShowsCoverageWhenSparseSpeedIsUnconfirmed() {
        NavigationSession session = start(false);
        for (long time : new long[] {1_000, 4_000, 7_000, 10_000}) {
            acceptFix(session, time, 3_000, (time - 1_000) * 0.002, 0, 4, 2);
        }
        for (int i = 1; i <= 4; i++) {
            acceptFix(session, 10_000 + i * 10_200L, 10_000, 18 + i * 8.16, 0, 6, 0.8f, Float.NaN);
        }
        var after = session.components.tripStatsTracker.snapshot();
        assertEquals(46_000, after.movingDurationMs);
        assertEquals(6_000, after.movingAverageDurationMs());
        for (long readTime : new long[] {50_800, 55_800, 60_800}) {
            String details = NavigationTripStatsFormatter.formatDetails(TestNavigationTextResources.metric(), after, readTime);
            assertTrue(details, details.contains("Moving average: 7 km/h (partial, over 6 s)"));
        }
    }

    @Test
    public void sparseStopAndGoPreservesDistanceWithoutAssumingContinuousMovement() {
        for (boolean routed : new boolean[] {false, true}) {
            NavigationSession session = startDriving(routed);
            var before = session.components.tripStatsTracker.snapshot();
            // At 25 m/s on either side, 187.5 m is consistent with braking, waiting 45 s, and accelerating.
            acceptDrivingFix(session, 70_000, 60_000, 412.5, 0, 5);
            var after = session.components.tripStatsTracker.snapshot();
            assertEquals(10_000, after.movingDurationMs - before.movingDurationMs);
            assertEquals(before.stationaryDurationMs, after.stationaryDurationMs);
            assertEquals(187.5, after.travelledDistanceMeters - before.travelledDistanceMeters, 2);
            assertEquals(before.movingAverageDistanceMeters, after.movingAverageDistanceMeters, 0.001);
            assertEquals(before.movingAverageDurationMs(), after.movingAverageDurationMs());
        }
    }

    @Test
    public void missingEndpointSpeedAccuracyKeepsSparseMovingTimeConservative() {
        NavigationSession session = startDriving(true);
        assertAmbiguousMovingInterval(session, 412.5, 25, Float.NaN, 187.5);
    }

    @Test
    public void shorterStopBetweenSparseFixesLeavesMostOfTheIntervalUnclassified() {
        for (boolean routed : new boolean[] {false, true}) {
            // 26 seconds at road speed, seven braking, twenty waiting, and seven accelerating.
            assertAmbiguousMovingInterval(startDriving(routed), 1_050, 25, 0.25f, 825);
        }
    }

    @Test
    public void pullingAwaySlowlyAfterAStopDoesNotConfirmTheFullIntervalAsMoving() {
        NavigationSession session = start(true);
        float approachSpeed = 50 / 3.6f;
        for (long time : new long[] {4_000, 7_000, 10_000}) {
            acceptFix(session, time, 3_000, (time - 1_000) * approachSpeed / 1_000, 0, 5, approachSpeed);
        }
        // Four seconds at road speed, six braking, forty waiting, and ten pulling away at 3 m/s.
        assertAmbiguousMovingInterval(session, 237.2, 3, 0.25f, 112.2);
    }

    private static void assertAmbiguousMovingInterval(NavigationSession session, double eastMeters, float speed,
            float speedAccuracy, double expectedDistance) {
        var before = session.components.tripStatsTracker.snapshot();
        acceptFix(session, 70_000, 60_000, eastMeters, 0, 5, speed, speedAccuracy);
        var after = session.components.tripStatsTracker.snapshot();
        assertEquals(10_000, after.movingDurationMs - before.movingDurationMs);
        assertEquals(expectedDistance, after.travelledDistanceMeters - before.travelledDistanceMeters, 2);
        assertEquals(before.movingAverageDistanceMeters, after.movingAverageDistanceMeters, 0.001);
    }

    static NavigationSession startDriving(boolean routed) {
        NavigationSession session = start(routed);
        for (long time : new long[] {4_000, 7_000, 10_000}) {
            acceptDrivingFix(session, time, 3_000);
        }
        return session;
    }

    private static NavigationSession startWalking(float speedAccuracy) {
        NavigationSession session = start(false);
        for (long time : new long[] {1_000, 4_000, 7_000, 10_000}) {
            acceptFix(session, time, 3_000, (time - 1_000) / 1_000.0, 0, 4, 1, speedAccuracy);
        }
        return session;
    }
}
