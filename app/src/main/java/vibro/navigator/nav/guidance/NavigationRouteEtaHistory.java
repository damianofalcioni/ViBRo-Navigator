package vibro.navigator.nav.guidance;

import java.util.ArrayDeque;
import java.util.Objects;

import androidx.annotation.Nullable;

import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;
import vibro.navigator.nav.route.PolylineIndex;

/** Live route velocity uses observation time and independently confirmed motion. */
public final class NavigationRouteEtaHistory {
    public static final long TURN_RECOVERY_WINDOW_MS = 15_000L;
    private static final long MAX_SAMPLE_AGE_MS = 65_000L;
    private final ArrayDeque<RouteProgressSample> samples = new ArrayDeque<>();
    private final NavigationTurnRecoveryTiming recoveryTiming = new NavigationTurnRecoveryTiming();
    private String provider;
    private float latestAccuracy;
    private float latestSpeedMps;
    private double latestBearingDegrees;
    private boolean normalTurnTimingRestored;

    public void reset() {
        samples.clear();
        provider = null;
    }

    public void recordTrustedProgress(NavigationLocation location, PolylineIndex.Match match, float accuracy,
            boolean confirmedMoving, long nowMs, boolean trustworthyProgress) {
        if (trustworthyProgress) {
            record(location, match, accuracy, confirmedMoving, nowMs);
        } else {
            reset();
        }
    }

    public RouteMotionEstimate record(NavigationLocation location, PolylineIndex.Match match, float accuracy,
            boolean confirmedMoving, long nowMs) {
        if (!isFreshMoving(location, confirmedMoving, nowMs)) {
            reset();
            return RouteMotionEstimate.unavailable();
        }
        if (!Objects.equals(provider, location.getProvider())) {
            reset();
            provider = location.getProvider();
        }
        long measuredMs = location.getElapsedRealtimeOrTimeMs();
        double alongMeters = match.alongTrackMeters;
        if (reversesLatestProgress(measuredMs, alongMeters)) {
            samples.clear();
        }
        RouteMotionEstimate estimate = resolve(location, alongMeters, accuracy, confirmedMoving, nowMs);
        if (samples.isEmpty() || measuredMs > samples.peekLast().timeMs) {
            samples.addLast(new RouteProgressSample(alongMeters, measuredMs));
            latestAccuracy = accuracy;
            latestSpeedMps = estimate.speedMps;
            latestBearingDegrees = match.segmentBearingDegrees;
        }
        return estimate;
    }

    /** Display reads may expire live velocity, but cannot erase normal sparse-cadence anchors. */
    public RouteMotionEstimate resolve(NavigationLocation location, double alongMeters, float accuracy,
            boolean confirmedMoving, long nowMs) {
        if (!isFreshMoving(location, confirmedMoving, nowMs) || !Objects.equals(provider, location.getProvider())
                || reversesLatestProgress(location.getElapsedRealtimeOrTimeMs(), alongMeters)) {
            return RouteMotionEstimate.unavailable();
        }
        prune(location.getElapsedRealtimeOrTimeMs());
        return RouteEtaMotionEstimator.resolve(samples, location.getElapsedRealtimeOrTimeMs(), alongMeters, accuracy, false);
    }

    public void preserveRecoveryAnchor() {
        var sample = samples.peekLast();
        recoveryTiming.preserve(sample == null ? null : new NavigationTurnRecoveryTiming.Anchor(
                provider, sample.alongTrackMeters, sample.timeMs, latestAccuracy, latestSpeedMps, latestBearingDegrees));
        normalTurnTimingRestored = false;
    }

    public void clearRecoveryAnchor() {
        recoveryTiming.clear();
    }

    public GuidanceTiming resolveForGuidance(NavigationLocation location, PolylineIndex.Match match, float accuracy,
            boolean confirmedMoving, @Nullable Double actualBearingDegrees, long nowMs, boolean recoveryEligible,
            NavigationRouteDeviationHandler.Decision deviation) {
        return resolveForGuidance(location, match, accuracy, confirmedMoving, actualBearingDegrees, nowMs,
                recoveryEligible, deviation, false);
    }

    public GuidanceTiming resolveForGuidance(NavigationLocation location, PolylineIndex.Match match, float accuracy,
            boolean confirmedMoving, @Nullable Double actualBearingDegrees, long nowMs, boolean recoveryEligible,
            NavigationRouteDeviationHandler.Decision deviation, boolean roadMatchReanchored) {
        if (roadMatchReanchored) {
            boolean stable = deviation.isStableOnRouteSample();
            return new GuidanceTiming(RouteMotionEstimate.speedOnly(
                    NavigationAcquisitionQuality.trustworthyNativeSpeedMps(location)), stable, stable);
        }
        var estimate = resolve(location, match.alongTrackMeters, accuracy, confirmedMoving, nowMs);
        boolean stable = deviation.isStableOnRouteSample();
        boolean bearingHold = deviation.isBearingDirectionPending();
        if (!recoveryEligible || (!stable && !bearingHold) || !canUseRecovery(match, accuracy)) {
            return new GuidanceTiming(estimate, stable, stable);
        }
        return resolveRecoveryTiming(location, match, actualBearingDegrees, nowMs, estimate, bearingHold);
    }

    private GuidanceTiming resolveRecoveryTiming(NavigationLocation location, PolylineIndex.Match match,
            @Nullable Double actualBearingDegrees, long nowMs, RouteMotionEstimate estimate, boolean bearingHold) {
        boolean incoming = recoveryTiming.matchesIncomingBearing(location, match, actualBearingDegrees, nowMs);
        if ((bearingHold && !incoming) || recoveryTiming.movingAway(location, match,
                incoming ? null : actualBearingDegrees, nowMs)) {
            boolean forwardProgress = recoveryTiming.confirmsForwardProgress(location, match.alongTrackMeters, nowMs);
            return new GuidanceTiming(estimate, forwardProgress, false);
        }
        normalTurnTimingRestored = !bearingHold
                && estimate.hasUsableSpeed(RouteTimeEstimator.MIN_LIVE_SPEED_METERS_PER_SECOND);
        return new GuidanceTiming(normalTurnTimingRestored ? estimate
                : recoveryTiming.resolve(location, match.alongTrackMeters, nowMs), true, true);
    }

    private boolean canUseRecovery(PolylineIndex.Match match, float accuracy) {
        return !normalTurnTimingRestored
                && match.distanceToTrackMeters <= RouteDeviationPolicy.resolveOffTrackThresholdMeters(accuracy);
    }

    public record GuidanceTiming(RouteMotionEstimate estimate, boolean canAdvance, boolean canAnnounce) {
        public GuidanceTiming withConnectedTurn(NavigationRouteDeviationHandler.Decision deviation, boolean forward) {
            // Position-derived course can lag through a bend. Guide from the connected road without
            // promoting the observation to stable progress or putting recovery speed in live ETA.
            return !canAnnounce && forward && deviation.isBearingDirectionPending()
                    ? new GuidanceTiming(RouteMotionEstimate.speedOnly(0f), true, true) : this;
        }
    }

    private boolean reversesLatestProgress(long measuredMs, double alongMeters) {
        return !samples.isEmpty() && measuredMs > samples.peekLast().timeMs
                && alongMeters < samples.peekLast().alongTrackMeters;
    }

    private void prune(long measuredMs) {
        while (!samples.isEmpty() && measuredMs - samples.peekFirst().timeMs > MAX_SAMPLE_AGE_MS) {
            samples.removeFirst();
        }
    }

    private static boolean isFreshMoving(NavigationLocation location, boolean confirmedMoving, long nowMs) {
        if (location == null || !confirmedMoving) {
            return false;
        }
        long measuredMs = location.getElapsedRealtimeOrTimeMs();
        return measuredMs <= nowMs && nowMs - measuredMs <= NavigationMotionState.MAX_EVIDENCE_AGE_MS;
    }
}
