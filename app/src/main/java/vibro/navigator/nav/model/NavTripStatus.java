package vibro.navigator.nav.model;

import androidx.annotation.NonNull;
import vibro.navigator.nav.location.NavigationMotionState;

public final class NavTripStatus {
    private static final long NO_ACCEPTED_FIX = -1L;
    public static final int UNKNOWN_BATTERY_DROP_PERCENT = -1;

    public record MotionTiming(long liveStartMs, long pendingMovingMs, long pausedMs, long pausedAtMs) { }

    public final boolean started;
    public final long startedAtElapsedMs;
    public final long lastAcceptedFixElapsedMs;
    public final double travelledDistanceMeters;
    public final double movingAverageDistanceMeters;
    public final long movingDurationMs;
    public final long stationaryDurationMs;
    public final float maxSpeedMps;
    public final int acceptedFixCount;
    public final boolean activeMovingInterval;
    public final boolean activeStationaryInterval;
    public final long motionEvidenceExpiresAtElapsedMs;
    public final long screenOnDurationMs;
    public final long screenOffDurationMs;
    public final long lastScreenTransitionElapsedMs;
    public final boolean screenInteractive;
    public final float batteryUsedMilliAmpHours;
    public final int batteryDropPercent;
    @NonNull public final NavBatteryEstimate batteryEstimate;
    private final long timeExcludedFromMovingAverageMs;
    private final MotionTiming motionTiming;

    public NavTripStatus(
            boolean started,
            long startedAtElapsedMs,
            long lastAcceptedFixElapsedMs,
            double travelledDistanceMeters,
            long movingDurationMs,
            long stationaryDurationMs,
            float maxSpeedMps,
            int acceptedFixCount,
            boolean activeMovingInterval,
            boolean activeStationaryInterval
    ) {
        this(
                started,
                startedAtElapsedMs,
                lastAcceptedFixElapsedMs,
                travelledDistanceMeters,
                movingDurationMs,
                stationaryDurationMs,
                maxSpeedMps,
                acceptedFixCount,
                activeMovingInterval,
                activeStationaryInterval,
                lastAcceptedFixElapsedMs + NavigationMotionState.MAX_EVIDENCE_AGE_MS,
                0L,
                0L,
                0L,
                true,
                Float.NaN,
                UNKNOWN_BATTERY_DROP_PERCENT
        );
    }

    public NavTripStatus(
            boolean started,
            long startedAtElapsedMs,
            long lastAcceptedFixElapsedMs,
            double travelledDistanceMeters,
            long movingDurationMs,
            long stationaryDurationMs,
            float maxSpeedMps,
            int acceptedFixCount,
            boolean activeMovingInterval,
            boolean activeStationaryInterval,
            long motionEvidenceExpiresAtElapsedMs,
            long screenOnDurationMs,
            long screenOffDurationMs,
            long lastScreenTransitionElapsedMs,
            boolean screenInteractive,
            float batteryUsedMilliAmpHours,
            int batteryDropPercent
    ) {
        this(started, startedAtElapsedMs, lastAcceptedFixElapsedMs, travelledDistanceMeters,
                movingDurationMs, stationaryDurationMs, maxSpeedMps, acceptedFixCount, activeMovingInterval,
                activeStationaryInterval, motionEvidenceExpiresAtElapsedMs, screenOnDurationMs, screenOffDurationMs,
                lastScreenTransitionElapsedMs, screenInteractive, NavBatteryEstimate.wholeTrip(batteryUsedMilliAmpHours),
                batteryDropPercent);
    }

    public NavTripStatus(
            boolean started,
            long startedAtElapsedMs,
            long lastAcceptedFixElapsedMs,
            double travelledDistanceMeters,
            long movingDurationMs,
            long stationaryDurationMs,
            float maxSpeedMps,
            int acceptedFixCount,
            boolean activeMovingInterval,
            boolean activeStationaryInterval,
            long motionEvidenceExpiresAtElapsedMs,
            long screenOnDurationMs,
            long screenOffDurationMs,
            long lastScreenTransitionElapsedMs,
            boolean screenInteractive,
            @NonNull NavBatteryEstimate batteryEstimate,
            int batteryDropPercent
    ) {
        this(started, startedAtElapsedMs, lastAcceptedFixElapsedMs, travelledDistanceMeters,
                movingDurationMs, stationaryDurationMs, maxSpeedMps, acceptedFixCount, activeMovingInterval,
                activeStationaryInterval, motionEvidenceExpiresAtElapsedMs, screenOnDurationMs, screenOffDurationMs,
                lastScreenTransitionElapsedMs, screenInteractive, batteryEstimate, batteryDropPercent,
                travelledDistanceMeters, 0L);
    }

    public NavTripStatus(
            boolean started,
            long startedAtElapsedMs,
            long lastAcceptedFixElapsedMs,
            double travelledDistanceMeters,
            long movingDurationMs,
            long stationaryDurationMs,
            float maxSpeedMps,
            int acceptedFixCount,
            boolean activeMovingInterval,
            boolean activeStationaryInterval,
            long motionEvidenceExpiresAtElapsedMs,
            long screenOnDurationMs,
            long screenOffDurationMs,
            long lastScreenTransitionElapsedMs,
            boolean screenInteractive,
            @NonNull NavBatteryEstimate batteryEstimate,
            int batteryDropPercent,
            double movingAverageDistanceMeters,
            long timeExcludedFromMovingAverageMs
    ) {
        this(started, startedAtElapsedMs, lastAcceptedFixElapsedMs, travelledDistanceMeters,
                movingDurationMs, stationaryDurationMs, maxSpeedMps, acceptedFixCount, activeMovingInterval,
                activeStationaryInterval, motionEvidenceExpiresAtElapsedMs, screenOnDurationMs, screenOffDurationMs,
                lastScreenTransitionElapsedMs, screenInteractive, batteryEstimate, batteryDropPercent,
                movingAverageDistanceMeters, timeExcludedFromMovingAverageMs,
                new MotionTiming(lastAcceptedFixElapsedMs, 0L, 0L, -1L));
    }

    public NavTripStatus(
            boolean started,
            long startedAtElapsedMs,
            long lastAcceptedFixElapsedMs,
            double travelledDistanceMeters,
            long movingDurationMs,
            long stationaryDurationMs,
            float maxSpeedMps,
            int acceptedFixCount,
            boolean activeMovingInterval,
            boolean activeStationaryInterval,
            long motionEvidenceExpiresAtElapsedMs,
            long screenOnDurationMs,
            long screenOffDurationMs,
            long lastScreenTransitionElapsedMs,
            boolean screenInteractive,
            @NonNull NavBatteryEstimate batteryEstimate,
            int batteryDropPercent,
            double movingAverageDistanceMeters,
            long timeExcludedFromMovingAverageMs,
            @NonNull MotionTiming motionTiming
    ) {
        this.started = started;
        this.startedAtElapsedMs = startedAtElapsedMs;
        this.lastAcceptedFixElapsedMs = lastAcceptedFixElapsedMs;
        this.travelledDistanceMeters = Math.max(0.0, travelledDistanceMeters);
        this.movingAverageDistanceMeters = Math.max(0.0, movingAverageDistanceMeters);
        this.movingDurationMs = Math.max(0L, movingDurationMs);
        this.timeExcludedFromMovingAverageMs = timeExcludedFromMovingAverageMs;
        this.motionTiming = motionTiming;
        this.stationaryDurationMs = Math.max(0L, stationaryDurationMs);
        this.maxSpeedMps = maxSpeedMps;
        this.acceptedFixCount = Math.max(0, acceptedFixCount);
        this.activeMovingInterval = activeMovingInterval;
        this.activeStationaryInterval = activeStationaryInterval;
        this.motionEvidenceExpiresAtElapsedMs = motionEvidenceExpiresAtElapsedMs;
        this.screenOnDurationMs = Math.max(0L, screenOnDurationMs);
        this.screenOffDurationMs = Math.max(0L, screenOffDurationMs);
        this.lastScreenTransitionElapsedMs = Math.max(0L, lastScreenTransitionElapsedMs);
        this.screenInteractive = screenInteractive;
        this.batteryEstimate = batteryEstimate;
        this.batteryUsedMilliAmpHours = batteryEstimate.wholeTrip ? batteryEstimate.milliAmpHours : Float.NaN;
        this.batteryDropPercent = batteryDropPercent >= 0
                ? batteryDropPercent
                : UNKNOWN_BATTERY_DROP_PERCENT;
    }

    @NonNull
    public static NavTripStatus unavailable() {
        return new NavTripStatus(false, 0L, NO_ACCEPTED_FIX, 0.0, 0L, 0L, Float.NaN, 0, false, false);
    }

    public long elapsedDurationMs(long nowElapsedMs) {
        if (!started) {
            return 0L;
        }
        return Math.max(0L, nowElapsedMs - startedAtElapsedMs);
    }

    public long movingDurationMs(long nowElapsedMs) {
        return movingDurationMs + motionTiming.pendingMovingMs()
                + (activeMovingInterval ? openAcceptedFixIntervalMs(nowElapsedMs) : 0L);
    }

    public long movingAverageDurationMs() {
        return Math.max(0L, movingDurationMs - timeExcludedFromMovingAverageMs);
    }

    public long stationaryDurationMs(long nowElapsedMs) {
        return stationaryDurationMs + (activeStationaryInterval ? openAcceptedFixIntervalMs(nowElapsedMs) : 0L);
    }

    public long pausedDurationMs(long nowElapsedMs) {
        long pausedAtMs = motionTiming.pausedAtMs();
        return motionTiming.pausedMs() + (pausedAtMs >= 0 ? Math.max(0, nowElapsedMs - pausedAtMs) : 0L);
    }

    public long unclassifiedDurationMs(long nowElapsedMs) {
        return Math.max(0L, elapsedDurationMs(nowElapsedMs) - pausedDurationMs(nowElapsedMs)
                - stationaryDurationMs(nowElapsedMs) - movingDurationMs(nowElapsedMs));
    }

    public long screenOnDurationMs(long nowElapsedMs) {
        return screenOnDurationMs + (screenInteractive ? openScreenIntervalMs(nowElapsedMs) : 0L);
    }

    public long screenOffDurationMs(long nowElapsedMs) {
        return screenOffDurationMs + (screenInteractive ? 0L : openScreenIntervalMs(nowElapsedMs));
    }

    private long openAcceptedFixIntervalMs(long nowElapsedMs) {
        if (!started || motionTiming.liveStartMs() == NO_ACCEPTED_FIX) {
            return 0L;
        }
        return Math.max(0L, Math.min(nowElapsedMs, motionEvidenceExpiresAtElapsedMs) - motionTiming.liveStartMs());
    }

    private long openScreenIntervalMs(long nowElapsedMs) {
        if (!started) {
            return 0L;
        }
        return Math.max(0L, nowElapsedMs - lastScreenTransitionElapsedMs);
    }

}
