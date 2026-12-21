package vibro.navigator.nav.route;

import androidx.annotation.Nullable;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.nav.guidance.NavigationArrivalConfirmation;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.route.NavigationRouteMatchContinuity.ProgressWindow;

/** Recognizes a position leaving a verified circle without treating it as a new route anchor. */
final class NavigationRoundaboutDepartureMatch {
    private static final float MAX_ACCURACY_METERS = 12f;
    private static final double MIN_POSITION_ADVANTAGE_METERS = 3.0;
    private static final double OPPOSING_ENTRY_COURSE_DEGREES = 90.0;
    private static final double MIN_CIRCLE_COURSE_DISAGREEMENT_DEGREES = 35.0;
    private static final double STRONG_CIRCLE_COURSE_DISAGREEMENT_DEGREES = 75.0;
    private static final double STRONG_COURSE_POSITION_ADVANTAGE_METERS = 0.75;

    private NavigationRoundaboutDepartureMatch() { }

    static PolylineIndex.Match resolve(GeoJsonRoute route, PolylineIndex index, NavigationLocation fix,
            PolylineIndex.Match nearest, PolylineIndex.Match retained, float accuracy, @Nullable Double course,
            @Nullable ProgressWindow window) {
        if (window == null || nearest == retained || course == null || !hasPreciseFix(fix, accuracy)
                || !positionAndCourseDisagreeWithRetainedMatch(course, nearest, retained)) {
            return retained;
        }
        // The earlier projection supplies deviation evidence, not a recovered progress anchor.
        return isLeavingCircle(route, index, window.anchor(), nearest, retained) ? nearest : retained;
    }

    private static boolean hasPreciseFix(NavigationLocation fix, float accuracy) {
        return accuracy <= MAX_ACCURACY_METERS && NavigationArrivalConfirmation.hasUsableAccuracy(fix, accuracy);
    }

    private static boolean isLeavingCircle(GeoJsonRoute route, PolylineIndex index, PolylineIndex.Match anchor,
            PolylineIndex.Match earlier, PolylineIndex.Match retained) {
        var circle = RoundaboutTraversal.verifiedTraversalAtOrAhead(route.voiceHints, index, anchor.alongTrackMeters);
        return circle != null && anchor.segmentIndex >= circle.indexInTrack
                && retained.segmentIndex >= circle.indexInTrack - 1 && earlier.segmentIndex < circle.indexInTrack;
    }

    private static boolean positionAndCourseDisagreeWithRetainedMatch(double course, PolylineIndex.Match earlier,
            PolylineIndex.Match retained) {
        double disagreement = GeoMath.angularDiffDegrees(course, retained.segmentBearingDegrees);
        double advantage = disagreement >= STRONG_CIRCLE_COURSE_DISAGREEMENT_DEGREES
                ? STRONG_COURSE_POSITION_ADVANTAGE_METERS : MIN_POSITION_ADVANTAGE_METERS;
        return earlier.distanceToTrackMeters + advantage < retained.distanceToTrackMeters
                && disagreement >= MIN_CIRCLE_COURSE_DISAGREEMENT_DEGREES
                && GeoMath.angularDiffDegrees(course, earlier.segmentBearingDegrees) >= OPPOSING_ENTRY_COURSE_DEGREES;
    }
}
