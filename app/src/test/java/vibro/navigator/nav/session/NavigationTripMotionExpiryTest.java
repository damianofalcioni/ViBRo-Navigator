package vibro.navigator.nav.session;

import org.junit.Test;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.model.NavTripStatus;
import static org.junit.Assert.*;
import static vibro.navigator.nav.location.NavigationLocationProviders.GPS_PROVIDER;

public class NavigationTripMotionExpiryTest {
    private final NavigationTripStatsTracker tracker = new NavigationTripStatsTracker();

    @Test
    public void expiredAndFutureSpeedReadingsCannotSetTheTripMaximum() {
        tracker.start(1_000);
        accept(1_000, 1_000, 0, false);
        NavigationLocation delayed = new NavigationLocation(GPS_PROVIDER);
        delayed.setTime(4_000, 4_000);
        tracker.recordAcceptedLocation(delayed, 15_000, 20, false, false, -1, true);
        assertEquals(1f, tracker.snapshot().maxSpeedMps, 0);
        delayed.setTime(18_000, 18_000);
        tracker.recordAcceptedLocation(delayed, 17_000, 30, false, false, -1, true);
        assertEquals(1f, tracker.snapshot().maxSpeedMps, 0);
        delayed.setTime(20_000, 20_000);
        tracker.recordAcceptedLocation(delayed, 20_000, 2, false, false, -1, true);
        assertEquals(2f, tracker.snapshot().maxSpeedMps, 0);
    }

    @Test
    public void theFreshnessBoundaryStillAllowsAUsableMaximumSpeed() {
        tracker.start(1_000);
        NavigationLocation location = new NavigationLocation(GPS_PROVIDER);
        location.setTime(1_000, 1_000);
        tracker.recordAcceptedLocation(location, 11_000, 2, false, false, -1, true);
        assertEquals(2f, tracker.snapshot().maxSpeedMps, 0);
        tracker.recordAcceptedLocation(location, 11_001, 20, false, false, -1, true);
        assertEquals(2f, tracker.snapshot().maxSpeedMps, 0);
    }

    @Test
    public void unknownMotionSettlesTheSupportedPrefixAndCannotReopenIt() {
        tracker.start(1_000);
        accept(1_000, 1_000, 0, false);
        assertEquals(10_000, tracker.snapshot().movingDurationMs(12_000));
        NavigationLocation uncertain = new NavigationLocation(GPS_PROVIDER);
        uncertain.setTime(12_000, 12_000);
        tracker.recordAcceptedLocation(uncertain, 12_000, 0, false, false, -1, false);
        assertEquals(10_000, tracker.snapshot().movingDurationMs(31_000));
        accept(31_000, 31_000, 30, false);
        assertEquals(10_000, tracker.snapshot().movingDurationMs);
        assertEquals(0d, tracker.snapshot().travelledDistanceMeters, 0d);
    }

    @Test
    public void reacquisitionRetainsSupportedStationaryTimeWithoutConnectingDistance() {
        tracker.start(1_000);
        accept(1_000, 1_000, 0, true);
        assertEquals(10_000, tracker.snapshot().stationaryDurationMs(61_000));
        NavigationLocation relocated = new NavigationLocation(GPS_PROVIDER);
        relocated.setTime(61_000, 61_000);
        relocated.setLatitude(0.01);
        tracker.recordAcceptedLocation(relocated, 61_000, 1, false, true, -1, true);
        assertEquals(10_000, tracker.snapshot().stationaryDurationMs);
        assertEquals(0, tracker.snapshot().movingDurationMs);
        assertEquals(0d, tracker.snapshot().travelledDistanceMeters, 0d);
    }

    @Test
    public void staleFixStillClosesTheEarlierSupportedStationaryPrefix() {
        tracker.start(1_000);
        accept(1_000, 1_000, 0, true);
        accept(2_000, 15_000, 0, false);
        assertEquals(10_000, tracker.snapshot().stationaryDurationMs);
        assertEquals(0, tracker.snapshot().movingDurationMs(31_000));
    }

    @Test
    public void aStopAfterSilenceCannotRelabelTheEarlierSupportedMovingPrefix() {
        tracker.start(1_000);
        accept(1_000, 1_000, 0, false);
        tracker.recordAcceptedLocation(fix(GPS_PROVIDER, 31_000, 0), 31_000, 0f, true, false, -1, true, 30_000);
        assertEquals(10_000, tracker.snapshot().movingDurationMs);
        assertEquals(0, tracker.snapshot().stationaryDurationMs);
        assertEquals(10_000, tracker.snapshot().stationaryDurationMs(61_000));
    }

    @Test
    public void providerOffsetsCannotBecomeDistanceWhileMeasuredMotionRemainsUsable() {
        tracker.start(1_000);
        accept(1_000, 1_000, 0, false);
        NavigationLocation fix = new NavigationLocation("network");
        fix.setTime(4_000, 4_000);
        fix.setLatitude(100 / 111_320.0);
        tracker.recordAcceptedLocation(fix, 4_000, 1, false, false, -1, true);
        assertEquals(3_000, tracker.snapshot().movingDurationMs);
        assertEquals(0d, tracker.snapshot().travelledDistanceMeters, 0d);
    }

    @Test
    public void aDelayedStopBoundsTheEarlierMotionAtTheMeasuredStop() {
        tracker.start(1_000);
        accept(1_000, 1_000, 0, false);
        tracker.recordAcceptedLocation(fix(GPS_PROVIDER, 10_000, 1), 13_000, 0f, true, false, -1, true, 12_000);
        accept(16_000, 16_000, 1, true);

        var stats = tracker.snapshot();
        assertEquals(9_000, stats.movingDurationMs);
        assertEquals(6_000, stats.stationaryDurationMs);
    }

    @Test
    public void callbackDelayDoesNotShortenMotionBeforeAnUnknownFix() {
        for (boolean stationary : new boolean[] {false, true}) {
            tracker.start(1_000);
            accept(4_000, 6_500, 0, stationary);
            tracker.recordAcceptedLocation(fix(GPS_PROVIDER, 7_000, 1), 9_500, 0, false, false, -1, false);

            var status = tracker.snapshot();
            assertEquals(stationary ? 3_000 : 0, status.stationaryDurationMs);
            assertEquals(stationary ? 0 : 3_000, status.movingDurationMs);
            assertEquals(0, status.movingAverageDurationMs());
        }
    }

    @Test
    public void liveMovingTimeDoesNotDropWhenTheNextMovingFixArrivesLate() {
        tracker.start(1_000);
        accept(1_000, 1_000, 0, false);
        accept(4_000, 4_000, 3, false);
        long before = tracker.snapshot().movingDurationMs(9_500);

        accept(7_000, 9_500, 6, false);
        var after = tracker.snapshot();
        assertEquals(6_000, after.movingDurationMs);
        assertEquals(before, after.movingDurationMs(9_500));
    }

    @Test
    public void reacquisitionPreservesMovingTimeWithoutExpandingMovingAverageCoverage() {
        tracker.start(1_000);
        accept(1_000, 1_000, 0, false);
        accept(4_000, 4_000, 3, false);
        var before = tracker.snapshot();
        tracker.recordAcceptedLocation(fix(GPS_PROVIDER, 25_000, 24), 25_000, 1, false, true, -1, false);
        var after = tracker.snapshot();
        assertEquals(10_000, after.movingDurationMs - before.movingDurationMs);
        assertEquals(before.movingAverageDurationMs(), after.movingAverageDurationMs());
        assertEquals(before.movingAverageDistanceMeters, after.movingAverageDistanceMeters, 0);
    }

    @Test
    public void silentIntervalExpiresInLiveAndClosedMovingTotalsWithoutAnUnknownCallback() {
        tracker.start(1_000);
        accept(1_000, 1_000, 0, false);
        NavTripStatus status = tracker.snapshot();
        assertEquals(10_000, status.movingDurationMs(31_000));
        assertEquals(30_000, status.elapsedDurationMs(31_000));
        accept(61_000, 61_000, 60, false);
        assertEquals(10_000, tracker.snapshot().movingDurationMs);
        assertEquals(0d, tracker.snapshot().travelledDistanceMeters, 0d);
        accept(64_000, 64_000, 63, false);
        assertEquals(13_000, tracker.snapshot().movingDurationMs);
        assertTrue(tracker.snapshot().travelledDistanceMeters < 3.1);
    }

    @Test
    public void observationAgeReducesTheRemainingLiveStationaryWindow() {
        tracker.start(1_000);
        accept(1_000, 5_000, 0, true);
        assertEquals(4_000, tracker.snapshot().stationaryDurationMs(5_000));
        assertEquals(10_000, tracker.snapshot().stationaryDurationMs(31_000));
        accept(31_000, 31_000, 0, true);
        assertEquals(10_000, tracker.snapshot().stationaryDurationMs);
    }

    @Test
    public void staleAndFutureObservationsCannotOpenOrBridgeKnownIntervals() {
        tracker.start(1_000);
        accept(1_000, 12_000, 0, false);
        assertEquals(0, tracker.snapshot().movingDurationMs(15_000));
        accept(20_000, 19_000, 10, false);
        assertEquals(0, tracker.snapshot().movingDurationMs(20_000));
        accept(22_000, 22_000, 20, false);
        assertEquals(0d, tracker.snapshot().travelledDistanceMeters, 0d);
    }

    @Test
    public void timelyScheduledStationaryFixesCloseTheFullIntervalWithoutAddingDistance() {
        tracker.start(1_000);
        accept(1_000, 1_000, 0, true);
        tracker.recordAcceptedLocation(fix(GPS_PROVIDER, 13_000, 1), 13_000, 0f, true, false, -1, true, 12_000);
        assertEquals(12_000, tracker.snapshot().stationaryDurationMs);
        assertEquals(0d, tracker.snapshot().travelledDistanceMeters, 0d);
    }

    @Test
    public void lateMeasurementOrDeliveryDoesNotCloseTheScheduledInterval() {
        tracker.start(1_000);
        accept(1_000, 1_000, 0, false);
        assertUnconfirmedGap(fix(GPS_PROVIDER, 61_000, 60), 67_000, false, true, 10_000);

        tracker.start(1_000);
        accept(1_000, 7_000, 0, false);
        assertUnconfirmedGap(fix(GPS_PROVIDER, 67_000, 60), 67_000, false, true, 10_000);
    }

    @Test
    public void providerHandoverReacquisitionAndUnknownMotionDoNotConfirmScheduledGaps() {
        tracker.start(1_000);
        accept(1_000, 1_000, 0, false);
        assertUnconfirmedGap(fix("network", 61_000, 60), 61_000, false, true, 10_000);

        tracker.start(1_000);
        accept(1_000, 1_000, 0, false);
        assertUnconfirmedGap(fix(GPS_PROVIDER, 61_000, 60), 61_000, true, true, 10_000);

        tracker.start(1_000);
        accept(1_000, 1_000, 0, false);
        assertUnconfirmedGap(fix(GPS_PROVIDER, 61_000, 60), 61_000, false, false, 10_000);
    }

    @Test
    public void pauseSeparatesTrackedTimeFromPausedAndUnclassifiedTime() {
        tracker.start(1_000);
        accept(1_000, 1_000, 0, false);
        tracker.pause(4_000);
        var duringPause = tracker.snapshot();
        assertEquals(3_000, duringPause.movingDurationMs(15_000));
        assertEquals(11_000, duringPause.pausedDurationMs(15_000));
        assertEquals(0, duringPause.unclassifiedDurationMs(15_000));

        tracker.resume(20_000);
        accept(19_000, 21_000, 12, false);
        assertEquals(3_000, tracker.snapshot().movingDurationMs(22_000));
        assertUnconfirmedGap(fix(GPS_PROVIDER, 61_000, 60), 61_000, false, true, 3_000);
        var resumed = tracker.snapshot();
        assertEquals(16_000, resumed.pausedDurationMs(61_000));
        assertEquals(41_000, resumed.unclassifiedDurationMs(61_000));
    }

    private void assertUnconfirmedGap(NavigationLocation location, long received, boolean newSegment,
            boolean motionKnown, long supportedMs) {
        tracker.recordAcceptedLocation(location, received, 1f, false, newSegment, -1, motionKnown, 60_000);
        assertEquals(supportedMs, tracker.snapshot().movingDurationMs);
        assertEquals(0d, tracker.snapshot().travelledDistanceMeters, 0d);
    }

    private void accept(long measured, long received, double north, boolean stationary) {
        tracker.recordAcceptedLocation(fix(GPS_PROVIDER, measured, north), received, stationary ? 0f : 1f,
                stationary, false, -1, true);
    }

    private static NavigationLocation fix(String provider, long measured, double north) {
        NavigationLocation fix = new NavigationLocation(provider);
        fix.setTime(measured, measured);
        fix.setLatitude(north / 111_320.0);
        return fix;
    }
}
