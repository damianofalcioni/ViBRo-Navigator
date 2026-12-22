package vibro.navigator.android.location;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Intent;
import android.location.Location;
import android.location.LocationManager;
import android.os.Looper;
import android.os.SystemClock;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLocationManager;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.shadows.ShadowToast;

import java.time.Duration;
import java.util.List;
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
import vibro.navigator.settings.AppNotificationSettings;
import vibro.navigator.settings.AppSettings;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AndroidLocationModeNavigationTest {
    private final Application app = ApplicationProvider.getApplicationContext();
    private final ShadowLocationManager location = shadowOf(app.getSystemService(LocationManager.class));

    @Test
    public void ongoingInstructionUpdatesWithoutUiOrTransientAlerts() {
        prepareLocation();
        AppNotificationSettings.setNavigationNotificationsEnabled(app, false);
        var controller = Robolectric.buildService(NavigationService.class).create();
        try {
            var service = controller.get();
            var binder = startService(service, new LatLon(48.002, 16.004), List.of(new LatLon(48.001, 16.002)));
            assertEquals(service.getString(R.string.nav_waiting_for_location_title), ongoingTitle());
            assertNull(ongoingNotification().extras.getCharSequence(Notification.EXTRA_TEXT));
            assertNull(ongoingNotification().extras.getCharSequence(Notification.EXTRA_BIG_TEXT));

            deliverMovingFix(16.0);
            String first = assertOngoingDirectionLines(binder);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3));
            deliverMovingFix(16.0005);
            String updated = assertOngoingDirectionLines(binder);
            assertNotEquals(first, updated);
            assertFalse(updated.contains(service.getString(R.string.nav_status_unavailable)));

            var manager = app.getSystemService(NotificationManager.class);
            manager.cancel(NavigationService.NOTIFICATION_ID_ONGOING);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
            deliverMovingFix(16.0007);
            assertEquals(0, manager.getActiveNotifications().length);
            binder.ensureForegroundNotification();
            String restored = assertOngoingDirectionLines(binder);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(7));
            assertEquals(restored, ongoingTitle());
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));
            assertEquals(service.getString(R.string.nav_waiting_for_location_title), ongoingTitle());
            assertNull(ongoingNotification().extras.getCharSequence(Notification.EXTRA_BIG_TEXT));

            var state = new AtomicReference<NavState>();
            binder.setNavigationUiVisible(true);
            binder.registerListener(state::set);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
            deliverMovingFix(16.0010);
            assertEquals(assertOngoingDirectionLines(binder), state.get().routeStatus.guidance.nextLine);
            assertTrue(state.get().routeStatus.guidance.afterNextLine.endsWith(service.getString(R.string.direction_arrive)));
            assertTrue(ongoingNotification().extras.getCharSequence(Notification.EXTRA_TEXT).toString()
                    .endsWith(service.getString(R.string.label_destination)));

            binder.addBlockedWaypoint();
            var single = ongoingNotification().extras;
            assertTrue(ongoingTitle().endsWith(service.getString(R.string.label_destination)));
            assertNull(single.getCharSequence(Notification.EXTRA_TEXT));
            assertEquals(ongoingTitle(), single.getCharSequence(Notification.EXTRA_BIG_TEXT));

            binder.pause();
            assertEquals(service.getString(R.string.notification_nav_paused), ongoingTitle());
            assertEquals(service.getString(R.string.notification_nav_paused_text),
                    ongoingNotification().extras.getCharSequence(Notification.EXTRA_TEXT));
            assertTrue(binder.resume());
            assertEquals(service.getString(R.string.nav_waiting_for_location_title), ongoingTitle());
            assertNull(ongoingNotification().extras.getCharSequence(Notification.EXTRA_BIG_TEXT));

            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
            deliverMovingFix(16.0012);
            assertTrue(ongoingTitle().endsWith(service.getString(R.string.label_destination)));
        } finally {
            controller.destroy();
        }
    }

    @Test
    public void screenOnExpiresTheNotificationAfterDeepSleepEvenWithoutAnAppUi() {
        prepareLocation();
        AppNotificationSettings.setNavigationNotificationsEnabled(app, false);
        var controller = Robolectric.buildService(NavigationService.class).create();
        try {
            var service = controller.get();
            var binder = startService(service, new LatLon(48.002, 16.004), List.of(new LatLon(48.001, 16.002)));
            deliverMovingFix(16.0);
            String first = assertOngoingDirectionLines(binder);
            var mainLooper = shadowOf(Looper.getMainLooper());
            app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_OFF));
            mainLooper.idle();

            ShadowSystemClock.simulateDeepSleep(Duration.ofSeconds(11));
            assertEquals(first, ongoingTitle()); // No awake timer or recovery alarm has run.
            app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_ON));
            mainLooper.idle();
            assertEquals(service.getString(R.string.nav_waiting_for_location_title), ongoingTitle());
            assertNull(ongoingNotification().extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
        } finally {
            controller.destroy();
        }
    }

    private String assertOngoingDirectionLines(NavigationServiceBinder binder) {
        var lines = binder.buildCurrentDirectionDetails();
        var extras = ongoingNotification().extras;
        assertEquals(lines.get(0), extras.getCharSequence(Notification.EXTRA_TITLE));
        String destination = lines.get(1).replace(app.getString(R.string.direction_arrive),
                app.getString(R.string.label_destination));
        assertEquals(destination, extras.getCharSequence(Notification.EXTRA_TEXT));
        assertEquals(lines.get(0) + "\n" + destination, extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
        return lines.get(0);
    }

    private String ongoingTitle() {
        return ongoingNotification().extras.getCharSequence(Notification.EXTRA_TITLE).toString();
    }

    private Notification ongoingNotification() {
        var notifications = app.getSystemService(NotificationManager.class).getActiveNotifications();
        assertEquals(1, notifications.length);
        assertEquals(NavigationService.NOTIFICATION_ID_ONGOING, notifications[0].getId());
        var notification = notifications[0].getNotification();
        assertTrue((notification.flags & Notification.FLAG_ONLY_ALERT_ONCE) != 0);
        return notification;
    }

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
            deliverFix(SystemClock.elapsedRealtimeNanos(), Float.NaN);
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
    public void approximateFixesKeepGuidanceBetweenUpdatesAndResumeAfterLocationOff() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION);
        prepareProvider(LocationManager.NETWORK_PROVIDER);
        var controller = Robolectric.buildService(NavigationService.class).create();
        try {
            var state = new AtomicReference<NavState>();
            var service = controller.get();
            var binder = start(service, state);
            location.simulateLocation(newFix(LocationManager.NETWORK_PROVIDER, SystemClock.elapsedRealtimeNanos(), 1_000));
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(state.get().routeStatus.guidance.maneuvers.isEmpty());

            checkForStall(service);
            assertEquals(LocationAvailability.AVAILABLE, state.get().pauseStatus.locationAvailability);

            setLocation(false);
            assertTrue(binder.isPaused());
            setLocation(true);
            assertEquals(LocationAvailability.WAITING, state.get().pauseStatus.locationAvailability);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
            location.simulateLocation(newFix(LocationManager.NETWORK_PROVIDER, SystemClock.elapsedRealtimeNanos(), 1_000));
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(binder.isPaused());
            assertFalse(state.get().routeStatus.guidance.maneuvers.isEmpty());
        } finally {
            controller.destroy();
        }
    }

    @Test
    public void approximateResumeDoesNotTreatTheOneShotSeedAsASubscriptionFix() {
        checkApproximateResume(false, LocationAvailability.WAITING);
    }

    @Test
    public void approximateSubscriptionConfirmsTheSeedWithoutReprocessingIt() {
        checkApproximateResume(true, LocationAvailability.AVAILABLE);
    }

    private void checkApproximateResume(boolean deliverMatchingSubscriptionFix, LocationAvailability afterStallCheck) {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION);
        prepareProvider(LocationManager.NETWORK_PROVIDER);
        var controller = Robolectric.buildService(NavigationService.class).create();
        try {
            var state = new AtomicReference<NavState>();
            var service = controller.get();
            var binder = start(service, state);
            location.simulateLocation(newFix(LocationManager.NETWORK_PROVIDER, SystemClock.elapsedRealtimeNanos(), 1_000));
            shadowOf(Looper.getMainLooper()).idle();
            long prePauseFix = state.get().gpsStatus.telemetry.fixElapsedRealtimeMs;
            binder.pause();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5));
            var seed = newFix(LocationManager.NETWORK_PROVIDER, SystemClock.elapsedRealtimeNanos(), 1_000);
            location.simulateLocation(seed);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
            assertEquals(prePauseFix, state.get().gpsStatus.telemetry.fixElapsedRealtimeMs);

            assertTrue(binder.resume());
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(seed.getElapsedRealtimeNanos() / 1_000_000L, state.get().gpsStatus.telemetry.fixElapsedRealtimeMs);
            assertEquals(LocationAvailability.AVAILABLE, state.get().pauseStatus.locationAvailability);
            assertEquals(service.getString(R.string.nav_waiting_for_location_title), ongoingTitle());

            if (deliverMatchingSubscriptionFix) {
                int acceptedFixCount = state.get().tripStatus.acceptedFixCount;
                location.simulateLocation(seed);
                shadowOf(Looper.getMainLooper()).idle();
                assertEquals(acceptedFixCount, state.get().tripStatus.acceptedFixCount);
                assertEquals(service.getString(R.string.nav_waiting_for_location_title), ongoingTitle());
            }
            checkForStall(service);
            assertEquals(afterStallCheck, state.get().pauseStatus.locationAvailability);
            assertFalse(binder.isPaused());
        } finally {
            controller.destroy();
        }
    }

    @Test
    public void locationOffClearsLiveSpeedInThePublishedSnapshot() {
        prepareLocation();
        var controller = Robolectric.buildService(NavigationService.class).create();
        try {
            var state = new AtomicReference<NavState>();
            start(controller.get(), state);
            deliverMovingFix(16.0);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
            deliverMovingFix(16.0003);
            var moving = state.get().gpsStatus.telemetry;
            assertTrue(moving.speedMps > 0);

            setLocation(false);

            var paused = state.get().gpsStatus.telemetry;
            assertTrue(Float.isNaN(paused.speedMps));
            assertEquals(app.getString(R.string.nav_status_unavailable), paused.speedText);
            assertTrue(paused.compactLine.startsWith(paused.speedText + " "));
            assertEquals(moving.fixElapsedRealtimeMs, paused.fixElapsedRealtimeMs);
        } finally {
            controller.destroy();
        }
    }

    @Test
    public void locationSwitchKeepsACompletedTripVisible() {
        prepareLocation();
        AppNotificationSettings.setNavigationNotificationsEnabled(app, false);
        var controller = Robolectric.buildService(NavigationService.class).create();
        try {
            var state = new AtomicReference<NavState>();
            var binder = start(controller.get(), state, new LatLon(48.0, 16.0), List.of());
            deliverFix(SystemClock.elapsedRealtimeNanos(), 5);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));
            deliverFix(SystemClock.elapsedRealtimeNanos(), 5);
            assertTrue(state.get().routeStatus.progress.travelEstimate.destinationReached);
            String arrival = state.get().routeStatus.guidance.nextLine;
            assertEquals(arrival, ongoingTitle());
            assertNull(ongoingNotification().extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
            binder.pause();
            assertTrue(binder.resume());
            assertEquals(arrival, ongoingTitle());
            String lastToast = ShadowToast.getTextOfLatestToast();

            setLocation(false);
            binder.registerListener(state::set);

            assertFalse(binder.isPaused());
            assertTrue(state.get().routeStatus.progress.travelEstimate.destinationReached);
            assertEquals(arrival, state.get().routeStatus.guidance.nextLine);
            assertEquals(lastToast, ShadowToast.getTextOfLatestToast());
        } finally {
            controller.destroy();
        }
    }

    @Test
    public void skippingAStopDuringLocationLossImmediatelyShowsTheNextStop() {
        prepareLocation();
        var controller = Robolectric.buildService(NavigationService.class).create();
        try {
            var state = new AtomicReference<NavState>();
            var service = controller.get();
            var binder = start(service, state, new LatLon(48.02, 16.02),
                    List.of(new LatLon(48.005, 16.005), new LatLon(48.010, 16.010)));
            deliverFix(SystemClock.elapsedRealtimeNanos(), 5);
            checkForStall(service);
            assertEquals(LocationAvailability.WAITING, state.get().pauseStatus.locationAvailability);
            assertFalse(binder.isPaused());
            assertTrue(state.get().displayStatusBlock().contains(app.getString(R.string.format_stop_label, 1)));

            binder.addBlockedWaypoint();

            assertEquals(LocationAvailability.WAITING, state.get().pauseStatus.locationAvailability);
            assertTrue(state.get().displayStatusBlock().contains(app.getString(R.string.format_stop_label, 2)));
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
    public void manualResumeKeepsTheStallVisibleUntilAFreshFixArrives() {
        prepareLocation();
        var controller = Robolectric.buildService(NavigationService.class).create();
        try {
            var state = new AtomicReference<NavState>();
            var service = controller.get();
            var binder = start(service, state);
            deliverFix(SystemClock.elapsedRealtimeNanos(), 5);
            long lastFix = state.get().gpsStatus.telemetry.fixElapsedRealtimeMs;
            checkForStall(service);
            assertEquals(LocationAvailability.WAITING, state.get().pauseStatus.locationAvailability);

            binder.pause();
            assertTrue(binder.isPaused());
            assertEquals(LocationAvailability.AVAILABLE, state.get().pauseStatus.locationAvailability);
            assertTrue(binder.resume());
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(binder.isPaused());
            assertEquals(lastFix, state.get().gpsStatus.telemetry.fixElapsedRealtimeMs);
            assertEquals(LocationAvailability.WAITING, state.get().pauseStatus.locationAvailability);
            assertTrue(state.get().routeStatus.guidance.maneuvers.isEmpty());

            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
            deliverFix(SystemClock.elapsedRealtimeNanos(), 5);
            assertEquals(LocationAvailability.AVAILABLE, state.get().pauseStatus.locationAvailability);
            assertFalse(state.get().routeStatus.guidance.maneuvers.isEmpty());
        } finally {
            controller.destroy();
        }
    }

    private void prepareLocation() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION);
        prepareProvider(LocationManager.GPS_PROVIDER);
    }

    private void prepareProvider(String provider) {
        AppSettings.setFusedLocationEnabled(app, false);
        location.setLocationEnabled(true);
        location.setProviderEnabled(provider, true);
    }

    private NavigationServiceBinder start(NavigationService service, AtomicReference<NavState> state) {
        return start(service, state, new LatLon(48.02, 16.02), List.of());
    }

    private NavigationServiceBinder start(NavigationService service, AtomicReference<NavState> state,
            LatLon destination, List<LatLon> stops) {
        var binder = startService(service, destination, stops);
        binder.setNavigationUiVisible(true);
        binder.registerListener(state::set);
        return binder;
    }

    private NavigationServiceBinder startService(NavigationService service, LatLon destination, List<LatLon> stops) {
        Intent start = new Intent(NavigationService.ACTION_START);
        AndroidNavigationRequestIntentContract.putInto(start, new NavigationRequest(NavigationRoutingMode.STRAIGHT_LINE,
                null, "Destination", destination, stops));
        service.onStartCommand(start, 0, 1);
        return (NavigationServiceBinder) service.onBind(new Intent());
    }

    private void setLocation(boolean enabled) {
        location.setLocationEnabled(enabled);
        app.sendBroadcast(new Intent(LocationManager.MODE_CHANGED_ACTION));
        shadowOf(Looper.getMainLooper()).idle();
    }

    private void deliverFix(long measuredAtNanos, float accuracy) {
        location.simulateLocation(newFix(LocationManager.GPS_PROVIDER, measuredAtNanos, accuracy));
        shadowOf(Looper.getMainLooper()).idle();
    }

    private void deliverMovingFix(double longitude) {
        var fix = newFix(LocationManager.GPS_PROVIDER, SystemClock.elapsedRealtimeNanos(), 5);
        fix.setLongitude(longitude);
        fix.setSpeed(12);
        fix.setSpeedAccuracyMetersPerSecond(0.5f);
        location.simulateLocation(fix);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static Location newFix(String provider, long measuredAtNanos, float accuracy) {
        var fix = new Location(provider);
        fix.setLatitude(48.0);
        fix.setLongitude(16.0);
        fix.setAccuracy(accuracy);
        fix.setTime(System.currentTimeMillis());
        fix.setElapsedRealtimeNanos(measuredAtNanos);
        return fix;
    }

    private static void checkForStall(NavigationService service) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(40));
        service.onStartCommand(new Intent(NavigationService.ACTION_RECOVER_LOCATION), 0, 2);
    }
}
