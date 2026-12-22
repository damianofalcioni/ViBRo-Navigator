package vibro.navigator.nav.service;

import androidx.annotation.Nullable;

import vibro.navigator.dispatch.TaskScheduler;
import vibro.navigator.nav.time.ElapsedRealtimeClock;

/** Expires the displayed instruction without changing the provider's recovery policy. */
final class NavigationInstructionFreshness {
    // Match the ordinary motion evidence window for rapid or mildly batched requests.
    private static final long MIN_LIFETIME_MS = 10_000L;
    private static final long MIN_SLACK_MS = 5_000L;
    private static final long MAX_SLACK_MS = 10_000L;
    private static final long NO_DEADLINE = -1L;

    private final ElapsedRealtimeClock clock;
    private TaskScheduler scheduler = runnable -> { };
    @Nullable private Runnable onExpired;
    private Runnable rescheduleRecovery = () -> { };
    private final Runnable awakeCheck = this::checkWhileAwake;
    private long anchorMs = NO_DEADLINE;
    private long lastMeasurementMs = NO_DEADLINE;
    private long scheduledDeadlineMs = NO_DEADLINE;
    private boolean expired;

    NavigationInstructionFreshness(ElapsedRealtimeClock clock) {
        this.clock = clock;
    }

    void enable(TaskScheduler scheduler, @Nullable Runnable onExpired, Runnable rescheduleRecovery) {
        this.scheduler = scheduler;
        this.onExpired = onExpired;
        this.rescheduleRecovery = rescheduleRecovery;
    }

    void reset() {
        anchorMs = NO_DEADLINE;
        lastMeasurementMs = NO_DEADLINE;
        expired = false;
        replaceAwakeCheck(NO_DEADLINE);
    }

    void expectFixesFrom(long nowMs) {
        anchorMs = nowMs;
        expired = false;
    }

    void recordFix(long measurementMs, long receiptMs) {
        // Cached/startup observations may already be old; an accuracy-only correction isn't a new observation.
        if (measurementMs > lastMeasurementMs) {
            lastMeasurementMs = measurementMs;
            expectFixesFrom(Math.min(measurementMs, receiptMs));
        }
    }

    private long deadlineMs(long expectedIntervalMs) {
        if (onExpired == null || expired || anchorMs < 0L) {
            return NO_DEADLINE;
        }
        long slackMs = Math.max(MIN_SLACK_MS, Math.min(MAX_SLACK_MS, expectedIntervalMs));
        return anchorMs + Math.max(MIN_LIFETIME_MS, expectedIntervalMs + slackMs);
    }

    /** On alarm dispatch, report the transition once, even if recovery also becomes due. */
    boolean expireIfDue(long expectedIntervalMs) {
        long deadlineMs = deadlineMs(expectedIntervalMs);
        if (deadlineMs >= 0L && clock.elapsedRealtimeMs() >= deadlineMs) {
            expire();
            return true;
        }
        return false;
    }

    boolean isExpired(long expectedIntervalMs) {
        if (expireIfDue(expectedIntervalMs)) {
            rescheduleRecovery.run();
        }
        return expired;
    }

    long scheduleAwakeCheck(long expectedIntervalMs) {
        long deadlineMs = deadlineMs(expectedIntervalMs);
        replaceAwakeCheck(deadlineMs);
        return deadlineMs;
    }

    private void replaceAwakeCheck(long deadlineMs) {
        if (scheduledDeadlineMs == deadlineMs) {
            return;
        }
        scheduler.removeCallbacks(awakeCheck);
        scheduledDeadlineMs = deadlineMs;
        if (deadlineMs >= 0L) {
            scheduler.postDelayed(awakeCheck, Math.max(0L, deadlineMs - clock.elapsedRealtimeMs()));
        }
    }

    private void checkWhileAwake() {
        if (onExpired != null && scheduledDeadlineMs >= 0L && clock.elapsedRealtimeMs() >= scheduledDeadlineMs) {
            expire();
            rescheduleRecovery.run();
            onExpired.run();
        }
    }

    private void expire() {
        expired = true;
        replaceAwakeCheck(NO_DEADLINE);
    }
}
