package vibro.navigator.nav.session;

import androidx.annotation.Nullable;

import vibro.navigator.nav.location.NavigationLocation;

/** Groups rapid fixes into independently timed legs with trustworthy forward course. */
final class NavigationTripRejoinEvidence {
    private static final long INDEPENDENT_LEG_MS = 2_000L;
    private static final double COURSE_TOLERANCE_DEGREES = 30;
    private static final double MIN_NET_PROGRESS_FRACTION = 0.9;

    private final NavigationGpsBearingTrustPolicy bearingTrust = new NavigationGpsBearingTrustPolicy();
    @Nullable private NavigationLocation first;
    @Nullable private NavigationLocation middle;
    private double pathMeters;
    private boolean eligible = true;

    void reset() {
        first = null;
        middle = null;
        pathMeters = 0;
        eligible = true;
    }

    void record(NavigationLocation previous, NavigationLocation current) {
        eligible = eligible && span(previous, current) <= INDEPENDENT_LEG_MS && followsCourse(previous, current);
        if (!eligible) {
            return;
        }
        if (first == null) {
            first = previous;
        }
        pathMeters += previous.distanceTo(current);
        if (middle == null && span(first, current) >= INDEPENDENT_LEG_MS) {
            middle = new NavigationLocation(current);
        }
    }

    boolean confirms(NavigationLocation last) {
        return eligible && first != null && middle != null && span(middle, last) >= INDEPENDENT_LEG_MS
                && clearsUncertainty(first, middle) && clearsUncertainty(middle, last)
                && first.distanceTo(last) >= pathMeters * MIN_NET_PROGRESS_FRACTION;
    }

    private boolean followsCourse(NavigationLocation start, NavigationLocation end) {
        double bearing = start.bearingTo(end);
        return bearingTrust.agreesWithNativeCourse(start, bearing, COURSE_TOLERANCE_DEGREES)
                && bearingTrust.agreesWithNativeCourse(end, bearing, COURSE_TOLERANCE_DEGREES);
    }

    private static boolean clearsUncertainty(NavigationLocation start, NavigationLocation end) {
        return start.distanceTo(end) > NavigationScheduledTripInterval.positionUncertainty(start, end);
    }

    private static long span(NavigationLocation start, NavigationLocation end) {
        return end.getElapsedRealtimeMs() - start.getElapsedRealtimeMs();
    }
}
