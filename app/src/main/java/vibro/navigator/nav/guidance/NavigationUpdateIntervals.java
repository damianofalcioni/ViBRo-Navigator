package vibro.navigator.nav.guidance;

/** Shared buckets for dynamic location requests and their verification limits. */
public final class NavigationUpdateIntervals {
    static final long MIN_UPDATE_INTERVAL_MS = 3_000L;
    static final long MAX_UPDATE_INTERVAL_MS = 60_000L;
    private static final long[] UPDATE_INTERVAL_BUCKETS_MS = {
            MIN_UPDATE_INTERVAL_MS, 5_000L, 8_000L, 12_000L, 20_000L, 30_000L, MAX_UPDATE_INTERVAL_MS
    };

    private NavigationUpdateIntervals() { }

    static long nearestBucket(long intervalMs) {
        long boundedIntervalMs = Math.max(MIN_UPDATE_INTERVAL_MS, Math.min(MAX_UPDATE_INTERVAL_MS, intervalMs));
        long bestBucketMs = UPDATE_INTERVAL_BUCKETS_MS[0];
        long bestDistanceMs = Math.abs(boundedIntervalMs - bestBucketMs);
        for (int i = 1; i < UPDATE_INTERVAL_BUCKETS_MS.length; i++) {
            long candidateBucketMs = UPDATE_INTERVAL_BUCKETS_MS[i];
            long candidateDistanceMs = Math.abs(boundedIntervalMs - candidateBucketMs);
            if (candidateDistanceMs < bestDistanceMs) {
                bestBucketMs = candidateBucketMs;
                bestDistanceMs = candidateDistanceMs;
            }
        }
        return bestBucketMs;
    }

    static long floorBucket(long maximumMs) {
        long result = MIN_UPDATE_INTERVAL_MS;
        for (long bucket : UPDATE_INTERVAL_BUCKETS_MS) {
            if (bucket > maximumMs) {
                break;
            }
            result = bucket;
        }
        return result;
    }

    public static long nextHigherBucket(long intervalMs) {
        long boundedIntervalMs = Math.max(MIN_UPDATE_INTERVAL_MS, intervalMs);
        for (long candidateBucketMs : UPDATE_INTERVAL_BUCKETS_MS) {
            if (candidateBucketMs > boundedIntervalMs) {
                return candidateBucketMs;
            }
        }
        return MAX_UPDATE_INTERVAL_MS;
    }
}
