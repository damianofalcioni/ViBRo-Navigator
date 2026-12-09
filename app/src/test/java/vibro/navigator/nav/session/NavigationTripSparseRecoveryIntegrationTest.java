package vibro.navigator.nav.session;

import org.junit.Test;

import vibro.navigator.nav.format.TestNavigationTextResources;
import vibro.navigator.nav.guidance.NavigationRouteDeviationHandler.PositionVerification;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationLocationUpdateResult;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class NavigationTripSparseRecoveryIntegrationTest {
    private static final long MINUTE_MS = 60_000L;
    private static final float CYCLING_SPEED_MPS = 4;
    private static final float MERGE_SPEED_MPS = 13;
    private static final float MERGE_COURSE = (float) (90 + Math.toDegrees(Math.atan2(5, 12)));

    @Test
    public void quickRejoinKeepsCorroboratedTravelAtTheRequestedOneSecondCadence() {
        var session = NavigationMovingEvidenceIntegrationTest.start(true);
        long time = rampCadence(session, 12_000, 12) + 12_000;
        double east = (time - 1_000) * .012;
        var beforeGap = session.components.tripStatsTracker.snapshot();
        var update = accept(session, time, 12_000, east, 36, MERGE_SPEED_MPS, 4, MERGE_COURSE);
        var held = session.components.tripStatsTracker.snapshot();
        assertEquals(beforeGap.travelledDistanceMeters, held.travelledDistanceMeters, 0);
        for (int i = 1; i <= 5; i++) {
            assertEquals(1_000, update.getSuggestedUpdateIntervalMs());
            update = accept(session, time + i * 1_000L, 1_000, east + i * 12, 36 - i * 5,
                    MERGE_SPEED_MPS, 4, MERGE_COURSE);
        }
        var rejoined = session.components.tripStatsTracker.snapshot();
        assertEquals(5_000, rejoined.movingDurationMs - held.movingDurationMs);
        assertEquals(5_000, rejoined.movingAverageDurationMs() - held.movingAverageDurationMs());
        assertEquals(65, rejoined.travelledDistanceMeters - held.travelledDistanceMeters, 1);
    }

    @Test
    public void aThreeSecondRejoinKeepsMeasuredTravel() {
        assertRapidRejoin(28, 125, 35, 35, 35);
    }

    @Test
    public void aRapidTurningRejoinKeepsMeasuredTravel() {
        assertRapidRejoin(42, 90, 20, 65, 65, 35);
    }

    @Test
    public void aGradualTurnAcrossRapidFixesKeepsMeasuredTravel() {
        assertRapidRejoin(42, 90, 20, 45, 70, 95);
    }

    private static void assertRapidRejoin(double initialNorth, float initialCourse, float... legAngles) {
        var session = NavigationMovingEvidenceIntegrationTest.start(true);
        long time = rampCadence(session, 12_000, 12) + 12_000;
        double east = (time - 1_000) * .012;
        double north = initialNorth;
        var update = accept(session, time, 12_000, east, north, 12, 4, initialCourse);
        var held = session.components.tripStatsTracker.snapshot();
        for (float angle : legAngles) {
            assertEquals(1_000, update.getSuggestedUpdateIntervalMs());
            double radians = Math.toRadians(angle);
            east += 12 * Math.cos(radians);
            north -= 12 * Math.sin(radians);
            time += 1_000;
            update = accept(session, time, 1_000, east, north, 12, 4, 90 + angle);
        }
        assertEquals(20_000, update.getSuggestedUpdateIntervalMs());
        var rejoined = session.components.tripStatsTracker.snapshot();
        long measuredMs = legAngles.length * 1_000L;
        assertEquals(measuredMs, rejoined.movingDurationMs - held.movingDurationMs);
        assertEquals(measuredMs, rejoined.movingAverageDurationMs() - held.movingAverageDurationMs());
        assertEquals(12 * legAngles.length, rejoined.travelledDistanceMeters - held.travelledDistanceMeters, 1);
    }

    @Test
    public void aRapidPositionCorrectionContraryToGpsCourseIsNotTravel() {
        var stats = new NavigationTripStatsTracker();
        stats.start(1_000);
        recordMergeFix(stats, 1_000, 0, PositionVerification.NONE);
        recordMergeFix(stats, 13_000, 0, PositionVerification.STARTED);
        var held = stats.snapshot();
        for (int i = 1; i <= 5; i++) {
            recordMergeFix(stats, 13_000 + i * 1_000L, i,
                    i == 5 ? PositionVerification.RETURNED_TO_ROUTE : PositionVerification.PENDING);
        }
        var returned = stats.snapshot();
        assertEquals(held.movingDurationMs, returned.movingDurationMs);
        assertEquals(held.travelledDistanceMeters, returned.travelledDistanceMeters, 0);
    }

    @Test
    public void steadyCyclingAtMinuteCadenceKeepsDistanceAndSupportedTime() {
        assertSteadyCycling(new double[12], 720_000, 720_000);
        assertSteadyCycling(new double[] {0, 9, -8, 12, -7, 11, -11, 6, -6, 9, -9, 0}, 470_000, 420_000);
        assertSteadyCycling(new double[] {0, 7, 11, -5, -10, -3, 5, 10, 4, -10, -6, 0}, 620_000, 600_000);
    }

    @Test
    public void aFollowingFixDoesNotConvertAShortfallIntoMovingTime() {
        var stats = new NavigationTripStatsTracker();
        stats.start(1_000);
        recordCyclingFix(stats, 1_000, 0);
        recordCyclingFix(stats, 61_000, 222);
        var shortfall = stats.snapshot();
        assertEquals(10_000, shortfall.movingDurationMs);
        assertEquals(222, shortfall.travelledDistanceMeters, 1);
        assertEquals(0, shortfall.movingAverageDurationMs());

        recordCyclingFix(stats, 121_000, 480);
        recordCyclingFix(stats, 181_000, 702);
        recordCyclingFix(stats, 241_000, 924);
        var after = stats.snapshot();
        assertEquals(90_000, after.movingDurationMs);
        assertEquals(60_000, after.movingAverageDurationMs());
        assertEquals(258, after.movingAverageDistanceMeters, 1);
        assertEquals(924, after.travelledDistanceMeters, 2);
    }

    @Test
    public void neighboringFasterTravelDoesNotHideTrafficLightStops() {
        var session = NavigationMovingEvidenceIntegrationTest.start(true);
        long time = rampCadence(session, MINUTE_MS, CYCLING_SPEED_MPS);
        double east = (time - 1_000) * .004;
        var before = session.components.tripStatsTracker.snapshot();
        for (int i = 0; i < 12; i++) {
            // Both fixes report 4 m/s. Every other minute includes a 20-second stop.
            east += i % 2 == 0 ? 256.5 : 223.4;
            time += MINUTE_MS;
            assertEquals(MINUTE_MS, accept(session, time, MINUTE_MS, east, 0, CYCLING_SPEED_MPS, 12, 90)
                    .getSuggestedUpdateIntervalMs());
        }
        var after = session.components.tripStatsTracker.snapshot();
        assertEquals(420_000, after.movingDurationMs - before.movingDurationMs);
        assertEquals(360_000, after.movingAverageDurationMs() - before.movingAverageDurationMs());
        assertEquals(before.stationaryDurationMs, after.stationaryDurationMs);
        assertEquals(2_879.4, after.travelledDistanceMeters - before.travelledDistanceMeters, 4);
    }

    private static void assertSteadyCycling(double[] offsets, long movingMs, long coveredMs) {
        var session = NavigationMovingEvidenceIntegrationTest.start(true);
        long time = rampCadence(session, MINUTE_MS, CYCLING_SPEED_MPS);
        var before = session.components.tripStatsTracker.snapshot();
        for (double offset : offsets) {
            time += MINUTE_MS;
            double east = (time - 1_000) * (CYCLING_SPEED_MPS / 1_000.0);
            assertEquals(MINUTE_MS, accept(session, time, MINUTE_MS, east + offset, 0, CYCLING_SPEED_MPS, 12, 90)
                    .getSuggestedUpdateIntervalMs());
        }
        var after = session.components.tripStatsTracker.snapshot();
        assertEquals(movingMs, after.movingDurationMs - before.movingDurationMs);
        assertEquals(coveredMs, after.movingAverageDurationMs() - before.movingAverageDurationMs());
        assertEquals(2_880, after.travelledDistanceMeters - before.travelledDistanceMeters, 4);
    }

    private static long rampCadence(NavigationSession session, long targetInterval, float speed) {
        long time = 1_000;
        long interval = 3_000;
        while (interval < targetInterval && time < 300_000) {
            time += interval;
            interval = accept(session, time, interval, (time - 1_000) * (speed / 1_000.0), 0,
                    speed, speed == CYCLING_SPEED_MPS ? 12 : 4, 90).getSuggestedUpdateIntervalMs();
        }
        assertEquals(targetInterval, interval);
        return time;
    }

    private static void recordMergeFix(NavigationTripStatsTracker stats, long time, int step,
            PositionVerification verification) {
        var location = fix(time, step * 12, 36 - step * 5, MERGE_SPEED_MPS, 4, 15);
        stats.recordAcceptedLocation(location, time, MERGE_SPEED_MPS, false, false, -1, true,
                1_000, verification, Float.NaN);
    }

    private static void recordCyclingFix(NavigationTripStatsTracker stats, long time, double east) {
        var location = fix(time, east, 0, CYCLING_SPEED_MPS, 12, 90);
        stats.recordAcceptedLocation(location, time, CYCLING_SPEED_MPS, false, false, -1, true, MINUTE_MS);
    }

    private static NavigationLocationUpdateResult accept(NavigationSession session, long time, long interval,
            double east, double north, float speed, float accuracy, float course) {
        var update = NavigationSessionResourceAdapter.onRawLocationChanged(session, TestNavigationTextResources.metric(),
                fix(time, east, north, speed, accuracy, course), time, interval);
        assertFalse(update.isDropped());
        assertFalse(update.shouldRecalculateRoute());
        return update;
    }

    private static NavigationLocation fix(long time, double east, double north, float speed, float accuracy, float course) {
        var location = new NavigationLocation("gps");
        location.setTime(time, time);
        location.setLongitude(east / 111_320.0);
        location.setLatitude(north / 111_320.0);
        location.setAccuracy(accuracy);
        location.setSpeed(speed);
        location.setSpeedAccuracyMetersPerSecond(.2f);
        location.setBearing(course);
        location.setBearingAccuracyDegrees(3);
        return location;
    }
}
