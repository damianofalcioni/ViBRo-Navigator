package vibro.navigator.nav.guidance;

import androidx.annotation.Nullable;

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

    @Nullable private TargetSample latest;
    @Nullable private TargetSample preserved;

    public void record(@Nullable LatLon target, NavigationLocation location, boolean confirmedMoving, long nowMs) {
        long measuredMs = location.getElapsedRealtimeOrTimeMs();
        if (target == null || !NavigationMotionState.isFresh(measuredMs, nowMs)
                || !NavigationStartupLocationSelector.isUsableForRouteStart(location, nowMs)) {
            latest = null;
            return;
        }
        double progressMeters = approachProgressMeters(location, target);
        var previous = recentApproachSample(target, nowMs);
        float approachSpeedMps = measurePositionOnlyApproachSpeed(previous, location, progressMeters, nowMs);
        // A single fast interval cannot raise the recovery speed limit.
        float confirmedSpeedMps = previous == null ? 0f : Math.min(previous.measuredApproachSpeedMps(), approachSpeedMps);
        boolean moving = confirmedMoving || confirmedSpeedMps > 0f
                || speedFrom(previous, target, location, progressMeters, nowMs) > 0f;
        latest = new TargetSample(target, new NavigationTurnRecoveryTiming.Anchor(location.getProvider(),
                progressMeters, measuredMs, location.getAccuracy(), confirmedSpeedMps, Double.NaN), moving,
                approachSpeedMps);
    }

    public void preserve() {
        preserved = latest != null && latest.forwardEvidence() ? latest : null;
        latest = null;
    }

    public void clear() {
        latest = null;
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
    private TargetSample recentApproachSample(LatLon target, long nowMs) {
        var sample = latest;
        return matchesTarget(sample, target) && NavigationMotionState.isFresh(sample.anchor().timeMs(), nowMs)
                ? sample : null;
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
