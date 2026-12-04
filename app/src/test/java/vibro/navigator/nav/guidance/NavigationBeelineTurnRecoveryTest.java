package vibro.navigator.nav.guidance;

import static org.junit.Assert.assertEquals;
import static vibro.navigator.nav.location.NavigationLocationProviders.GPS_PROVIDER;

import org.junit.Test;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.location.NavigationLocation;

public class NavigationBeelineTurnRecoveryTest {
    @Test
    public void aSingleFastPositionIntervalDoesNotRaiseTheRecoverySpeed() {
        var recovery = new NavigationBeelineTurnRecovery();
        var target = new LatLon(0, .001);
        recovery.record(target, fix(10_000, .0006), false, 10_000);
        recovery.record(target, fix(14_000, .00077), false, 14_000);
        recovery.preserve();

        assertEquals(0f, recovery.speedAtHandoff(target, fix(18_000, .00094), 0f, false, true, 18_000), 0f);
    }

    @Test
    public void recentBackwardProgressInvalidatesOlderApproachSpeed() {
        var recovery = new NavigationBeelineTurnRecovery();
        var target = new LatLon(0, .002);
        recovery.record(target, fix(10_000, .00080), false, 10_000);
        recovery.record(target, fix(12_000, .00089), false, 12_000);
        recovery.record(target, fix(14_000, .00098), false, 14_000);
        recovery.record(target, fix(16_000, .00120), false, 16_000);
        recovery.record(target, fix(18_000, .00111), false, 18_000);
        recovery.preserve();

        assertEquals(0f, recovery.speedAtHandoff(target, fix(22_000, .00128), 0f, false, true, 22_000), 0f);
    }

    private static NavigationLocation fix(long timeMs, double longitude) {
        var fix = new NavigationLocation(GPS_PROVIDER);
        fix.setTime(timeMs, timeMs);
        fix.setLatitude(0);
        fix.setLongitude(longitude);
        fix.setAccuracy(3);
        return fix;
    }
}
