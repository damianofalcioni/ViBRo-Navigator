package vibro.navigator.nav.session;

import androidx.annotation.Nullable;

import vibro.navigator.nav.location.NavigationLocation;

import static vibro.navigator.nav.session.NavigationScheduledTripInterval.supportsContinuousMovement;
import static vibro.navigator.nav.session.NavigationScheduledTripInterval.supportsScheduledMovement;

/** Uses adjacent measured progress to corroborate a shortfall within the position uncertainty. */
final class NavigationTripSparseTiming {
    private static final double MAX_SPEED_RATIO = 1.2;

    private final NavigationTripMotionTotals totals;
    private final NavigationTripSparsePositionCheck positionCheck;
    @Nullable private Leg older;
    @Nullable private Leg recent;
    @Nullable private Shortfall pending;

    NavigationTripSparseTiming(NavigationTripMotionTotals totals, NavigationTripSparsePositionCheck positionCheck) {
        this.totals = totals;
        this.positionCheck = positionCheck;
    }

    void reset() {
        older = null;
        recent = null;
        pending = null;
    }

    void settle(NavigationLocation start, NavigationLocation end, double distance, double expected, long prefixEndMs) {
        var leg = new Leg(start, new NavigationLocation(end), distance, expected);
        Leg evidence = hasReliableProgress(leg) ? leg : null;
        boolean usedForPrior = resolveShortfall(evidence);
        boolean independent = supportsScheduledMovement(distance, expected, leg.durationMs());
        if (independent || confirmsWithHistory(evidence)) {
            totals.creditMeasuredInterval(false, leg.startMs(), leg.endMs(), distance);
            remember(independent && !usedForPrior ? evidence : null);
            return;
        }
        long prefixCreditMs = totals.creditTime(false, leg.startMs(), prefixEndMs);
        totals.creditDistance(distance);
        reset();
        if (evidence != null) {
            pending = new Shortfall(evidence, prefixEndMs, prefixCreditMs);
        }
    }

    private boolean hasReliableProgress(Leg leg) {
        // For a timing correction both legs must already show plausible, course-aligned travel.
        return leg.distance > 0 && supportsContinuousMovement(leg.distance, leg.expected)
                && Math.abs(leg.excess()) <= NavigationScheduledTripInterval.positionUncertainty(leg.start, leg.end)
                && speedsAgree(leg.start.getSpeed(), leg.end.getSpeed())
                && positionCheck.followsCourse(leg.start, leg.end);
    }

    private boolean resolveShortfall(@Nullable Leg following) {
        Shortfall shortfall = pending;
        pending = null;
        if (shortfall == null || !canCombine(shortfall.leg, following) || following.excess() <= 0
                || !combinedProgress(shortfall.leg, following, shortfall.leg.expected + following.expected)) {
            return false;
        }
        long recoveredMs = totals.creditTime(false, shortfall.prefixEndMs, shortfall.leg.endMs());
        totals.creditMovingAverage(shortfall.leg.distance, shortfall.prefixCreditMs + recoveredMs,
                shortfall.leg.durationMs());
        return true;
    }

    private boolean confirmsWithHistory(@Nullable Leg current) {
        if (!canCombine(recent, current)) {
            return false;
        }
        if (recent.excess() > 0 && combinedProgress(recent, current, recent.expected + current.expected)) {
            return true;
        }
        return older != null && older.excess() + recent.excess() > 0
                && speedsAgree(older.meanSpeed(), current.meanSpeed())
                && combinedProgress(older, current, older.expected + recent.expected + current.expected);
    }

    private void remember(@Nullable Leg current) {
        // Evidence used to corroborate a shortfall cannot supply the same excess to another interval.
        older = canCombine(recent, current) ? recent : null;
        recent = current;
    }

    private static boolean canCombine(@Nullable Leg earlier, @Nullable Leg later) {
        return earlier != null && later != null && earlier.endMs() == later.startMs()
                && speedsAgree(earlier.meanSpeed(), later.meanSpeed());
    }

    private static boolean combinedProgress(Leg first, Leg last, double expected) {
        double net = first.start.distanceTo(last.end);
        return supportsScheduledMovement(net, expected, last.endMs() - first.startMs());
    }

    private static boolean speedsAgree(double first, double second) {
        return Math.max(first, second) <= MAX_SPEED_RATIO * Math.min(first, second);
    }

    private record Leg(NavigationLocation start, NavigationLocation end, double distance, double expected) {
        long startMs() { return start.getElapsedRealtimeMs(); }
        long endMs() { return end.getElapsedRealtimeMs(); }
        long durationMs() { return endMs() - startMs(); }
        double meanSpeed() { return expected * 1_000.0 / durationMs(); }
        double excess() { return distance - expected; }
    }

    private record Shortfall(Leg leg, long prefixEndMs, long prefixCreditMs) { }
}
