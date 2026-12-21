package vibro.navigator.nav.route;

import androidx.annotation.Nullable;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.guidance.NavigationArrivalConfirmation;
import vibro.navigator.nav.guidance.NavigationRouteProgressTracker;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.route.NavigationRouteMatchContinuity.ProgressWindow;
import vibro.navigator.nav.route.NavigationRouteMatchContinuity.SegmentBounds;

/** Corroborates a nearer road being travelled opposite to its later occurrence in the route. */
final class NavigationOpposingRoadEvidence {
    private static final long EVIDENCE_MS = NavigationRouteProgressTracker.MAX_DIRECTION_PROGRESS_SAMPLE_AGE_MS;
    private static final double ROAD_FIT_METERS = 3.0;
    private static final double MIN_BACKWARD_PROGRESS_METERS = 2.0;
    private static final double ALIGNED_DEGREES = 30.0;
    private static final double REVERSED_DEGREES = 135.0;
    @Nullable private Observation candidate;
    @Nullable private Observation confirmed;
    private float bearingAccuracy = Float.MAX_VALUE;

    void reset() {
        candidate = null;
        confirmed = null;
        bearingAccuracy = Float.MAX_VALUE;
    }

    void clearCandidate() {
        candidate = null;
    }

    boolean isVerifying() {
        return candidate != null;
    }

    boolean corroborates(NavigationLocation fix, PolylineIndex.Match nearest, PolylineIndex.Match local,
            @Nullable Double course, float accuracy, float preciseAccuracy) {
        if (!favorsOpposingRoad(nearest, local, course)) {
            candidate = null;
            return false;
        }
        // Accumulate slow travel across rapid fixes. Coarser fixes require longer, stronger evidence.
        var reach = candidate == null ? null : candidate.window(fix);
        if (reach == null || !reach.contains(nearest) || nearest.alongTrackMeters > reach.anchor().alongTrackMeters) {
            candidate = new Observation(new NavigationLocation(fix), nearest);
            return false;
        }
        double progress = reach.anchor().alongTrackMeters - nearest.alongTrackMeters;
        float uncertainty = Math.max(accuracy, candidate.fix.getAccuracy());
        if (!persists(fix.getElapsedRealtimeOrTimeMs() - candidate.fix.getElapsedRealtimeOrTimeMs(), progress,
                uncertainty, preciseAccuracy)) {
            return false;
        }
        confirmed = new Observation(new NavigationLocation(fix), nearest);
        candidate = null;
        return true;
    }

    private static boolean favorsOpposingRoad(PolylineIndex.Match nearest, PolylineIndex.Match local,
            @Nullable Double course) {
        return course != null && reverses(nearest, course) && nearest != local
                && local.distanceToTrackMeters - nearest.distanceToTrackMeters > ROAD_FIT_METERS
                && GeoMath.angularDiffDegrees(course, local.segmentBearingDegrees) <= ALIGNED_DEGREES;
    }

    private static boolean persists(long gapMs, double progress, float accuracy, float preciseAccuracy) {
        return accuracy <= preciseAccuracy ? progress >= MIN_BACKWARD_PROGRESS_METERS
                : gapMs >= 2_000L && progress >= accuracy / 2.0;
    }

    void updateBearingSupport(PolylineIndex index, NavigationLocation fix, @Nullable NavigationLocation raw,
            PolylineIndex.Match match, @Nullable Double course) {
        bearingAccuracy = Float.MAX_VALUE;
        if (!continuesOpposingRoad(fix, match, course)) {
            confirmed = null;
        } else if (raw != null && NavigationArrivalConfirmation.hasUsableAccuracy(raw, raw.getAccuracy())
                && rawAgreesWithRoad(index, raw, match)) {
            // Correct position-only filters can remain much coarser than their selected observations.
            // Only the bearing gate may use this supported accuracy; the off-track corridor is unchanged.
            confirmed = new Observation(new NavigationLocation(fix), match);
            bearingAccuracy = raw.getAccuracy();
        }
    }

    private boolean continuesOpposingRoad(NavigationLocation fix, PolylineIndex.Match match, @Nullable Double course) {
        if (confirmed == null || !reverses(match, course) || match.distanceToTrackMeters > ROAD_FIT_METERS) {
            return false;
        }
        if (fix.getElapsedRealtimeOrTimeMs() == confirmed.fix.getElapsedRealtimeOrTimeMs()) {
            return match == confirmed.match;
        }
        var reach = confirmed.window(fix);
        return reach != null && reach.contains(match) && match.alongTrackMeters < reach.anchor().alongTrackMeters;
    }

    static boolean hasNearbyOpposingRoad(PolylineIndex index, @Nullable NavigationLocation raw,
            PolylineIndex.Match resolved, SegmentBounds bounds, float accuracy) {
        if (raw == null || !NavigationArrivalConfirmation.hasUsableAccuracy(raw, accuracy)) {
            return false;
        }
        var position = new LatLon(raw.getLatitude(), raw.getLongitude());
        var nearest = index.match(position, resolved.segmentIndex);
        if (nearest == null || nearest.segmentIndex < bounds.first() || nearest.segmentIndex > bounds.last()
                || GeoMath.angularDiffDegrees(nearest.segmentBearingDegrees, resolved.segmentBearingDegrees) < REVERSED_DEGREES) {
            return false;
        }
        var local = index.findBestMatchInRange(position, resolved.segmentIndex, resolved.segmentIndex);
        // Only request verification; a selected fix cannot itself confirm departure or re-anchor progress.
        return local != null && nearest.distanceToTrackMeters <= accuracy / 2.0 + 1.0
                && local.distanceToTrackMeters - nearest.distanceToTrackMeters > 1.0;
    }

    double bearingAccuracy(double filteredAccuracy) {
        return Math.min(filteredAccuracy, bearingAccuracy);
    }

    private static boolean rawAgreesWithRoad(PolylineIndex index, NavigationLocation raw, PolylineIndex.Match match) {
        var position = new LatLon(raw.getLatitude(), raw.getLongitude());
        var rawMatch = index.findBestMatchInRange(position, match.segmentIndex, match.segmentIndex);
        return rawMatch != null && rawMatch.distanceToTrackMeters <= ROAD_FIT_METERS;
    }

    private static boolean reverses(PolylineIndex.Match match, @Nullable Double course) {
        return course != null && GeoMath.angularDiffDegrees(course, match.segmentBearingDegrees) >= REVERSED_DEGREES;
    }

    private record Observation(NavigationLocation fix, PolylineIndex.Match match) {
        @Nullable ProgressWindow window(NavigationLocation next) {
            return ProgressWindow.between(fix, match, next, ROAD_FIT_METERS, EVIDENCE_MS, 0.0);
        }
    }
}
