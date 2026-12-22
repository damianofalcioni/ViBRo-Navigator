package vibro.navigator.nav.service;

import androidx.annotation.Nullable;

import vibro.navigator.dispatch.TaskScheduler;
import vibro.navigator.nav.location.NavigationMotionState;
import vibro.navigator.nav.time.ElapsedRealtimeClock;

/** Expires the displayed instruction without changing the provider's recovery policy. */
final class NavigationInstructionFreshness {
    // Match the ordinary motion evidence window for rapid or mildly batched requests.
    private static final long MIN_LIFETIME_MS = NavigationMotionState.MAX_EVIDENCE_AGE_MS;
    private static final long MIN_SLACK_MS = 5_000L;
    private static final long MAX_SLACK_MS = 10_000L;
    private static final long NO_DEADLINE = -1L;

    private final ElapsedRealtimeClock clock;
    private TaskScheduler scheduler = runnable -> { };
    @Nullable private Runnable onExpired;
    private final Runnable awakeCheck = this::checkWhileAwake;
    private long mustObserveSinceMs = NO_DEADLINE;
    private long anchorMs = NO_DEADLINE;
    private long lastMeasurementMs = NO_DEADLINE;
    private long scheduledDeadlineMs = NO_DEADLINE;
    private boolean expired;

    NavigationInstructionFreshness(ElapsedRealtimeClock clock) {
        this.clock = clock;
    }

    void enable(TaskScheduler scheduler, @Nullable Runnable onExpired) {
        this.scheduler = scheduler;
        this.onExpired = onExpired;
    }

    void reset() {
        mustObserveSinceMs = NO_DEADLINE;
        anchorMs = NO_DEADLINE;
        lastMeasurementMs = NO_DEADLINE;
        expired = false;
        replaceAwakeCheck(NO_DEADLINE);
    }

    void expectFixesFrom(long nowMs) {
        anchorMs = nowMs;
        expired = false;
    }

    void requireFreshObservationSince(long nowMs) {
        mustObserveSinceMs = nowMs;
        replaceAwakeCheck(NO_DEADLINE);
    }

    void recordFix(long measurementMs, long receiptMs) {
        // Cached/startup observations may already be old; an accuracy-only correction isn't a new observation.
        if (measurementMs <= lastMeasurementMs || measurementMs > receiptMs) {
            return;
        }
        lastMeasurementMs = measurementMs;
        if (mustObserveSinceMs >= 0L && (measurementMs < mustObserveSinceMs
                || !NavigationMotionState.isFresh(measurementMs, receiptMs))) {
            return;
        }
        mustObserveSinceMs = NO_DEADLINE;
        expectFixesFrom(measurementMs);
    }

    private long deadlineMs(long expectedIntervalMs) {
        if (onExpired == null || expired || mustObserveSinceMs >= 0L || anchorMs < 0L) {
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

    boolean isWaitingForFix(long expectedIntervalMs) {
        expireIfDue(expectedIntervalMs);
        return expired || mustObserveSinceMs >= 0L;
    }

    void scheduleAwakeCheck(long expectedIntervalMs) {
        replaceAwakeCheck(deadlineMs(expectedIntervalMs));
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
            onExpired.run();
        }
    }

    private void expire() {
        expired = true;
        replaceAwakeCheck(NO_DEADLINE);
    }
}
