package vibro.navigator.main;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.Application;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowBuild;

import vibro.navigator.R;
import vibro.navigator.brouter.BRouterProfilesRepository;
import vibro.navigator.nav.model.NavigationRoutingMode;
import vibro.navigator.settings.AppMainUiSettings;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = Build.VERSION_CODES.R)
public class MainActivityBackgroundRestrictionTest {
    private final Application app = ApplicationProvider.getApplicationContext();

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
}
