package vibro.navigator.nav.location;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

final class LiveLocationPolicy {
    private static final long LOCATION_STALE_MS = 15_000L;
    private static final long LOCATION_FRESHNESS_BIAS_MS = 8_000L;
    private static final long LOCATION_TIME_TOLERANCE_MS = 1_000L;
    private static final float LOCATION_ACCURACY_IMPROVEMENT_METERS = 5f;

    private LiveLocationPolicy() {
    }

    @Nullable
    static NavigationLocationFix selectBestFix(
            @Nullable NavigationLocationFix gps,
            @Nullable NavigationLocationFix network,
            @Nullable NavigationLocationFix fused,
            long nowMs
    ) {
        return selectBestFix(gps, network, fused, null, nowMs);
    }

    @Nullable
    static NavigationLocationFix selectBestFix(
            @Nullable NavigationLocationFix gps,
            @Nullable NavigationLocationFix network,
            @Nullable NavigationLocationFix fused,
            @Nullable NavigationLocationFix lastAccepted,
            long nowMs
    ) {
        NavigationLocationFix recentGps = isRecentFix(gps, nowMs) ? gps : null;
        NavigationLocationFix recentNetwork = isRecentFix(network, nowMs) ? network : null;
        NavigationLocationFix recentFused = isRecentFix(fused, nowMs) ? fused : null;
        // Use the accepted provider for ties; freshness and material improvement still win.
        NavigationLocationFix legacy = lastAccepted != null
                && NavigationLocationProviders.NETWORK_PROVIDER.equals(lastAccepted.provider)
                ? resolveBestFix(recentNetwork, recentGps, nowMs)
                : resolveBestFix(recentGps, recentNetwork, nowMs);
        return resolveBestFix(legacy, recentFused, nowMs);
    }

    static boolean isRecentFix(@Nullable NavigationLocationFix fix, long nowMs) {
        return fix != null && isValidFix(fix) && ageMs(fix, nowMs) <= LOCATION_STALE_MS;
    }

    static boolean isValidFix(@NonNull NavigationLocationFix fix) {
        return Double.isFinite(fix.lat) && Math.abs(fix.lat) <= 90
                && Double.isFinite(fix.lon) && Math.abs(fix.lon) <= 180
                && Float.isFinite(fix.accuracyMeters) && fix.accuracyMeters >= 0;
    }

    static boolean sameFix(@NonNull NavigationLocationFix first, @NonNull NavigationLocationFix second) {
        return first.timeMs == second.timeMs
                && safeProvider(first.provider).equals(safeProvider(second.provider))
                && Double.compare(first.lat, second.lat) == 0
                && Double.compare(first.lon, second.lon) == 0;
    }

    static boolean matchesRecentFix(@Nullable NavigationLocationFix accepted, @Nullable NavigationLocationFix candidate,
            long nowMs) {
        return accepted != null && candidate != null && candidate.timeMs <= nowMs
                && isRecentFix(candidate, nowMs) && sameFix(accepted, candidate);
    }

    static boolean shouldRemember(NavigationLocationFix gps, NavigationLocationFix network,
            NavigationLocationFix fused, NavigationLocationFix candidate) {
        if (!isValidFix(candidate)) {
            return false;
        }
        NavigationLocationFix previous = NavigationLocationProviders.GPS_PROVIDER.equals(candidate.provider)
                ? gps : NavigationLocationProviders.NETWORK_PROVIDER.equals(candidate.provider) ? network : fused;
        return previous == null || candidate.timeMs > previous.timeMs
                || (candidate.timeMs == previous.timeMs && candidate.accuracyMeters < previous.accuracyMeters);
    }

    @Nullable
    private static NavigationLocationFix resolveBestFix(
            @Nullable NavigationLocationFix first,
            @Nullable NavigationLocationFix second,
            long nowMs
    ) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        long firstAgeMs = ageMs(first, nowMs);
        long secondAgeMs = ageMs(second, nowMs);

        if (isFirstPreferred(firstAgeMs, secondAgeMs, first.accuracyMeters, second.accuracyMeters)) {
            return first;
        }
        if (isSecondClearlyBetter(firstAgeMs, secondAgeMs, first.accuracyMeters, second.accuracyMeters)) {
            return second;
        }
        if (isFreshnessDecisive(firstAgeMs, secondAgeMs)) {
            return firstAgeMs < secondAgeMs ? first : second;
        }
        return first;
    }

    private static boolean isFirstPreferred(
            long firstAgeMs,
            long secondAgeMs,
            float firstAccuracy,
            float secondAccuracy
    ) {
        return firstAccuracy <= secondAccuracy + LOCATION_ACCURACY_IMPROVEMENT_METERS
                && firstAgeMs <= secondAgeMs + LOCATION_TIME_TOLERANCE_MS;
    }

    private static boolean isSecondClearlyBetter(
            long firstAgeMs,
            long secondAgeMs,
            float firstAccuracy,
            float secondAccuracy
    ) {
        return secondAccuracy + accuracyImprovementMeters(firstAccuracy) < firstAccuracy
                && secondAgeMs <= firstAgeMs + LOCATION_TIME_TOLERANCE_MS;
    }

    static float accuracyImprovementMeters(float referenceAccuracy) {
        return Math.max(LOCATION_ACCURACY_IMPROVEMENT_METERS, referenceAccuracy * 0.2f);
    }

    private static boolean isFreshnessDecisive(long firstAgeMs, long secondAgeMs) {
        return Math.abs(firstAgeMs - secondAgeMs) >= LOCATION_FRESHNESS_BIAS_MS;
    }

    private static long ageMs(@NonNull NavigationLocationFix fix, long nowMs) {
        return Math.max(0L, nowMs - fix.timeMs);
    }

    @NonNull
    private static String safeProvider(@Nullable String provider) {
        return provider == null ? "unknown" : provider;
    }
}
