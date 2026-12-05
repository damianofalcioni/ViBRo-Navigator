package vibro.navigator.main;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.Application;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowBuild;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.nio.file.Files;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import vibro.navigator.R;
import vibro.navigator.brouter.BRouterProfilesRepository;
import vibro.navigator.intent.IntentMapShortUrlResolver;
import vibro.navigator.nav.model.NavigationRoutingMode;
import vibro.navigator.settings.AppMainUiSettings;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = Build.VERSION_CODES.R)
public class MainActivityBackgroundRestrictionTest {
    private static final String CAFE_CENTRAL = "Cafe Central";
    private static final String INTENT_PACKAGE = "vibro.navigator.intent";
    private final Application app = ApplicationProvider.getApplicationContext();
    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    @Before
    public void completeWelcome() {
        AppMainUiSettings.completeWelcome(app);
    }

    @Test
    public void restrictedLaunchUsesFirstRunGuidanceThenContinuesStartup() {
        ShadowBuild.setBrand("HUAWEI");
        setRestricted(true);
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            AlertDialog guidance = assertRestrictionPrompt(activity);
            assertTrue(shadowOf(guidance).getMessage().toString().contains(activity.getString(
                    R.string.about_background_restriction_huawei, activity.getString(R.string.app_name))));

            dismiss(guidance);

            assertEquals(activity.getString(R.string.title_brouter_not_found),
                    shadowOf(ShadowAlertDialog.getLatestAlertDialog()).getTitle());
        }
        try (var reopened = Robolectric.buildActivity(MainActivity.class).setup()) {
            assertRestrictionPrompt(reopened.get());
        }
    }

    @Test
    public void waitingForSettingsSurvivesRecreationAndThenFinishesStartup() {
        ShadowBuild.setBrand("HUAWEI");
        setRestricted(true);
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            AlertDialog guidance = assertRestrictionPrompt(controller.get());
            guidance.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            shadowOf(Looper.getMainLooper()).idle();
            var settings = shadowOf(controller.get()).getNextStartedActivityForResult();
            assertEquals(Settings.ACTION_SETTINGS, settings.intent.getAction());
            controller.recreate();
            assertFalse(ShadowAlertDialog.getLatestAlertDialog().isShowing());

            MainActivity activity = controller.get();
            activity.onActivityResult(settings.requestCode, Activity.RESULT_CANCELED, null);

            assertEquals(activity.getString(R.string.title_brouter_not_found),
                    shadowOf(ShadowAlertDialog.getLatestAlertDialog()).getTitle());
        }
    }

    @Test
    public void foregroundCheckAlertsWhenRestrictionsChangeAndSkipsRepeats() {
        setRestricted(false);
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            AlertDialog initial = ShadowAlertDialog.getLatestAlertDialog();
            assertEquals(activity.getString(R.string.title_brouter_not_found), shadowOf(initial).getTitle());
            dismiss(initial);
            controller.pause().stop();
            setRestricted(true);
            controller.start().resume();
            AlertDialog guidance = assertRestrictionPrompt(activity);
            dismiss(guidance);

            controller.pause().stop().start().resume();

            assertSame(guidance, ShadowAlertDialog.getLatestAlertDialog());
            assertFalse(guidance.isShowing());
        }
    }

    @Test
    public void foregroundCheckComparesWithStatusFromBeforeRecreation() {
        setRestricted(false);
        Bundle saved = new Bundle();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            dismiss(ShadowAlertDialog.getLatestAlertDialog());
            controller.pause().stop();
            controller.saveInstanceState(saved);
        }

        setRestricted(true);
        try (var restored = Robolectric.buildActivity(MainActivity.class).setup(saved)) {
            assertRestrictionPrompt(restored.get());
        }
    }

    @Test
    public void foregroundWarningSurvivesRecreationUntilDismissed() {
        setRestricted(false);
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            dismiss(ShadowAlertDialog.getLatestAlertDialog());
            controller.pause().stop();
            setRestricted(true);
            controller.start().resume();
            AlertDialog first = assertRestrictionPrompt(controller.get());

            controller.recreate();

            AlertDialog restored = assertRestrictionPrompt(controller.get());
            assertNotSame(first, restored);
            dismiss(restored);

            controller.recreate();

            assertSame(restored, ShadowAlertDialog.getLatestAlertDialog());
            assertFalse(restored.isShowing());
        }
    }

    @Test
    public void deferredSharesSurviveRecreationAndApplyOnceInArrivalOrder() {
        setRestricted(true);
        String destination = "Stephansplatz, Vienna";
        String stop = "Cafe Central, Vienna";
        try (var controller = Robolectric.buildActivity(MainActivity.class, sharedAddress(destination)).setup()) {
            assertRestrictionPrompt(controller.get());
            controller.newIntent(sharedAddress(stop));
            controller.newIntent(new Intent(Intent.ACTION_MAIN));

            controller.recreate();

            EditText destinationEdit = controller.get().findViewById(R.id.destinationEdit);
            assertEquals("", destinationEdit.getText().toString());
            dismiss(assertRestrictionPrompt(controller.get()));
            assertRoute(controller.get(), destination, stop);

            controller.recreate();

            assertRoute(controller.get(), destination, stop);
        }
    }

    @Test
    @Config(shadows = ShadowShortMapLink.class, instrumentedPackages = INTENT_PACKAGE)
    public void deferredShortLinkFillsDestinationBeforeFollowingAddress() throws Exception {
        setRestricted(true);
        Intent link = sharedAddress("https://maps.app.goo.gl/destination");
        try (var controller = Robolectric.buildActivity(MainActivity.class, link).setup()) {
            controller.newIntent(sharedAddress(CAFE_CENTRAL));

            dismiss(assertRestrictionPrompt(controller.get()));
            finishRead(controller.get());

            assertRoute(controller.get(), "Stephansplatz", CAFE_CENTRAL);
        }
    }

    @Test
    @Config(shadows = ShadowShortMapLink.class, instrumentedPackages = INTENT_PACKAGE)
    public void failedShortLinkReleasesFollowingAddress() throws Exception {
        setRestricted(true);
        Intent link = sharedAddress("https://maps.app.goo.gl/offline");
        try (var controller = Robolectric.buildActivity(MainActivity.class, link).setup()) {
            MainActivity activity = controller.get();
            controller.newIntent(sharedAddress(CAFE_CENTRAL));

            dismiss(assertRestrictionPrompt(activity));
            finishRead(activity);

            assertEquals(CAFE_CENTRAL, ((EditText) activity.findViewById(R.id.destinationEdit)).getText().toString());
            assertEquals(0, ((LinearLayout) activity.findViewById(R.id.stopsContainer)).getChildCount());
        }
    }

    @Test
    @Config(shadows = ShadowShortMapLink.class, instrumentedPackages = INTENT_PACKAGE)
    public void skipAllowsAnotherLinkToLoadWhileTheFirstReadIsStalled() throws Exception {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            dismiss(ShadowAlertDialog.getLatestAlertDialog());
            MainActivity activity = controller.get();
            controller.newIntent(sharedAddress("https://maps.app.goo.gl/stalled"));
            assertTrue(ShadowShortMapLink.STARTED.tryAcquire(5, TimeUnit.SECONDS));
            assertProgress(activity, R.string.msg_resolving_map_link);
            controller.newIntent(sharedAddress("https://maps.app.goo.gl/destination"));
            controller.newIntent(sharedAddress(CAFE_CENTRAL));

            activity.findViewById(R.id.skipIncomingRouteButton).performClick();
            finishRead(activity);

            assertRoute(activity, "Stephansplatz", CAFE_CENTRAL);
            assertEquals(View.GONE, activity.findViewById(R.id.incomingRouteProgress).getVisibility());
        } finally {
            ShadowShortMapLink.RELEASE.release();
        }
    }

    @Test
    @Config(shadows = ShadowShortMapLink.class, instrumentedPackages = INTENT_PACKAGE)
    public void skipDiscardsAResultAlreadyPostedAndSurvivesRecreation() throws Exception {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            dismiss(ShadowAlertDialog.getLatestAlertDialog());
            MainActivity activity = controller.get();
            controller.newIntent(sharedAddress("https://maps.app.goo.gl/destination"));
            awaitRead(activity);
            controller.newIntent(sharedAddress(CAFE_CENTRAL));

            activity.findViewById(R.id.skipIncomingRouteButton).performClick();
            shadowOf(Looper.getMainLooper()).idle();
            controller.recreate();

            MainActivity restored = controller.get();
            assertNull(activeRead(restored));
            assertEquals(CAFE_CENTRAL, ((EditText) restored.findViewById(R.id.destinationEdit)).getText().toString());
            assertEquals(0, ((LinearLayout) restored.findViewById(R.id.stopsContainer)).getChildCount());
        }
    }

    @Test
    public void deferredGpxSurvivesLauncherReturnAndRecreation() throws Exception {
        setRestricted(true);
        try (var controller = Robolectric.buildActivity(MainActivity.class, gpxIntent()).setup()) {
            assertRestrictionPrompt(controller.get());
            controller.newIntent(new Intent(Intent.ACTION_MAIN));
            controller.recreate();

            dismiss(assertRestrictionPrompt(controller.get()));
            finishRead(controller.get());
            assertRoute(controller.get(), "Stephansplatz", CAFE_CENTRAL);

            ((EditText) controller.get().findViewById(R.id.destinationEdit)).setText("Edited destination");
            controller.recreate();
            assertNull(activeRead(controller.get()));
            assertRoute(controller.get(), "Edited destination", CAFE_CENTRAL);
        }
    }

    @Test
    public void skipGpxKeepsTheExistingRouteAndAppliesTheNextShare() throws Exception {
        try (var controller = Robolectric.buildActivity(MainActivity.class, sharedAddress("Existing destination")).setup()) {
            dismiss(ShadowAlertDialog.getLatestAlertDialog());
            MainActivity activity = controller.get();
            controller.newIntent(gpxIntent());
            assertProgress(activity, R.string.msg_importing_gpx);
            awaitRead(activity);
            controller.newIntent(sharedAddress(CAFE_CENTRAL));

            activity.findViewById(R.id.skipIncomingRouteButton).performClick();
            shadowOf(Looper.getMainLooper()).idle();

            assertRoute(activity, "Existing destination", CAFE_CENTRAL);
        }
    }

    @Test
    public void sharedLocationReplacesRoundTripModeWhileStartupPromptIsOpen() {
        PackageInfo brouter = new PackageInfo();
        brouter.packageName = BRouterProfilesRepository.BROUTER_PACKAGE_NAME;
        shadowOf(app.getPackageManager()).installPackage(brouter);
        AppMainUiSettings.setRoutingMode(app, NavigationRoutingMode.ROUND_TRIP);
        setRestricted(true);
        String address = "Stephansplatz, Vienna";
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            AlertDialog guidance = assertRestrictionPrompt(activity);
            EditText destination = activity.findViewById(R.id.destinationEdit);
            assertEquals(View.GONE, activity.findViewById(R.id.routeSetupPanel).getVisibility());

            controller.newIntent(sharedAddress(address));
            assertEquals("", destination.getText().toString());
            dismiss(guidance);

            assertEquals(View.VISIBLE, activity.findViewById(R.id.routeSetupPanel).getVisibility());
            assertEquals(NavigationRoutingMode.BROUTER, AppMainUiSettings.getRoutingMode(app));
            assertEquals(address, destination.getText().toString());
        }
    }

    private static Intent sharedAddress(String address) {
        return new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, address);
    }

    private Intent gpxIntent() throws IOException {
        var route = temp.newFile("route.gpx");
        Files.writeString(route.toPath(), """
                <gpx><wpt lat="48.21" lon="16.37"><name>Cafe Central</name></wpt>
                <wpt lat="48.20" lon="16.38"><name>Stephansplatz</name></wpt></gpx>
                """);
        return new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.fromFile(route), "application/gpx+xml");
    }

    private static void assertRoute(MainActivity activity, String destination, String stop) {
        EditText destinationEdit = activity.findViewById(R.id.destinationEdit);
        assertEquals(destination, destinationEdit.getText().toString());
        LinearLayout stops = activity.findViewById(R.id.stopsContainer);
        assertEquals(1, stops.getChildCount());
        EditText stopEdit = stops.getChildAt(0).findViewById(R.id.stopEdit);
        assertEquals(stop, stopEdit.getText().toString());
    }

    private void setRestricted(boolean restricted) {
        shadowOf(app.getSystemService(ActivityManager.class)).setBackgroundRestricted(restricted);
    }

    private static AlertDialog assertRestrictionPrompt(MainActivity activity) {
        AlertDialog guidance = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(guidance);
        assertTrue(guidance.isShowing());
        assertEquals(activity.getString(R.string.label_permission_background_restriction)
                + " · " + activity.getString(R.string.permission_status_needs_attention), shadowOf(guidance).getTitle());
        return guidance;
    }

    private static void dismiss(AlertDialog dialog) {
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void assertProgress(MainActivity activity, int message) {
        assertEquals(View.VISIBLE, activity.findViewById(R.id.incomingRouteProgress).getVisibility());
        TextView label = activity.findViewById(R.id.incomingRouteMessage);
        assertEquals(activity.getString(message), label.getText().toString());
    }

    private static MainActivityIncomingLocationRead activeRead(MainActivity activity) {
        MainActivityProfileCoordinator profiles = ReflectionHelpers.getField(activity, "profileCoordinator");
        MainActivityStartupCoordinator startup = ReflectionHelpers.getField(profiles, "startup");
        MainActivityIncomingLocationState queue = ReflectionHelpers.getField(startup, "incomingLocations");
        return ReflectionHelpers.getField(queue, "activeRead");
    }

    private static void awaitRead(MainActivity activity) throws Exception {
        MainActivityIncomingLocationRead read = activeRead(activity);
        assertNotNull(read);
        read.worker().get(5, TimeUnit.SECONDS);
    }

    private static void finishRead(MainActivity activity) throws Exception {
        if (activeRead(activity) != null) {
            awaitRead(activity);
        }
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Implements(value = IntentMapShortUrlResolver.class, isInAndroidSdk = false)
    public static class ShadowShortMapLink {
        static final Semaphore STARTED = new Semaphore(0);
        static final Semaphore RELEASE = new Semaphore(0);

        @Implementation
        protected static String expand(String url) throws IOException {
            if (url.endsWith("/stalled")) {
                STARTED.release();
                RELEASE.acquireUninterruptibly();
            }
            if (url.endsWith("/offline")) {
                throw new IOException("No connection");
            }
            return "https://www.google.com/maps/search/?api=1&query=Stephansplatz";
        }
    }
}
