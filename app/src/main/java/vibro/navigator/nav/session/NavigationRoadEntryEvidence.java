package vibro.navigator.nav.session;

import androidx.annotation.Nullable;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.guidance.NavigationArrivalConfirmation;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;
import vibro.navigator.nav.route.PolylineIndex;

/** A beeline can yield its turn cue before traversal of the driveway actually ends. */
final class NavigationRoadEntryEvidence {
    private static final long APPROACH_WINDOW_MS = 15_000L;
    private static final double ENTRY_REACHED_METERS = 1.0;
    private static final double APPROACH_COURSE_DEGREES = 60.0;
    private static final double MIN_PROGRESS_METERS = 0.5;
    @Nullable private LatLon entry;
    @Nullable private PolylineIndex.Match boundary;
    private long startedMs;
    private double closestDistance;

    void clear() {
        entry = null;
        boundary = null;
    }

    void begin(LatLon roadEntry, PolylineIndex.Match match, NavigationLocation fix, float accuracy, long nowMs) {
        clear();
        double distance = distanceTo(fix, roadEntry);
        if (NavigationMotionState.isFresh(fix.getElapsedRealtimeOrTimeMs(), nowMs)
                && NavigationArrivalConfirmation.hasUsableAccuracy(fix, accuracy)
                && distance > ENTRY_REACHED_METERS && distance <= NavigationArrivalConfirmation.radiusMeters(accuracy)) {
            entry = roadEntry;
            boundary = match;
            startedMs = fix.getElapsedRealtimeOrTimeMs();
            closestDistance = distance;
        }
    }

    @Nullable
    PolylineIndex.Match approachBoundary(NavigationLocation fix, float accuracy, @Nullable Double course, long nowMs) {
        return stillApproaching(fix, accuracy, course, nowMs) ? boundary : null;
    }

    private boolean stillApproaching(NavigationLocation fix, float accuracy, @Nullable Double course, long nowMs) {
        if (entry == null) {
            return false;
        }
        if (!hasFreshEntryObservation(fix, accuracy, nowMs)) {
            clear();
            return false;
        }
        double distance = distanceTo(fix, entry);
        boolean inReach = isInReach(distance, accuracy);
        boolean approaching = course == null ? distance < closestDistance - MIN_PROGRESS_METERS
                : withinEntryCourse(fix, course) && distance <= closestDistance + fix.getAccuracy();
        if (!(inReach && approaching)) {
            clear();
            return false;
        }
        closestDistance = Math.min(closestDistance, distance);
        return true;
    }

    private boolean hasFreshEntryObservation(NavigationLocation fix, float accuracy, long nowMs) {
        long measuredMs = fix.getElapsedRealtimeOrTimeMs();
        return measuredMs > startedMs && measuredMs - startedMs <= APPROACH_WINDOW_MS
                && NavigationMotionState.isFresh(measuredMs, nowMs)
                && NavigationArrivalConfirmation.hasUsableAccuracy(fix, accuracy);
    }

    private static boolean isInReach(double distance, float accuracy) {
        return distance > ENTRY_REACHED_METERS && distance <= NavigationArrivalConfirmation.radiusMeters(accuracy);
    }

    private boolean withinEntryCourse(NavigationLocation fix, double course) {
        return GeoMath.angularDiffDegrees(course, GeoMath.bearingDegrees(fix.getLatitude(), fix.getLongitude(),
                entry.lat, entry.lon)) <= APPROACH_COURSE_DEGREES;
    }

    private static double distanceTo(NavigationLocation fix, LatLon target) {
        return GeoMath.distanceMeters(fix.getLatitude(), fix.getLongitude(), target.lat, target.lon);
    }
}
