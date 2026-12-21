package vibro.navigator.nav.route;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.route.NavigationRouteArrivalApproach.Sample;
import vibro.navigator.nav.route.NavigationRouteArrivalApproach.Target;

public class NavigationArrivalCourseEvidenceTest {
    private static final LatLon DESTINATION = new LatLon(0, 0);
    private static final Target TARGET = new Target(DESTINATION, 100, 0, 0);

    @Test
    public void stoppingDoesNotEraseRepeatedOppositionOnAnAdjacentRoad() {
        var evidence = new NavigationArrivalCourseEvidence();
        assertNull(evaluate(evidence, 1_000, 8, 90.0));
        assertNull(evaluate(evidence, 4_000, 8, 90.0));
        var lost = new NavigationLocation("gps");
        lost.setTime(5_000, 5_000);
        assertNull(evidence.eligibleMatch(new Sample(lost, null, null, 8, TARGET, null, null), null, false));
        assertNull(evaluate(evidence, 7_000, 8, null));
        assertNull(evaluate(evidence, 10_000, 8, null));
        assertNotNull(evaluate(evidence, 13_000, 2, null));
    }

    @Test
    public void oneConflictingCourseDoesNotKeepAStationaryArrivalBlocked() {
        var evidence = new NavigationArrivalCourseEvidence();
        assertNull(evaluate(evidence, 1_000, 8, 90.0));
        assertNull(evaluate(evidence, 1_500, 8, 90.0));
        assertNotNull(evaluate(evidence, 4_000, 8, null));
    }

    @Test
    public void verifiedReturnOnlyRelaxesTheRetainedVetoNotTheCurrentOpposingCourse() {
        var evidence = new NavigationArrivalCourseEvidence();
        assertNull(evaluate(evidence, 1_000, 6, 90.0));
        assertNull(evaluate(evidence, 4_000, 6, 90.0, true));
        assertNotNull(evaluate(evidence, 7_000, 6, null, true));
        assertNull(evaluate(evidence, 10_000, 6, null));
    }

    private static PolylineIndex.Match evaluate(NavigationArrivalCourseEvidence evidence, long time, double distance,
            Double course) {
        return evaluate(evidence, time, distance, course, false);
    }

    private static PolylineIndex.Match evaluate(NavigationArrivalCourseEvidence evidence, long time, double distance,
            Double course, boolean verifiedReturn) {
        var fix = new NavigationLocation("gps");
        fix.setLatitude(distance / 111_320.0);
        fix.setLongitude(DESTINATION.lon);
        fix.setTime(time, time);
        fix.setAccuracy(8f);
        fix.setSpeed(course == null ? 0f : 4.2f);
        fix.setSpeedAccuracyMetersPerSecond(.2f);
        if (course != null) {
            fix.setBearing(course.floatValue());
            fix.setBearingAccuracyDegrees(7);
        }
        var match = new PolylineIndex.Match(distance, 100, 270, 0);
        return evidence.eligibleMatch(new Sample(fix, match, match, 8, TARGET, course, null), match, verifiedReturn);
    }
}
