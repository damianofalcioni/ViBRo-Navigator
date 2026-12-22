package vibro.navigator.nav.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import vibro.navigator.dispatch.TaskScheduler;
import vibro.navigator.nav.time.ElapsedRealtimeClock;

public class NavigationInstructionFreshnessTest {
    private final TestTime time = new TestTime();
    private final NavigationInstructionFreshness freshness = new NavigationInstructionFreshness(time);
    private int expiries;

    @Test
    public void sparseExpectedFixesDoNotLookStaleAndOnlyAnAcceptedFixClearsExpiry() {
        freshness.enable(time, () -> expiries++);
        freshness.expectFixesFrom(1_000);
        freshness.scheduleAwakeCheck(60_000);
        assertEquals(71_000, time.deadlineMs);
        time.now = 61_000;
        assertFalse(freshness.isWaitingForFix(60_000));
        freshness.expectFixesFrom(time.now);
        freshness.scheduleAwakeCheck(600_000);
        assertEquals(671_000, time.deadlineMs);
        time.now = 661_000;
        assertFalse(freshness.isWaitingForFix(600_000));
        time.now = 671_000;
        time.pending.run();
        assertEquals(1, expiries);
        assertTrue(freshness.isWaitingForFix(600_000));
        assertNull(time.pending);
        freshness.expectFixesFrom(time.now);
        assertFalse(freshness.isWaitingForFix(600_000));
    }

    @Test
    public void renewingOrCancellingChecksPreventsOldWakeupsFromExpiringGuidance() {
        freshness.enable(time, () -> expiries++);
        freshness.expectFixesFrom(1_000);
        freshness.scheduleAwakeCheck(3_000);
        assertEquals(11_000, time.deadlineMs);
        Runnable oldCheck = time.pending;
        freshness.expectFixesFrom(10_000);
        freshness.scheduleAwakeCheck(3_000);
        assertEquals(20_000, time.deadlineMs);
        time.now = 11_000;
        oldCheck.run();
        assertEquals(0, expiries);
        freshness.reset();
        time.now = 20_000;
        oldCheck.run();
        assertEquals(0, expiries);
        assertNull(time.pending);
    }

    @Test
    public void cachedAndCorrectedFixesRetainTheirMeasurementDeadline() {
        freshness.enable(time, () -> expiries++);
        time.now = 15_000;
        freshness.expectFixesFrom(time.now);
        freshness.recordFix(3_000, time.now);
        assertTrue(freshness.isWaitingForFix(3_000));
        freshness.recordFix(3_000, time.now);
        assertTrue(freshness.isWaitingForFix(3_000));
        freshness.recordFix(14_000, time.now);
        assertFalse(freshness.isWaitingForFix(3_000));
        freshness.scheduleAwakeCheck(3_000);
        assertEquals(24_000, time.deadlineMs);
    }

    @Test
    public void manualResumeWaitsForANewFreshMeasurementEvenWithSparseAcquisition() {
        freshness.enable(time, () -> expiries++);
        freshness.requireFreshObservationSince(9_000);
        freshness.expectFixesFrom(9_000);
        time.now = 9_500;
        freshness.recordFix(8_500, time.now); // A recent cached seed from before resume.
        freshness.recordFix(10_000, time.now); // A timestamp in the future.
        assertTrue(freshness.isWaitingForFix(600_000));
        freshness.scheduleAwakeCheck(600_000);
        assertNull(time.pending);

        time.now = 21_000;
        freshness.recordFix(9_500, time.now); // Collected after resume but already stale on delivery.
        assertTrue(freshness.isWaitingForFix(600_000));
        freshness.recordFix(20_500, time.now);
        assertFalse(freshness.isWaitingForFix(600_000));
        freshness.scheduleAwakeCheck(600_000);
        assertEquals(630_500, time.deadlineMs);
    }

    private static final class TestTime implements ElapsedRealtimeClock, TaskScheduler {
        private Runnable pending;
        private long now;
        private long deadlineMs;

        @Override public long elapsedRealtimeMs() { return now; }
        @Override public void post(Runnable runnable) { runnable.run(); }
        @Override public void postDelayed(Runnable runnable, long delayMs) {
            pending = runnable;
            deadlineMs = now + delayMs;
        }
        @Override public void removeCallbacks(Runnable runnable) { if (runnable.equals(pending)) { pending = null; } }
    }
}
