package vibro.navigator.android.startup;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.Intent;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;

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

@RunWith(RobolectricTestRunner.class)
@Config(sdk = Build.VERSION_CODES.TIRAMISU)
public class AndroidFirstRunPermissionsTest {
    private final Application app = ApplicationProvider.getApplicationContext();
    private int completions;

    @Before
    public void setUp() {
        shadowOf((LocationManager) app.getSystemService(Activity.LOCATION_SERVICE)).setLocationEnabled(true);
        shadowOf((PowerManager) app.getSystemService(Activity.POWER_SERVICE))
                .setIgnoringBatteryOptimizations(app.getPackageName(), true);
    }

    @Test
    public void modernAndroidRequestsLocationMicrophoneAndNotificationsTogether() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        AndroidFirstRunPermissions setup = setup(activity, null);
        setup.start();
        assertArrayEquals(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.RECORD_AUDIO,
                        Manifest.permission.POST_NOTIFICATIONS},
                shadowOf(activity).getLastRequestedPermission().requestedPermissions);
        assertEquals(0, completions);
        assertTrue(setup.onRequestPermissionsResult(AndroidFirstRunPermissions.REQUEST_RUNTIME));
        continuePastBackgroundRestriction(activity);
        assertEquals(1, completions);
        assertFalse(setup.onRequestPermissionsResult(AndroidFirstRunPermissions.REQUEST_RUNTIME));
    }

    @Test
    @Config(sdk = {Build.VERSION_CODES.M, Build.VERSION_CODES.P})
    public void legacyAndroidRequestsReadAndWriteStorageWithoutNotificationsPermission() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        setup(activity, null).start();
        assertArrayEquals(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.RECORD_AUDIO,
                        Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE},
                shadowOf(activity).getLastRequestedPermission().requestedPermissions);
    }

    @Test
    public void existingGrantsIncludingApproximateLocationSkipRuntimePrompt() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS);
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        setup(activity, null).start();
        assertNull(shadowOf(activity).getLastRequestedPermission());
        continuePastBackgroundRestriction(activity);
        assertEquals(1, completions);
    }

    @Test
    public void pendingRuntimeRequestSurvivesRecreationAndDenialContinues() {
        Activity original = Robolectric.buildActivity(Activity.class).setup().get();
        AndroidFirstRunPermissions first = setup(original, null);
        first.start();
        Bundle state = new Bundle();
        first.saveState(state);
        Activity replacement = Robolectric.buildActivity(Activity.class).setup().get();
        AndroidFirstRunPermissions restored = setup(replacement, state);
        restored.start();
        assertNull(shadowOf(replacement).getLastRequestedPermission());
        assertFalse(restored.onRequestPermissionsResult(9999));
        restored.onRequestPermissionsResult(AndroidFirstRunPermissions.REQUEST_RUNTIME);
        continuePastBackgroundRestriction(replacement);
        assertEquals(1, completions);
    }

    @Test
    public void disabledLocationAndBatteryPromptsContinueAfterCancellationAndSettingsReturn() {
        shadowOf((LocationManager) app.getSystemService(Activity.LOCATION_SERVICE)).setLocationEnabled(false);
        shadowOf((PowerManager) app.getSystemService(Activity.POWER_SERVICE))
                .setIgnoringBatteryOptimizations(app.getPackageName(), false);
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        AndroidFirstRunPermissions setup = setup(activity, null);
        setup.start();
        setup.onRequestPermissionsResult(AndroidFirstRunPermissions.REQUEST_RUNTIME);
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(0, completions);
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        Intent request = shadowOf(activity).getNextStartedActivityForResult().intent;
        assertEquals(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, request.getAction());
        assertEquals("package:" + app.getPackageName(), request.getDataString());
        Bundle state = new Bundle();
        setup.saveState(state);
        AndroidFirstRunPermissions restored = setup(activity, state);
        restored.start();
        assertTrue(restored.onActivityResult(AndroidFirstRunPermissions.REQUEST_SETTINGS, Activity.RESULT_CANCELED, null));
        continuePastBackgroundRestriction(activity);
        assertEquals(1, completions);
    }

    @Test
    @Config(sdk = Build.VERSION_CODES.O)
    public void firstRunHuaweiGuidanceOpensSettingsAndCompletesAfterReturning() {
        ShadowBuild.setBrand("HUAWEI");
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = controller.get();
            AndroidFirstRunPermissions setup = setup(activity, null);
            setup.start();
            assertNull(ShadowAlertDialog.getLatestAlertDialog());
            assertTrue(setup.onRequestPermissionsResult(AndroidFirstRunPermissions.REQUEST_RUNTIME));

            AlertDialog guidance = ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(shadowOf(guidance).getTitle().toString().endsWith("--"));
            assertTrue(shadowOf(guidance).getMessage().toString().contains(activity.getString(
                    R.string.about_background_restriction_huawei, activity.getString(R.string.app_name))));
            guidance.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(Settings.ACTION_SETTINGS, shadowOf(activity).getNextStartedActivityForResult().intent.getAction());
            assertEquals(0, completions);

            Bundle saved = new Bundle();
            setup.saveState(saved);
            setup.dispose();
            AndroidFirstRunPermissions restored = setup(activity, saved);
            restored.start();
            assertFalse(ShadowAlertDialog.getLatestAlertDialog().isShowing());
            assertTrue(restored.onActivityResult(AndroidFirstRunPermissions.REQUEST_SETTINGS, Activity.RESULT_CANCELED, null));
            assertEquals(1, completions);
            restored.dispose();
        }
    }

    @Test
    public void oldPendingFolderStepRechecksPermissionsInsteadOfWaitingForTheOldPicker() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        AndroidFirstRunPermissions restored = setup(activity, legacySnapshot(0));
        restored.start();

        assertEquals(AndroidFirstRunPermissions.REQUEST_RUNTIME,
                shadowOf(activity).getLastRequestedPermission().requestCode);
    }

    @Test
    public void oldRuntimeResultStillLeadsToTheLocationServicesCheck() {
        shadowOf((LocationManager) app.getSystemService(Activity.LOCATION_SERVICE)).setLocationEnabled(false);
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        AndroidFirstRunPermissions restored = setup(activity, legacySnapshot(2));
        restored.start();

        assertTrue(restored.onRequestPermissionsResult(AndroidFirstRunPermissions.REQUEST_RUNTIME));
        assertEquals(activity.getString(R.string.msg_location_disabled),
                shadowOf(ShadowAlertDialog.getLatestAlertDialog()).getMessage());
        assertEquals(0, completions);
    }

    @Test
    public void resultFromAnOldProfilesPickerIsAcceptedAfterUpgrade() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = controller.get();
            var restored = setup(activity, legacySnapshot(0));
            var tree = vibro.navigator.android.storage.AndroidDocumentAccess.buildExternalStorageTreeUri(
                    "primary:brouter/profiles2");
            restored.start();

            assertTrue(restored.onActivityResult(1102, Activity.RESULT_OK, new Intent().setData(tree)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)));
            assertEquals(tree, vibro.navigator.android.brouter.AndroidBRouterProfilesRepositoryFactory.create()
                    .getProfilesTreeUri(activity));
            restored.dispose();
        }
    }

    private static Bundle legacySnapshot(int step) {
        Bundle state = new Bundle();
        state.putInt("first_run_permission_step", step);
        state.putBoolean("first_run_permission_waiting", true);
        return state;
    }

    private void continuePastBackgroundRestriction(Activity activity) {
        AlertDialog guidance = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(guidance);
        assertTrue(guidance.isShowing());
        assertTrue(shadowOf(guidance).getTitle().toString().contains(
                activity.getString(R.string.label_permission_background_restriction)));
        assertEquals(0, completions);
        guidance.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();
    }

    private AndroidFirstRunPermissions setup(Activity activity, Bundle state) {
        return new AndroidFirstRunPermissions(activity, state, () -> completions++);
    }
}
