package vibro.navigator.nav.guidance;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;

public final class RouteTimeEstimator {

    static final double MIN_LIVE_SPEED_METERS_PER_SECOND = 0.2;

    private RouteTimeEstimator() {
    }

    @Nullable
    public static Double estimateSecondsToTrackPoint(
            @NonNull GeoJsonRoute route,
            @NonNull PolylineIndex polylineIndex,
            double alongTrackMeters,
            int currentSegmentIndex,
            int trackPointIndex,
            float speedMps
    ) {
        if (trackPointIndex < 0 || trackPointIndex >= route.track.size()) {
            return null;
        }
        return estimateSecondsToAlongTrack(
                route,
                polylineIndex,
                alongTrackMeters,
                currentSegmentIndex,
                polylineIndex.distanceAtPointIndex(trackPointIndex),
                speedMps
        );
    }

    @Nullable
    public static Double estimateSecondsBetweenTrackPoints(
            @NonNull GeoJsonRoute route,
            @NonNull PolylineIndex polylineIndex,
            int startTrackPointIndex,
            int endTrackPointIndex
    ) {
        if (startTrackPointIndex < 0
                || endTrackPointIndex < startTrackPointIndex
                || endTrackPointIndex >= route.track.size()) {
            return null;
        }
        return estimateSecondsBetweenAlongTrack(
                route,
                polylineIndex,
                polylineIndex.distanceAtPointIndex(startTrackPointIndex),
                polylineIndex.distanceAtPointIndex(endTrackPointIndex)
        );
    }

    @Nullable
    public static Double estimateSecondsToAlongTrack(
            @NonNull GeoJsonRoute route,
            @NonNull PolylineIndex polylineIndex,
            double alongTrackMeters,
            int currentSegmentIndex,
            double targetAlongTrackMeters,
            float speedMps
    ) {
        return estimateSecondsToAlongTrack(
                route,
                polylineIndex,
                alongTrackMeters,
                currentSegmentIndex,
                targetAlongTrackMeters,
                RouteMotionEstimate.speedOnly(speedMps)
        );
    }

    @Nullable
    public static Double estimateSecondsToAlongTrack(
            @NonNull GeoJsonRoute route,
            @NonNull PolylineIndex polylineIndex,
            double alongTrackMeters,
            int currentSegmentIndex,
            double targetAlongTrackMeters,
            @NonNull RouteMotionEstimate motionEstimate
    ) {
        double totalLengthMeters = polylineIndex.totalLengthMeters();
        double clampedAlongTrackMeters = clampAlongTrackMeters(alongTrackMeters, totalLengthMeters);
        double clampedTargetAlongTrackMeters = clampAlongTrackMeters(targetAlongTrackMeters, totalLengthMeters);
        if (clampedTargetAlongTrackMeters <= clampedAlongTrackMeters) {
            return 0.0;
        }

        double currentSegmentEndAlongTrackMeters = resolveCurrentSegmentEndAlongTrackMeters(
                polylineIndex,
                currentSegmentIndex,
                totalLengthMeters
        );
        if (currentSegmentEndAlongTrackMeters <= clampedAlongTrackMeters
                || !hasUsableLiveSpeed(motionEstimate)) {
            return estimateSecondsBetweenAlongTrack(route, polylineIndex,
                    clampedAlongTrackMeters, clampedTargetAlongTrackMeters);
        }

        double liveSegmentTargetAlongTrackMeters = Math.min(
                clampedTargetAlongTrackMeters,
                currentSegmentEndAlongTrackMeters
        );
        double currentSegmentSeconds = CurrentSegmentTimeEstimator.estimateSeconds(
                liveSegmentTargetAlongTrackMeters - clampedAlongTrackMeters,
                motionEstimate
        );
        if (clampedTargetAlongTrackMeters <= currentSegmentEndAlongTrackMeters) {
            return Math.max(0.0, currentSegmentSeconds);
        }

        Double laterSegmentsSeconds = estimateSecondsBetweenAlongTrack(
                route,
                polylineIndex,
                currentSegmentEndAlongTrackMeters,
                clampedTargetAlongTrackMeters
        );
        if (laterSegmentsSeconds != null) {
            return Math.max(0.0, currentSegmentSeconds) + laterSegmentsSeconds;
        }
        return estimateSecondsBetweenAlongTrack(route, polylineIndex,
                clampedAlongTrackMeters, clampedTargetAlongTrackMeters);
    }

    private static boolean hasUsableLiveSpeed(@NonNull RouteMotionEstimate motionEstimate) {
        return motionEstimate.hasUsableSpeed(MIN_LIVE_SPEED_METERS_PER_SECOND);
    }

    @Nullable
    static Double estimateSecondsBetweenAlongTrack(
            @NonNull GeoJsonRoute route,
            @NonNull PolylineIndex polylineIndex,
            double startAlongTrackMeters,
            double endAlongTrackMeters
    ) {
        double totalLengthMeters = polylineIndex.totalLengthMeters();
        double clampedStartAlongTrackMeters = clampAlongTrackMeters(startAlongTrackMeters, totalLengthMeters);
        double clampedEndAlongTrackMeters = clampAlongTrackMeters(endAlongTrackMeters, totalLengthMeters);
        if (clampedEndAlongTrackMeters <= clampedStartAlongTrackMeters) {
            return 0.0;
        }

        Double trackTimeSeconds = estimateSecondsFromTrackTimes(
                route,
                polylineIndex,
                clampedStartAlongTrackMeters,
                clampedEndAlongTrackMeters
        );
        if (trackTimeSeconds != null) {
            return trackTimeSeconds;
        }
        return estimateSecondsForDistance(
                route,
                polylineIndex,
                clampedEndAlongTrackMeters - clampedStartAlongTrackMeters
        );
    }

    private static double clampAlongTrackMeters(double alongTrackMeters, double totalLengthMeters) {
        return Math.max(0.0, Math.min(alongTrackMeters, totalLengthMeters));
    }

    private static double resolveCurrentSegmentEndAlongTrackMeters(
            @NonNull PolylineIndex polylineIndex,
            int currentSegmentIndex,
            double totalLengthMeters
    ) {
        if (currentSegmentIndex < 0) {
            return -1.0;
        }
        return clampAlongTrackMeters(
                polylineIndex.distanceAtPointIndex(currentSegmentIndex + 1),
                totalLengthMeters
        );
    }

    @Nullable
    private static Double estimateSecondsForDistance(
            @NonNull GeoJsonRoute route,
            @NonNull PolylineIndex polylineIndex,
            double remainingMeters
    ) {
        double totalLengthMeters = polylineIndex.totalLengthMeters();
        if (route.totalTimeSeconds > 0.0 && totalLengthMeters > 0.0) {
            return route.totalTimeSeconds * (remainingMeters / totalLengthMeters);
        }
        return null;
    }

    @Nullable
    private static Double estimateSecondsFromTrackTimes(
            @NonNull GeoJsonRoute route,
            @NonNull PolylineIndex polylineIndex,
            double startAlongTrackMeters,
            double endAlongTrackMeters
    ) {
        double startTimeSeconds = interpolateTimeAtAlongTrack(route, polylineIndex, startAlongTrackMeters);
        double endTimeSeconds = interpolateTimeAtAlongTrack(route, polylineIndex, endAlongTrackMeters);
        if (!Double.isFinite(startTimeSeconds) || !Double.isFinite(endTimeSeconds)) {
            return null;
        }
        return Math.max(0.0, endTimeSeconds - startTimeSeconds);
    }

    private static double interpolateTimeAtAlongTrack(
            @NonNull GeoJsonRoute route,
            @NonNull PolylineIndex polylineIndex,
            double alongTrackMeters
    ) {
        // Use the first qualifying segment, including at a run of co-located points.
        int end = Math.max(1, polylineIndex.firstPointAtOrAfterDistance(alongTrackMeters));
        if (!route.hasTrackTimingThrough(end)) {
            return Double.NaN;
        }
        return interpolateTimeInSegment(
                alongTrackMeters,
                polylineIndex.distanceAtPointIndex(end - 1),
                polylineIndex.distanceAtPointIndex(end),
                route.timesSeconds.get(end - 1),
                route.timesSeconds.get(end)
        );
    }

    private static double interpolateTimeInSegment(
            double alongTrackMeters,
            double segmentStartMeters,
            double segmentEndMeters,
            double startTimeSeconds,
            double endTimeSeconds
    ) {
        double segmentDistanceMeters = segmentEndMeters - segmentStartMeters;
        if (segmentDistanceMeters <= 0.0) {
            return endTimeSeconds;
        }
        double ratio = (alongTrackMeters - segmentStartMeters) / segmentDistanceMeters;
        return startTimeSeconds + ratio * (endTimeSeconds - startTimeSeconds);
    }
}
