package vibro.navigator.nav.guidance;

import androidx.annotation.Nullable;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;
import vibro.navigator.nav.startup.NavigationStartupLocationSelector;

/** Preserves independent beeline movement for turn timing when a fresh fix rejoins the road. */
public final class NavigationBeelineTurnRecovery {
    private record TargetSample(LatLon target, NavigationTurnRecoveryTiming.Anchor anchor, boolean forwardEvidence) { }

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
        var previous = latest;
        boolean moving = confirmedMoving || (previous != null
                && NavigationMotionState.isFresh(previous.anchor().timeMs(), nowMs)
                && speedFrom(previous, target, location, progressMeters, nowMs) > 0);
        latest = new TargetSample(target, new NavigationTurnRecoveryTiming.Anchor(location.getProvider(),
                progressMeters, measuredMs, location.getAccuracy()), moving);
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

    private static float speedFrom(@Nullable TargetSample sample, LatLon target, NavigationLocation location,
            double progressMeters, long nowMs) {
        if (sample == null || target.lat != sample.target().lat || target.lon != sample.target().lon) {
            return 0f;
        }
        return NavigationTurnRecoveryTiming.positionalSpeed(sample.anchor(), location, progressMeters, nowMs);
    }

    private static double approachProgressMeters(NavigationLocation location, LatLon target) {
        return -GeoMath.distanceMeters(location.getLatitude(), location.getLongitude(), target.lat, target.lon);
    }
}
