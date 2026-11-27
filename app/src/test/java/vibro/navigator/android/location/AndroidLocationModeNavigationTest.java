package vibro.navigator.android.location;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.content.Intent;
import android.location.Location;
import android.location.LocationManager;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLocationManager;
import org.robolectric.shadows.ShadowToast;

import java.time.Duration;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicReference;

import vibro.navigator.R;
import vibro.navigator.android.intent.AndroidNavigationRequestIntentContract;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.model.NavPauseStatus.LocationAvailability;
import vibro.navigator.nav.model.NavState;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.model.NavigationRoutingMode;
import vibro.navigator.nav.service.NavigationService;
import vibro.navigator.nav.service.NavigationServiceBinder;
import vibro.navigator.settings.AppSettings;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AndroidLocationModeNavigationTest {
    private final Application app = ApplicationProvider.getApplicationContext();
    private final ShadowLocationManager location = shadowOf(app.getSystemService(LocationManager.class));

    @Test
    public void switchPausesTheServiceAndOnlyANewUsableFixResumesGuidance() {
        prepareLocation();
        var controller = Robolectric.buildService(NavigationService.class).create();
        try {
            var state = new AtomicReference<NavState>();
            var binder = start(controller.get(), state);
            deliverFix(SystemClock.elapsedRealtimeNanos(), 5);
            assertFalse(binder.isPaused());

            long oldFixTime = SystemClock.elapsedRealtimeNanos();
            setLocation(false);
            assertTrue(binder.isPaused());
            assertFalse(binder.resume());
            assertEquals(LocationAvailability.DISABLED, state.get().pauseStatus.locationAvailability);
            assertEquals(app.getString(R.string.nav_turn_on_location_to_resume), ShadowToast.getTextOfLatestToast());
            controller.get().onStartCommand(new Intent(NavigationService.ACTION_RECOVER_LOCATION), 0, 2);
            assertTrue(binder.isNavigationStarted());

            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
            setLocation(true);
            assertEquals(LocationAvailability.WAITING, state.get().pauseStatus.locationAvailability);
            deliverFix(oldFixTime, 5);
            assertTrue(binder.isPaused());
            deliverFix(SystemClock.elapsedRealtimeNanos(), 100);
            assertTrue(binder.isPaused());

            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
            deliverFix(SystemClock.elapsedRealtimeNanos(), 5);
            assertFalse(binder.isPaused());
            assertEquals(LocationAvailability.AVAILABLE, state.get().pauseStatus.locationAvailability);
        } finally {
            controller.destroy();
        }
    }

    @Test
    public void restoreDoesNotResumeAManualPause() {
        prepareLocation();
        var controller = Robolectric.buildService(NavigationService.class).create();
        try {
            var state = new AtomicReference<NavState>();
            var binder = start(controller.get(), state);
            binder.pause();
            setLocation(false);
            assertFalse(binder.resume());
            setLocation(true);
            assertTrue(binder.isPaused());
            assertEquals(LocationAvailability.AVAILABLE, state.get().pauseStatus.locationAvailability);
            assertTrue(binder.resume());
            assertFalse(binder.isPaused());
        } finally {
            controller.destroy();
        }
    }

    @Test
    @Config(sdk = 26)
    @SuppressWarnings("deprecation") // Verify the legacy master setting independently of provider state.
    public void legacyLocationModeUsesTheMasterSetting() {
        var monitor = new AndroidLocationModeMonitor(app, () -> { });
        Settings.Secure.putInt(app.getContentResolver(), Settings.Secure.LOCATION_MODE,
                Settings.Secure.LOCATION_MODE_OFF);
        assertFalse(monitor.isEnabled());
        Settings.Secure.putInt(app.getContentResolver(), Settings.Secure.LOCATION_MODE,
                Settings.Secure.LOCATION_MODE_SENSORS_ONLY);
        assertTrue(monitor.isEnabled());
    }

    private void prepareLocation() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION);
        AppSettings.setFusedLocationEnabled(app, false);
        location.setLocationEnabled(true);
        location.setProviderEnabled(LocationManager.GPS_PROVIDER, true);
    }

    private NavigationServiceBinder start(NavigationService service, AtomicReference<NavState> state) {
        Intent start = new Intent(NavigationService.ACTION_START);
        AndroidNavigationRequestIntentContract.putInto(start, new NavigationRequest(NavigationRoutingMode.STRAIGHT_LINE,
                null, "Destination", new LatLon(48.02, 16.02), Collections.emptyList()));
        service.onStartCommand(start, 0, 1);
        var binder = (NavigationServiceBinder) service.onBind(new Intent());
        binder.setNavigationUiVisible(true);
        binder.registerListener(state::set);
        return binder;
    }

    private void setLocation(boolean enabled) {
        location.setLocationEnabled(enabled);
        app.sendBroadcast(new Intent(LocationManager.MODE_CHANGED_ACTION));
        shadowOf(Looper.getMainLooper()).idle();
    }

    private void deliverFix(long measuredAtNanos, float accuracy) {
        var fix = new Location(LocationManager.GPS_PROVIDER);
        fix.setLatitude(48.0);
        fix.setLongitude(16.0);
        fix.setAccuracy(accuracy);
        fix.setTime(System.currentTimeMillis());
        fix.setElapsedRealtimeNanos(measuredAtNanos);
        location.simulateLocation(fix);
        shadowOf(Looper.getMainLooper()).idle();
    }
}
