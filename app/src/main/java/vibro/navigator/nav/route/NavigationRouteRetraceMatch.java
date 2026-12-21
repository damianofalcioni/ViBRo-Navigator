package vibro.navigator.nav.route;

import androidx.annotation.Nullable;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.route.NavigationRouteMatchContinuity.ProgressWindow;
import vibro.navigator.nav.route.NavigationRouteMatchContinuity.SegmentBounds;

/** Disambiguates the two directions of a road that the route deliberately retraces. */
final class NavigationRouteRetraceMatch {
    private static final double MAX_SHARED_ROAD_METERS = 1.0;
    private static final double OPPOSING_COURSE_DEGREES = 135.0;
    private static final double ALIGNED_COURSE_DEGREES = 30.0;
    private static final double CORNER_COURSE_DEGREES = 90.0;

    private NavigationRouteRetraceMatch() { }

    static boolean prefersNearest(GeoJsonRoute route, PolylineIndex index, PolylineIndex.Match nearest,
            PolylineIndex.Match local, @Nullable ProgressWindow window, @Nullable Double course) {
        return nearest != local && course != null && window != null
                && GeoMath.angularDiffDegrees(course, local.segmentBearingDegrees) > CORNER_COURSE_DEGREES
                && isForwardMatch(window, course, nearest)
                && isPlannedRetrace(route, index, local, nearest);
    }

    @Nullable
    static PolylineIndex.Match find(GeoJsonRoute route, PolylineIndex index, LatLon position,
            PolylineIndex.Match nearest, @Nullable ProgressWindow window, SegmentBounds bounds, @Nullable Double course) {
        if (course == null || window == null
                || GeoMath.angularDiffDegrees(course, nearest.segmentBearingDegrees) <= CORNER_COURSE_DEGREES) {
            return null;
        }
        int first = window.firstSegment(index, bounds.first());
        int last = window.lastSegment(index, bounds);
        for (int i = first; i <= last; i++) {
            var candidate = index.findBestMatchInRange(position, i, i);
            if (isForwardMatch(window, course, candidate)
                    && isPlannedRetrace(route, index, nearest, candidate)) {
                return candidate;
            }
        }
        return null;
    }

    static boolean isPlannedRetrace(GeoJsonRoute route, PolylineIndex index,
            PolylineIndex.Match nearest, PolylineIndex.Match candidate) {
        return GeoMath.angularDiffDegrees(candidate.segmentBearingDegrees, nearest.segmentBearingDegrees)
                        >= OPPOSING_COURSE_DEGREES
                && projectionsOverlap(index, nearest, candidate)
                && hasPlannedReversal(route, nearest.segmentIndex, candidate.segmentIndex);
    }

    private static boolean isForwardMatch(ProgressWindow window, double course, @Nullable PolylineIndex.Match candidate) {
        return candidate != null && window.contains(candidate)
                && candidate.alongTrackMeters + MAX_SHARED_ROAD_METERS >= window.anchor().alongTrackMeters
                && supportsCourse(candidate, window.anchor(), course);
    }

    private static boolean supportsCourse(PolylineIndex.Match candidate, PolylineIndex.Match anchor, double course) {
        double alignment = GeoMath.angularDiffDegrees(course, candidate.segmentBearingDegrees);
        // A slow movement-derived course can be noisy after the apex. A recent match on
        // the same travel direction and forward reach support the ordinary bearing tolerance.
        // A fix at the next corner can still report the course of the road leading into it.
        return alignment <= ALIGNED_COURSE_DEGREES
                || (NavigationRouteBearingAmbiguity.headingMatches(course, candidate.segmentBearingDegrees)
                        && GeoMath.angularDiffDegrees(anchor.segmentBearingDegrees, candidate.segmentBearingDegrees)
                                <= ALIGNED_COURSE_DEGREES)
                || (alignment <= CORNER_COURSE_DEGREES && candidate.segmentIndex == anchor.segmentIndex + 1
                        && GeoMath.angularDiffDegrees(course, anchor.segmentBearingDegrees) <= ALIGNED_COURSE_DEGREES);
    }

    private static boolean projectionsOverlap(PolylineIndex index, PolylineIndex.Match nearest,
            PolylineIndex.Match candidate) {
        LatLon before = index.pointAtDistance(nearest.alongTrackMeters);
        LatLon after = index.pointAtDistance(candidate.alongTrackMeters);
        return before != null && after != null
                && GeoMath.distanceMeters(before.lat, before.lon, after.lat, after.lon) <= MAX_SHARED_ROAD_METERS;
    }

    private static boolean hasPlannedReversal(GeoJsonRoute route, int firstSegment, int secondSegment) {
        int first = Math.min(firstSegment, secondSegment);
        int last = Math.max(firstSegment, secondSegment);
        for (VoiceHint hint : route.voiceHints) {
            if (hint.indexInTrack > first && hint.indexInTrack <= last && hint.isUTurn()) {
                return true;
            }
        }
        return false;
    }
}
