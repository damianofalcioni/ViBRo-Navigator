package vibro.navigator.nav.guidance;

import androidx.annotation.Nullable;

import java.util.ArrayDeque;
import java.util.Objects;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;
import vibro.navigator.nav.startup.NavigationStartupLocationSelector;

/** Preserves independent beeline movement for turn timing when a fresh fix rejoins the road. */
public final class NavigationBeelineTurnRecovery {
    private static final double MAX_POSITION_ONLY_APPROACH_SPEED_MPS = 15;

    private record TargetSample(LatLon target, NavigationTurnRecoveryTiming.Anchor anchor, boolean forwardEvidence,
            float measuredApproachSpeedMps) { }

    private final ArrayDeque<TargetSample> approachSamples = new ArrayDeque<>();
    @Nullable private TargetSample preserved;

    public void record(@Nullable LatLon target, NavigationLocation location, boolean confirmedMoving, long nowMs) {
        long measuredMs = location.getElapsedRealtimeOrTimeMs();
        if (target == null || !NavigationMotionState.isFresh(measuredMs, nowMs)
                || !NavigationStartupLocationSelector.isUsableForRouteStart(location, nowMs)) {
            approachSamples.clear();
            return;
        }
        double progressMeters = approachProgressMeters(location, target);
        var previous = recentApproachSample(target, location, progressMeters, nowMs);
        float approachSpeedMps = measurePositionOnlyApproachSpeed(previous, location, progressMeters, nowMs);
        // A single fast interval cannot raise the recovery speed limit.
        float confirmedSpeedMps = previous == null ? 0f : Math.min(previous.measuredApproachSpeedMps(), approachSpeedMps);
        boolean moving = confirmedMoving || confirmedSpeedMps > 0f
                || speedFrom(previous, target, location, progressMeters, nowMs) > 0f;
        approachSamples.addLast(new TargetSample(target, new NavigationTurnRecoveryTiming.Anchor(location.getProvider(),
                progressMeters, measuredMs, location.getAccuracy(), confirmedSpeedMps, Double.NaN), moving,
                approachSpeedMps));
    }

    public void preserve() {
        var latest = approachSamples.peekLast();
        preserved = latest != null && latest.forwardEvidence() ? latest : null;
        approachSamples.clear();
    }

    public void clear() {
        approachSamples.clear();
        preserved = null;
    }

    public float speedAtHandoff(@Nullable LatLon target, NavigationLocation location, float speedMps,
            boolean likelyStationary, boolean recoveryEligible, long nowMs) {
        if (likelyStationary) {
            return 0f;
        }
        if (speedMps > 0f || !recoveryEligible) {
            return speedMps;
        }
        if (target == null || !NavigationMotionState.isFresh(location.getElapsedRealtimeOrTimeMs(), nowMs)) {
            return 0f;
        }
        return speedFrom(preserved, target, location, approachProgressMeters(location, target), nowMs);
    }

    @Nullable
    private TargetSample recentApproachSample(LatLon target, NavigationLocation location, double progressMeters,
            long nowMs) {
        var latest = approachSamples.peekLast();
        if (latest != null && !continuesApproach(latest, target, location)) {
            approachSamples.clear();
        }
        while (!approachSamples.isEmpty()
                && !NavigationMotionState.isFresh(approachSamples.getFirst().anchor().timeMs(), nowMs)) {
            approachSamples.removeFirst();
        }
        return independentApproachSample(location, progressMeters);
    }

    @Nullable
    private TargetSample independentApproachSample(NavigationLocation location, double progressMeters) {
        long measuredMs = location.getElapsedRealtimeOrTimeMs();
        // Use the nearest interval that can distinguish displacement from position uncertainty.
        // Keep a clear backward interval so older forward progress cannot override it.
        for (var samples = approachSamples.descendingIterator(); samples.hasNext();) {
            var sample = samples.next();
            var anchor = sample.anchor();
            if (measuredMs - anchor.timeMs() >= NavigationTurnRecoveryTiming.MIN_POSITIONAL_INTERVAL_MS
                    && Math.abs(progressMeters - anchor.progressMeters())
                            > NavigationTurnRecoveryTiming.combinedAccuracy(anchor, location)) {
                return sample;
            }
        }
        return null;
    }

    private static boolean continuesApproach(TargetSample sample, LatLon target, NavigationLocation location) {
        return matchesTarget(sample, target) && Objects.equals(sample.anchor().provider(), location.getProvider())
                && location.getElapsedRealtimeOrTimeMs() > sample.anchor().timeMs();
    }

    private static float measurePositionOnlyApproachSpeed(@Nullable TargetSample previous, NavigationLocation location,
            double progressMeters, long nowMs) {
        if (previous == null || location.hasSpeed()) {
            return 0f;
        }
        return NavigationTurnRecoveryTiming.positionalSpeed(previous.anchor(), location, progressMeters, nowMs,
                MAX_POSITION_ONLY_APPROACH_SPEED_MPS);
    }

    private static float speedFrom(@Nullable TargetSample sample, LatLon target, NavigationLocation location,
            double progressMeters, long nowMs) {
        return matchesTarget(sample, target)
                ? NavigationTurnRecoveryTiming.positionalSpeed(sample.anchor(), location, progressMeters, nowMs) : 0f;
    }

    private static boolean matchesTarget(@Nullable TargetSample sample, LatLon target) {
        return sample != null && target.lat == sample.target().lat && target.lon == sample.target().lon;
    }

    private static double approachProgressMeters(NavigationLocation location, LatLon target) {
        return -GeoMath.distanceMeters(location.getLatitude(), location.getLongitude(), target.lat, target.lon);
    }
}
