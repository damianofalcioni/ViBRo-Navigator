package vibro.navigator.nav.route;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.route.NavigationRouteArrivalApproach.Sample;
import vibro.navigator.nav.route.NavigationRouteArrivalApproach.Target;
import vibro.navigator.nav.route.NavigationRouteMatchContinuity.ProgressWindow;

public class NavigationArrivalReturnEvidenceTest {
    private static final Target TARGET = new Target(new LatLon(0, 0), 100, 0, 2);
    private static final double METERS_PER_DEGREE = 111_320.0;
    private static final String GPS = "gps";

    @Test
    public void verifiedReturnWorksWithAClampedEndpointAndDoesNotNeedExactCenterline() {
        var evidence = afterPass();
        assertFalse(observe(evidence, GPS, 8_000, 6, 5, 270.0, 2));
        assertTrue(observe(evidence, GPS, 11_000, 1, 5.5, null, 2));
        assertTrue(observe(evidence, GPS, 14_000, 0, 4.5, null, 2));
    }

    @Test
    public void turningAroundBeforeTheAddressDoesNotEstablishAPass() {
        var evidence = new NavigationArrivalReturnEvidence();
        assertFalse(observe(evidence, GPS, 2_000, -10, 5, 90.0, 2));
        assertFalse(observe(evidence, GPS, 5_000, -1, 5, 90.0, 2));
        assertFalse(observe(evidence, GPS, 8_000, -5, 5, 270.0, 2));
        assertFalse(observe(evidence, GPS, 11_000, -5, 5, null, 2));
    }

    @Test
    public void aLaneChangeOrACompetingEarlierRoadLosesTheEvidence() {
        var laneChange = afterPass();
        assertFalse(observe(laneChange, GPS, 8_000, 6, -2, 270.0, 2));
        assertFalse(observe(laneChange, GPS, 11_000, 0, -2, null, 2));
        var earlierRoad = afterPass();
        assertFalse(observe(earlierRoad, GPS, 8_000, 6, 6, 270.0, 0));
        assertFalse(observe(earlierRoad, GPS, 11_000, 0, 6, null, 2));
    }

    @Test
    public void aGapOrProviderChangeCannotSupplyTheMissingReturn() {
        assertFalse(observe(afterPass(), GPS, 16_000, 0, 5, null, 2));
        assertFalse(observe(afterPass(), "other", 8_000, 0, 5, null, 2));
    }

    private static NavigationArrivalReturnEvidence afterPass() {
        var evidence = new NavigationArrivalReturnEvidence();
        assertFalse(observe(evidence, GPS, 2_000, -10, 5, 90.0, 2));
        assertFalse(observe(evidence, GPS, 5_000, 15, 5, 90.0, 2));
        return evidence;
    }

    private static boolean observe(NavigationArrivalReturnEvidence evidence, String provider, long time, double along,
            double side, Double course, int nearestSegment) {
        var fix = new NavigationLocation(provider);
        fix.setTime(time, time);
        fix.setLatitude(side / METERS_PER_DEGREE);
        fix.setLongitude(along / METERS_PER_DEGREE);
        fix.setAccuracy(6);
        fix.setSpeed(course == null ? 0f : 4.2f);
        fix.setSpeedAccuracyMetersPerSecond(.2f);
        var match = new PolylineIndex.Match(Math.hypot(side, Math.max(0, along)), 100 + Math.min(along, 0), 90, 2);
        var nearest = nearestSegment == 2 ? match : new PolylineIndex.Match(1, 35, 270, nearestSegment);
        var window = new ProgressWindow(new PolylineIndex.Match(5, 84, 90, 2), 20);
        return evidence.observesReturn(new Sample(fix, nearest, match, 6, TARGET, course, window), match);
    }
}
