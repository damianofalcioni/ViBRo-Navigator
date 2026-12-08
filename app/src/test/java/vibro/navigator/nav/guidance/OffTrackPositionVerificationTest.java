package vibro.navigator.nav.guidance;

import org.junit.Test;
import vibro.navigator.nav.location.NavigationLocation;
import static org.junit.Assert.assertEquals;
import static vibro.navigator.nav.guidance.NavigationRouteDeviationHandler.PositionVerification.CONFIRMED_OFF_ROUTE;
import static vibro.navigator.nav.guidance.NavigationRouteDeviationHandler.PositionVerification.NONE;
import static vibro.navigator.nav.guidance.NavigationRouteDeviationHandler.PositionVerification.PENDING;
import static vibro.navigator.nav.guidance.NavigationRouteDeviationHandler.PositionVerification.RETURNED_TO_ROUTE;
import static vibro.navigator.nav.guidance.NavigationRouteDeviationHandler.PositionVerification.STARTED;

public class OffTrackPositionVerificationTest {
    @Test
    public void octoberLogCorrectionDoesNotBecomeDepartureAfterSixSeconds() {
        OffTrackPositionVerification guard = new OffTrackPositionVerification();
        assertEquals(NONE, guard.evaluate(fix(1_000), 4, 15, 1_000));
        assertEquals(STARTED, guard.evaluate(fix(63_820), 105.27, 21.939, 63_820));
        assertEquals(PENDING, guard.evaluate(fix(66_022), 72.57, 41.575, 66_022));
        assertEquals(PENDING, guard.evaluate(fix(67_023), 50.03, 31.009, 67_023));
        assertEquals(PENDING, guard.evaluate(fix(68_028), 40.92, 26.853, 68_028));
        assertEquals(PENDING, guard.evaluate(fix(69_842), 37.66, 20.815, 69_842));
        assertEquals(RETURNED_TO_ROUTE, guard.evaluate(fix(72_842), 18, 14, 72_842));
        assertEquals(NONE, guard.evaluate(fix(75_842), 14, 13, 75_842));
    }

    @Test
    public void realRelocationCanSettleWhileDuplicatesCannotProvideConfirmation() {
        OffTrackPositionVerification guard = new OffTrackPositionVerification();
        guard.evaluate(fix(1_000), 0, 5, 1_000);
        assertEquals(STARTED, guard.evaluate(fix(61_000), 100, 5, 61_000));
        assertEquals(PENDING, guard.evaluate(fix(61_000), 100, 5, 61_100));
        assertEquals(PENDING, guard.evaluate(fix(64_000), 102, 5, 64_000));
        assertEquals(CONFIRMED_OFF_ROUTE, guard.evaluate(fix(67_000), 104, 5, 67_000));
        assertEquals(NONE, guard.evaluate(fix(70_000), 105, 5, 70_000));
    }

    @Test
    public void expectedLongOnRouteIntervalsDoNotForceVerification() {
        OffTrackPositionVerification guard = new OffTrackPositionVerification();
        assertEquals(NONE, guard.evaluate(fix(1_000), 0, 5, 1_000));
        assertEquals(NONE, guard.evaluate(fix(61_000), 4, 5, 61_000));
        guard.reset();
        assertEquals(NONE, guard.evaluate(fix(1_000), 0, 5, 1_000));
    }

    @Test
    public void tripVerificationUsesMeasuredGapsAndMeasuredCorroboration() {
        OffTrackPositionVerification guard = new OffTrackPositionVerification(true);
        assertEquals(NONE, guard.evaluate(fix(1_000), 0, 4, 1_000));
        assertEquals(NONE, guard.evaluate(fix(9_000), 16, 4, 11_500));
        assertEquals(NONE, guard.evaluate(fix(10_000), 9, 4, 12_500));
        assertEquals(STARTED, guard.evaluate(fix(22_000), 30, 4, 22_000));
        assertEquals(PENDING, guard.evaluate(fix(23_000), 31, 4, 25_500));
        assertEquals(PENDING, guard.evaluate(fix(24_000), 32, 4, 26_500));
        assertEquals(CONFIRMED_OFF_ROUTE, guard.evaluate(fix(26_000), 33, 4, 27_000));
    }

    @Test
    public void tripVerificationUsesReceiptAsTheFallbackForMissingMonotonicTime() {
        OffTrackPositionVerification guard = new OffTrackPositionVerification(true);
        NavigationLocation wallClockFix = new NavigationLocation("fused");
        wallClockFix.setTime(1_800_000_000_000L);
        assertEquals(NONE, guard.evaluate(wallClockFix, 0, 4, 1_000));
        assertEquals(STARTED, guard.evaluate(fix(13_000), 30, 4, 15_000));
    }

    private static NavigationLocation fix(long time) {
        NavigationLocation location = new NavigationLocation("fused");
        location.setTime(time, time);
        return location;
    }
}
