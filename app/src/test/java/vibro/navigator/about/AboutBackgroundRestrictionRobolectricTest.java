package vibro.navigator.about;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;
import static vibro.navigator.about.AboutActivityTestSupport.clickAndReadIntent;
import static vibro.navigator.about.AboutActivityTestSupport.idleInitialDiagnosticRender;
import static vibro.navigator.about.AboutActivityTestSupport.registerResolvableIntent;

import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.Application;
import android.content.Intent;
import android.os.Build;
import android.os.Looper;
import android.provider.Settings;
import android.widget.TextView;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowBuild;

import vibro.navigator.R;
import vibro.navigator.android.startup.AndroidNavigationPreflight;

@RunWith(RobolectricTestRunner.class)
public class AboutBackgroundRestrictionRobolectricTest {

    @Test
    @Config(sdk = Build.VERSION_CODES.P)
    public void backgroundRestrictionShowsAndroidStatusAndRefreshesOnResume() {
        Application application = ApplicationProvider.getApplicationContext();
        var manager = shadowOf(application.getSystemService(ActivityManager.class));
        manager.setBackgroundRestricted(true);
        try (var controller = AboutActivityTestSupport.setupControllerWithSettings()) {
            AboutActivity activity = controller.get();
            idleInitialDiagnosticRender();
            TextView status = activity.findViewById(R.id.aboutPermissionBackgroundRestrictionStatus);
            assertEquals(activity.getString(R.string.permission_status_needs_attention), status.getText().toString());

            controller.pause().stop();
            manager.setBackgroundRestricted(false);
            controller.start().resume();
            idleInitialDiagnosticRender();

            assertEquals(activity.getString(R.string.permission_status_ok), status.getText().toString());
        }
    }

    @Test
    @Config(sdk = Build.VERSION_CODES.O)
    public void backgroundRestrictionOnHuaweiShowsGuidanceEvenWhenStatusIsUnavailable() {
        ShadowBuild.setBrand("HUAWEI");
        AboutActivity activity = AboutActivityTestSupport.setupWithSettings();
        idleInitialDiagnosticRender();

        TextView status = activity.findViewById(R.id.aboutPermissionBackgroundRestrictionStatus);
        assertEquals("--", status.getText().toString());
        assertBackgroundRestrictionGuidance(activity, R.string.about_background_restriction_huawei);
    }

    @Test
    public void backgroundRestrictionOpensSamsungSettingsWhenAvailable() {
        ShadowBuild.setBrand("unknown");
        ShadowBuild.setManufacturer("samsung");
        AboutActivity activity = AboutActivityTestSupport.setupWithSettings();
        registerResolvableIntent(activity, new Intent("com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY")
                .setPackage("com.samsung.android.lool"));
        idleInitialDiagnosticRender();

        Intent settings = clickAndReadIntent(activity, R.id.aboutPermissionBackgroundRestrictionRow);

        assertNotNull(settings);
        assertEquals("com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY", settings.getAction());
        assertEquals("com.samsung.android.lool", settings.getPackage());
        assertEquals(2, settings.getIntExtra("activity_type", -1));
        assertNull(ShadowAlertDialog.getLatestAlertDialog());
    }

    @Test
    public void backgroundRestrictionFallsBackToSamsungGuidanceWhenShortcutIsUnavailable() {
        ShadowBuild.setBrand("samsung");
        AboutActivity activity = AboutActivityTestSupport.setupWithSettings();
        registerResolvableIntent(activity, new Intent(Settings.ACTION_SETTINGS));
        idleInitialDiagnosticRender();

        AlertDialog dialog = assertBackgroundRestrictionGuidance(activity, R.string.about_background_restriction_samsung);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();

        Intent settings = shadowOf(activity).getNextStartedActivity();
        assertNotNull(settings);
        assertEquals(Settings.ACTION_SETTINGS, settings.getAction());
    }

    @Test
    @Config(sdk = Build.VERSION_CODES.TIRAMISU)
    public void restrictedSamsungOffersPerAppBatterySettingsEvenWithDeviceCareShortcut() {
        ShadowBuild.setBrand("samsung");
        Application app = ApplicationProvider.getApplicationContext();
        shadowOf(app.getSystemService(ActivityManager.class)).setBackgroundRestricted(true);
        try (var controller = AboutActivityTestSupport.setupControllerWithSettings()) {
            AboutActivity activity = controller.get();
            registerResolvableIntent(activity, new Intent("com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY")
                    .setPackage("com.samsung.android.lool"));
            registerResolvableIntent(activity, AndroidNavigationPreflight.newAppDetailsSettingsIntent(activity));
            idleInitialDiagnosticRender();

            AlertDialog dialog = assertBackgroundRestrictionGuidance(activity, R.string.about_background_restriction_app_battery);
            assertTrue(shadowOf(dialog).getMessage().toString().contains(activity.getString(
                    R.string.about_background_restriction_samsung, activity.getString(R.string.app_name))));
            assertOpensAppDetails(activity, dialog);
        }
    }

    @Test
    @Config(sdk = Build.VERSION_CODES.TIRAMISU)
    public void pixelOffersAppBatteryGuidanceAndOpensAppDetails() {
        ShadowBuild.setBrand("google");
        try (var controller = AboutActivityTestSupport.setupControllerWithSettings()) {
            AboutActivity activity = controller.get();
            registerResolvableIntent(activity, AndroidNavigationPreflight.newAppDetailsSettingsIntent(activity));
            idleInitialDiagnosticRender();

            AlertDialog dialog = assertBackgroundRestrictionGuidance(activity, R.string.about_background_restriction_app_battery);
            assertOpensAppDetails(activity, dialog);
        }
    }

    @Test
    public void backgroundRestrictionOffersAppSettingsForAnUnknownBrand() {
        ShadowBuild.setBrand("unknown");
        ShadowBuild.setManufacturer("unknown");
        AboutActivity activity = AboutActivityTestSupport.setupWithSettings();
        registerResolvableIntent(activity, AndroidNavigationPreflight.newAppDetailsSettingsIntent(activity));
        idleInitialDiagnosticRender();

        AlertDialog dialog = assertBackgroundRestrictionGuidance(activity, R.string.about_background_restriction_generic);
        assertOpensAppDetails(activity, dialog);
    }

    private static void assertOpensAppDetails(AboutActivity activity, AlertDialog dialog) {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();

        Intent settings = shadowOf(activity).getNextStartedActivity();
        assertNotNull(settings);
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, settings.getAction());
        assertEquals("package:" + activity.getPackageName(), String.valueOf(settings.getData()));
    }

    private static AlertDialog assertBackgroundRestrictionGuidance(AboutActivity activity, int message) {
        assertNull(clickAndReadIntent(activity, R.id.aboutPermissionBackgroundRestrictionRow));
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        assertTrue(shadowOf(dialog).getMessage().toString()
                .contains(activity.getString(message, activity.getString(R.string.app_name))));
        return dialog;
    }
}
