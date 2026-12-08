package vibro.navigator.nav.session;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static vibro.navigator.nav.session.NavigationMovingEvidenceIntegrationTest.start;
import static vibro.navigator.nav.session.NavigationSparseTripStatsIntegrationTest.acceptFix;

public class NavigationSparseTravelRegressionTest {
    @Test
    public void walkingAverageUsesBothSidesOfAlongTrackScatter() {
        assertWalkingAverageUsesBothSidesOfScatter(false);
    }

    @Test
    public void aPromptFixCanCorroborateThePrecedingSparseWalkingInterval() {
        assertWalkingAverageUsesBothSidesOfScatter(true);
    }

    @Test
    public void delayedWalkingPairsSettleTheirFullMeasuredSpan() {
        double promptDistance = walkingDistanceWithDeliveryDelay(0);
        assertEquals(113.12, promptDistance, 2);
        assertEquals(promptDistance, walkingDistanceWithDeliveryDelay(2_500), 0.001);
    }

    private static double walkingDistanceWithDeliveryDelay(long delayMs) {
        NavigationSession session = start(false);
        for (long time = 1_000; time <= 22_000; time += 3_000) {
            acceptFix(session, time, time + delayMs, 3_000, (time - 1_000) * .0014, 0, 6, 1.4f, .15f);
        }
        var before = session.components.tripStatsTracker.snapshot();
        for (long time = 32_100; time <= 102_800; time += 10_100) {
            acceptFix(session, time, time + delayMs, 10_000, (time - 1_000) * .0014, 0, 6, 1.4f, .15f);
        }
        var after = session.components.tripStatsTracker.snapshot();
        assertEquals(80_800, after.movingDurationMs - before.movingDurationMs);
        assertEquals(80_800, after.movingAverageDurationMs() - before.movingAverageDurationMs());
        return after.travelledDistanceMeters - before.travelledDistanceMeters;
    }

    @Test
    public void recentSpeedlessFixesCorroborateAnIncreaseInWalkingPace() {
        NavigationSession session = start(false);
        for (long time = 1_000; time <= 175_000; time += 3_000) {
            acceptFix(session, time, 3_000, (time - 1_000) * .0007, 0, 3, Float.NaN);
        }
        var before = session.components.tripStatsTracker.snapshot();
        for (int i = 1; i <= 12; i++) {
            acceptFix(session, 175_000 + i * 10_100L, 10_000, 121.8 + i * 14.14, 0, 3, Float.NaN);
        }
        var after = session.components.tripStatsTracker.snapshot();
        assertEquals(169.68, after.travelledDistanceMeters - before.travelledDistanceMeters, 1);
    }

    private static void assertWalkingAverageUsesBothSidesOfScatter(boolean promptFollowUp) {
        NavigationSession session = start(false);
        for (long time = 1_000; time <= 22_000; time += 3_000) {
            acceptFix(session, time, 3_000, (time - 1_000) * 0.0014, 0, 7, 1.4f);
        }
        var before = session.components.tripStatsTracker.snapshot();
        long time = 22_000;
        for (int i = 1; i <= 8; i++) {
            double offset = i % 2 == 0 ? 0 : -3.5;
            time += offset == 0 && promptFollowUp ? 10_000 : 10_100;
            acceptFix(session, time, 10_000, (time - 1_000) * 0.0014 + offset, 0, 7, 1.4f);
        }
        long durationMs = time - 22_000;
        var after = session.components.tripStatsTracker.snapshot();
        assertEquals(durationMs, after.movingDurationMs - before.movingDurationMs);
        assertEquals(durationMs, after.movingAverageDurationMs() - before.movingAverageDurationMs());
        assertEquals(durationMs * 0.0014, after.travelledDistanceMeters - before.travelledDistanceMeters, 2);
    }

    @Test
    public void speedlessWalkingRejectsPositionShiftAndCorrection() {
        assertEquals(28.56, speedlessWalkingDistance(0), 2);
        assertEquals(0, speedlessWalkingDistance(25), 0);
        assertEquals(0, speedlessWalkingDistance(30), 0);
    }

    private static double speedlessWalkingDistance(double offset) {
        NavigationSession session = start(false);
        for (long time = 1_000; time <= 91_000; time += 3_000) {
            acceptFix(session, time, 3_000, (time - 1_000) * 0.0014, 0, 5, Float.NaN);
        }
        var before = session.components.tripStatsTracker.snapshot();
        acceptFix(session, 101_200, 10_000, 140.28, offset, offset == 0 ? 5 : 16, Float.NaN);
        acceptFix(session, 111_400, 10_000, 154.56, 0, 5, Float.NaN);
        return session.components.tripStatsTracker.snapshot().travelledDistanceMeters - before.travelledDistanceMeters;
    }

    @Test
    public void largerAccuracyRadiiCannotTurnAStopIntoContinuousMovement() {
        NavigationSession session = start(true);
        long time = 1_000;
        long interval = 3_000;
        while (interval < 20_000 && time < 120_000) {
            time += interval;
            interval = acceptFix(session, time, interval, (time - 1_000) * 0.005, 0, 18, 5)
                    .getSuggestedUpdateIntervalMs();
        }
        assertEquals(20_000, interval);
        var before = session.components.tripStatsTracker.snapshot();
        // Two seconds braking, eight waiting, three accelerating and seven at 5 m/s.
        acceptFix(session, time + interval, interval, (time - 1_000) * 0.005 + 47.5, 0, 18, 5);
        var after = session.components.tripStatsTracker.snapshot();
        assertEquals(10_000, after.movingDurationMs - before.movingDurationMs);
        assertEquals(47.5, after.travelledDistanceMeters - before.travelledDistanceMeters, 3);
        assertEquals(before.movingAverageDurationMs(), after.movingAverageDurationMs());
    }
}
