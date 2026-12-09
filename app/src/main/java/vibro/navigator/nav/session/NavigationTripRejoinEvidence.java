package vibro.navigator.nav.session;

import androidx.annotation.Nullable;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.nav.location.NavigationLocation;

/** Groups rapid fixes into independently timed legs with a corroborated GPS course. */
final class NavigationTripRejoinEvidence {
    private static final long INDEPENDENT_LEG_MS = 2_000L;
    private static final long MIN_RAPID_LEG_MS = 750L;
    private static final long MIN_RAPID_SPAN_MS = 2_500L;
    private static final double COURSE_TOLERANCE_DEGREES = 30;
    private static final double MAX_TURN_DEGREES = 100;
    private static final double MIN_NET_PROGRESS_FRACTION = 0.9;
    private static final double MIN_TURN_PROGRESS_FRACTION = 0.7;

    private final NavigationGpsBearingTrustPolicy bearingTrust = new NavigationGpsBearingTrustPolicy();
    @Nullable private NavigationLocation first;
    @Nullable private NavigationLocation middle;
    private double pathMeters;
    private int connectors;
    private boolean turning;
    private boolean eligible = true;

    void reset() {
        first = null;
        middle = null;
        pathMeters = 0;
        connectors = 0;
        turning = false;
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
        turning |= GeoMath.angularDiffDegrees(first.getBearing(), current.getBearing()) > COURSE_TOLERANCE_DEGREES;
        connectors++;
        pathMeters += previous.distanceTo(current);
        if (middle == null && span(first, current) >= MIN_RAPID_LEG_MS && clearsUncertainty(first, current)) {
            middle = new NavigationLocation(current);
        }
    }

    boolean confirms(NavigationLocation last) {
        if (!eligible || first == null || middle == null || !hasIndependentLegs(last) || !clearsUncertainty(middle, last)) {
            return false;
        }
        double net = first.distanceTo(last);
        double requiredProgress = turning ? MIN_TURN_PROGRESS_FRACTION : MIN_NET_PROGRESS_FRACTION;
        return net >= pathMeters * requiredProgress
                && net >= Math.max(first.distanceTo(middle), middle.distanceTo(last));
    }

    private boolean hasIndependentLegs(NavigationLocation last) {
        return (span(first, middle) >= INDEPENDENT_LEG_MS && span(middle, last) >= INDEPENDENT_LEG_MS)
                || (connectors >= 3 && span(first, last) >= MIN_RAPID_SPAN_MS && span(middle, last) >= MIN_RAPID_LEG_MS);
    }

    private boolean followsCourse(NavigationLocation start, NavigationLocation end) {
        Double incoming = bearingTrust.trustedNativeCourseDegrees(start);
        Double outgoing = bearingTrust.trustedNativeCourseDegrees(end);
        if (incoming == null || outgoing == null) {
            return false;
        }
        double turn = GeoMath.angularDiffDegrees(incoming, outgoing);
        double bearing = start.bearingTo(end);
        // A connector through a turn can follow any course swept between the endpoint readings.
        double deviation = GeoMath.angularDiffDegrees(bearing, incoming) + GeoMath.angularDiffDegrees(bearing, outgoing);
        return turn <= MAX_TURN_DEGREES && deviation <= turn + 2 * COURSE_TOLERANCE_DEGREES;
    }

    private static boolean clearsUncertainty(NavigationLocation start, NavigationLocation end) {
        return start.distanceTo(end) > NavigationScheduledTripInterval.positionUncertainty(start, end);
    }

    private static long span(NavigationLocation start, NavigationLocation end) {
        return end.getElapsedRealtimeMs() - start.getElapsedRealtimeMs();
    }
}
