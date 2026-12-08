package vibro.navigator.nav.session;

import org.junit.Test;

import java.util.List;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.format.TestNavigationTextResources;
import vibro.navigator.nav.route.GeoJsonRoute;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static vibro.navigator.nav.session.NavigationSparseTripStatsIntegrationTest.acceptDrivingFix;
import static vibro.navigator.nav.session.NavigationSparseTripStatsIntegrationTest.acceptFix;
import static vibro.navigator.nav.session.NavigationSparseTripStatsIntegrationTest.startDriving;

public class NavigationTripContinuityIntegrationTest {
    @Test
    public void aGeometricallyCorroboratedRejoinCanLackSpeedAccuracy() {
        NavigationSession session = startDriving(true);
        acceptFix(session, 70_000, 60_000, 1_725, 45, 4, 25);
        var held = session.components.tripStatsTracker.snapshot();
        double middleEast = 1_725 + Math.sqrt(75 * 75 - 17 * 17);
        acceptFix(session, 73_000, 3_000, middleEast, 28, 4, 25);
        double returnEast = middleEast + Math.sqrt(75 * 75 - 20 * 20);
        acceptFix(session, 76_000, 76_000, 3_000, returnEast, 8, 4, 25, Float.NaN);

        var rejoined = session.components.tripStatsTracker.snapshot();
        assertEquals(6_000, rejoined.movingDurationMs - held.movingDurationMs);
        assertEquals(150, rejoined.travelledDistanceMeters - held.travelledDistanceMeters, 1);
    }

    @Test
    public void rejoiningAtAStopPreservesTheEarlierDetourLeg() {
        NavigationSession session = startDriving(true);
        acceptFix(session, 70_000, 60_000, 1_725, 35, 4, 12);
        var held = session.components.tripStatsTracker.snapshot();
        double middleEast = 1_725 + Math.sqrt(36 * 36 - 6 * 6);
        acceptFix(session, 73_000, 3_000, middleEast, 29, 4, 12);
        acceptFix(session, 76_000, 3_000, middleEast, 10, 4, 0);

        var rejoined = session.components.tripStatsTracker.snapshot();
        assertEquals(6_000, rejoined.movingDurationMs - held.movingDurationMs);
        assertEquals(36, rejoined.travelledDistanceMeters - held.travelledDistanceMeters, 1);
    }

    @Test
    public void brakingAtARejoinPreservesConfirmedDetourTravel() {
        NavigationSession session = startDriving(true);
        acceptFix(session, 70_000, 60_000, 1_725, 35, 4, 12);
        var held = session.components.tripStatsTracker.snapshot();
        double middleEast = 1_725 + Math.sqrt(36 * 36 - 6 * 6);
        acceptFix(session, 73_000, 3_000, middleEast, 29, 4, 12);
        acceptFix(session, 76_000, 3_000, middleEast, 10, 4, 5);

        var rejoined = session.components.tripStatsTracker.snapshot();
        assertEquals(6_000, rejoined.movingDurationMs - held.movingDurationMs);
        assertEquals(55, rejoined.travelledDistanceMeters - held.travelledDistanceMeters, 1);
    }

    @Test
    public void confirmedDepartureKeepsTripTravelThroughImmediateReroute() {
        NavigationSession session = startDriving(true);
        var held = acceptFix(session, 22_000, 12_000, 350, 84, 4, 12);
        assertEquals(1_000, held.getSuggestedUpdateIntervalMs());
        var before = session.components.tripStatsTracker.snapshot();
        var confirmation = acceptFix(session, 23_000, 1_000, 350, 96, 4, 12);
        assertTrue(confirmation.shouldRecalculateRoute());

        var request = session.prepareRouteRequest(true, 23_000, null, confirmation.getRecalculationReason());
        assertNotNull(request);
        var route = new GeoJsonRoute(List.of(request.start, new LatLon(0.01, 350 / 111_320.0),
                new LatLon(0, 0.1)), List.of(), 900, 12_000);
        NavigationSessionResourceAdapter.applyRouteResult(session, TestNavigationTextResources.metric(),
                request, route, 23_000, 23_000);
        acceptFix(session, 24_000, 1_000, 350, 108, 4, 12);

        var after = session.components.tripStatsTracker.snapshot();
        assertEquals(2_000, after.movingDurationMs - before.movingDurationMs);
        assertEquals(24, after.travelledDistanceMeters - before.travelledDistanceMeters, 1);
    }

    @Test
    public void aTwelveSecondOffRouteCorrectionCannotAddTripDistance() {
        NavigationSession session = NavigationMovingEvidenceIntegrationTest.start(true);
        long time = 1_000;
        long interval = 3_000;
        double east = 0;
        while (interval < 12_000 && time < 120_000) {
            time += interval;
            east += interval * 0.004;
            interval = acceptFix(session, time, interval, east, 0, 5, 4).getSuggestedUpdateIntervalMs();
        }
        assertEquals(12_000, interval);
        var before = session.components.tripStatsTracker.snapshot();
        var offRoute = acceptFix(session, time + interval, interval, east + 48, 30, 12, 4);
        assertEquals(1_000, offRoute.getSuggestedUpdateIntervalMs());
        acceptFix(session, time + interval + 1_000, 1_000, east + 52, 0, 5, 4);

        var corrected = session.components.tripStatsTracker.snapshot();
        assertEquals(10_000, corrected.movingDurationMs - before.movingDurationMs);
        assertEquals(before.travelledDistanceMeters, corrected.travelledDistanceMeters, 0);
    }

    @Test
    public void timeOnlyPrefixDoesNotEraseDistanceBetweenQueuedFreshFixes() {
        NavigationSession session = startDriving(true);
        var before = session.components.tripStatsTracker.snapshot();
        for (long step = 3_000; step <= 15_000; step += 3_000) {
            long measuredAt = 10_000 + step;
            long receivedAt = Math.max(measuredAt, 20_500);
            acceptFix(session, measuredAt, receivedAt, 3_000, 225 + step * 0.025, 0, 5, 25, 0.25f);
        }

        var after = session.components.tripStatsTracker.snapshot();
        assertEquals(15_000, after.movingDurationMs - before.movingDurationMs);
        assertEquals(300, after.travelledDistanceMeters - before.travelledDistanceMeters, 1);
    }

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
        for (float speedAccuracy : new float[] {0.25f, Float.NaN}) {
            NavigationSession session = startDriving(true);
            acceptFix(session, 70_000, 60_000, 1_725, 14, 4, 8);
            var held = session.components.tripStatsTracker.snapshot();
            acceptFix(session, 73_000, 3_000, 1_725, 38, 4, 8);
            acceptFix(session, 76_000, 76_000, 3_000, 1_725, 11, 4, 8, speedAccuracy);

            var rejoined = session.components.tripStatsTracker.snapshot();
            assertEquals(held.movingDurationMs, rejoined.movingDurationMs);
            assertEquals(held.travelledDistanceMeters, rejoined.travelledDistanceMeters, 0);
        }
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
