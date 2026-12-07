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
            assertEquals(after.movingDurationMs, after.movingAverageDurationMs(90_040));
        }
    }

    private static void acceptDrivingFix(NavigationSession session, long time, long interval) {
        acceptDrivingFix(session, time, interval, (time - 1_000) * 0.025, 0, 13);
    }

    private static NavigationLocationUpdateResult acceptDrivingFix(NavigationSession session, long time, long interval,
            double eastMeters, double northMeters, float accuracyMeters) {
        return acceptFix(session, time, interval, eastMeters, northMeters, accuracyMeters, 25);
    }

    private static NavigationLocationUpdateResult acceptFix(NavigationSession session, long time, long interval,
            double eastMeters, double northMeters, float accuracyMeters, float speed) {
        NavigationLocation location = new NavigationLocation("gps");
        location.setTime(time, time);
        location.setLongitude(eastMeters / 111_320.0);
        location.setLatitude(northMeters / 111_320.0);
        location.setAccuracy(accuracyMeters);
        location.setSpeed(speed);
        location.setSpeedAccuracyMetersPerSecond(speed < 2 ? 0.1f : 0.25f);
        var result = NavigationSessionResourceAdapter.onRawLocationChanged(session, TestNavigationTextResources.metric(),
                location, time, interval);
        assertFalse(result.isDropped());
        return result;
    }

    @Test
    public void sparseOffRouteFixAndReturnDoNotConnectTripDistance() {
        NavigationSession session = startDriving(true);
        var before = session.components.tripStatsTracker.snapshot();
        var offRoute = acceptDrivingFix(session, 70_000, 60_000, 1_725, 60, 13);
        assertEquals(3_000, offRoute.getSuggestedUpdateIntervalMs());
        var held = session.components.tripStatsTracker.snapshot();
        assertEquals(before.movingDurationMs + 10_000, held.movingDurationMs(73_000));
        assertEquals(before.travelledDistanceMeters, held.travelledDistanceMeters, 0);

        acceptDrivingFix(session, 73_000, 3_000, 1_800, 60, 13);
        acceptDrivingFix(session, 76_000, 3_000, 1_875, 0, 5);
        acceptDrivingFix(session, 79_000, 3_000, 1_950, 0, 5);
        var recovered = session.components.tripStatsTracker.snapshot();
        assertEquals(held.travelledDistanceMeters, recovered.travelledDistanceMeters, 0);
        assertEquals(held.movingDurationMs, recovered.movingDurationMs);

        acceptDrivingFix(session, 82_000, 3_000, 2_025, 0, 5);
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
    public void shortSparseGpsDriftAndReturnDoNotAddDistance() {
        NavigationSession session = start(false);
        for (long time : new long[] {1_000, 4_000, 7_000, 10_000}) {
            acceptFix(session, time, 3_000, (time - 1_000) / 1_000.0, 0, 4, 1);
        }
        var before = session.components.tripStatsTracker.snapshot();
        acceptFix(session, 20_200, 10_000, 19.2, 30, 15, 1);
        acceptFix(session, 30_400, 10_000, 29.4, 0, 4, 1);
        var after = session.components.tripStatsTracker.snapshot();
        assertEquals(before.travelledDistanceMeters, after.travelledDistanceMeters, 0);
        assertEquals(20_000, after.movingDurationMs - before.movingDurationMs);

        acceptFix(session, 40_600, 10_000, 39.6, 0, 4, 1);
        assertEquals(10.2, session.components.tripStatsTracker.snapshot().travelledDistanceMeters
                - after.travelledDistanceMeters, 1);
    }

    @Test
    public void movingAverageShowsCoverageWhenSlowProgressFallsWithinGpsUncertainty() {
        NavigationSession session = start(false);
        for (long time : new long[] {1_000, 4_000, 7_000, 10_000}) {
            acceptFix(session, time, 3_000, (time - 1_000) * 0.002, 0, 4, 2);
        }
        for (int i = 1; i <= 4; i++) {
            acceptFix(session, 10_000 + i * 10_200L, 10_000, 18 + i * 8.16, 0, 6, 0.8f);
        }
        var after = session.components.tripStatsTracker.snapshot();
        assertEquals(46_000, after.movingDurationMs);
        assertEquals(6_000, after.movingAverageDurationMs(50_800));
        String details = NavigationTripStatsFormatter.formatDetails(TestNavigationTextResources.metric(), after, 50_800);
        assertTrue(details.contains("Moving average: 7 km/h (partial, over 6 s)"));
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
            assertEquals(before.movingAverageDurationMs(10_000), after.movingAverageDurationMs(70_000));
        }
    }

    private static NavigationSession startDriving(boolean routed) {
        NavigationSession session = start(routed);
        for (long time : new long[] {4_000, 7_000, 10_000}) {
            acceptDrivingFix(session, time, 3_000);
        }
        return session;
    }
}
