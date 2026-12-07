package vibro.navigator.nav.session;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static vibro.navigator.nav.session.NavigationSparseTripStatsIntegrationTest.acceptDrivingFix;
import static vibro.navigator.nav.session.NavigationSparseTripStatsIntegrationTest.acceptFix;
import static vibro.navigator.nav.session.NavigationSparseTripStatsIntegrationTest.startDriving;

public class NavigationTripContinuityIntegrationTest {
    @Test
    public void twoPlausibleLegsAroundARightAngleCanCorroborateARejoin() {
        NavigationSession session = startDriving(true);
        acceptFix(session, 70_000, 60_000, 1_725, 27, 4, 8);
        var held = session.components.tripStatsTracker.snapshot();
        acceptFix(session, 73_000, 3_000, 1_749, 27, 4, 8);
        acceptFix(session, 76_000, 3_000, 1_749, 3, 4, 8);

        var rejoined = session.components.tripStatsTracker.snapshot();
        assertEquals(6_000, rejoined.movingDurationMs - held.movingDurationMs);
        assertEquals(48, rejoined.travelledDistanceMeters - held.travelledDistanceMeters, 1);
    }

    @Test
    public void aCorrectionThatDoublesBackCannotCorroborateARejoin() {
        NavigationSession session = startDriving(true);
        acceptFix(session, 70_000, 60_000, 1_725, 14, 4, 8);
        var held = session.components.tripStatsTracker.snapshot();
        acceptFix(session, 73_000, 3_000, 1_725, 38, 4, 8);
        acceptFix(session, 76_000, 3_000, 1_725, 11, 4, 8);

        var rejoined = session.components.tripStatsTracker.snapshot();
        assertEquals(held.movingDurationMs, rejoined.movingDurationMs);
        assertEquals(held.travelledDistanceMeters, rejoined.travelledDistanceMeters, 0);
    }

    @Test
    public void corroboratedDetourIsCreditedBeforeRejoinAndSurvivesVerificationRestart() {
        NavigationSession session = startDriving(true);
        double east = 1_725;
        acceptDrivingFix(session, 70_000, 60_000, east, 140, 5);
        var initial = session.components.tripStatsTracker.snapshot();
        for (int i = 1; i <= 4; i++) {
            east += Math.sqrt(75 * 75 - 9 * 9);
            acceptDrivingFix(session, 70_000 + i * 3_000L, 3_000, east, 140 - i * 9, 5);
        }
        var beforeGap = session.components.tripStatsTracker.snapshot();
        assertEquals(12_000, beforeGap.movingDurationMs - initial.movingDurationMs);
        assertEquals(300, beforeGap.travelledDistanceMeters - initial.travelledDistanceMeters, 2);
        assertEquals(beforeGap.movingDurationMs + 3_000, beforeGap.movingDurationMs(85_000));

        east += Math.sqrt(300 * 300 - 36 * 36);
        acceptDrivingFix(session, 94_000, 3_000, east, 68, 5);
        var restarted = session.components.tripStatsTracker.snapshot();
        assertEquals(beforeGap.movingDurationMs + 10_000, restarted.movingDurationMs);
        assertEquals(beforeGap.travelledDistanceMeters, restarted.travelledDistanceMeters, 0);

        acceptDrivingFix(session, 97_000, 3_000, east + 74.4, 59, 5);
        acceptDrivingFix(session, 100_000, 3_000, east + 148.8, 50, 5);
        var recovered = session.components.tripStatsTracker.snapshot();
        assertEquals(restarted.movingDurationMs + 6_000, recovered.movingDurationMs);
        assertEquals(150, recovered.travelledDistanceMeters - restarted.travelledDistanceMeters, 1);
    }

    @Test
    public void delayedScheduledFixesUseMeasuredTimeForTripTotalsAndMovingAverage() {
        NavigationSession session = startDriving(true);
        var before = session.components.tripStatsTracker.snapshot();
        acceptFix(session, 22_000, 25_000, 12_000, 525, 0, 5, 25, 0.25f);
        var delayed = session.components.tripStatsTracker.snapshot();
        assertEquals(12_000, delayed.movingDurationMs - before.movingDurationMs);
        assertEquals(12_000, delayed.movingAverageDurationMs() - before.movingAverageDurationMs());
        assertEquals(300, delayed.movingAverageDistanceMeters - before.movingAverageDistanceMeters, 1);

        acceptDrivingFix(session, 28_000, 3_000, 675, 0, 5);
        var next = session.components.tripStatsTracker.snapshot();
        assertEquals(6_000, next.movingDurationMs - delayed.movingDurationMs);
        assertEquals(6_000, next.movingAverageDurationMs() - delayed.movingAverageDurationMs());
    }
}
