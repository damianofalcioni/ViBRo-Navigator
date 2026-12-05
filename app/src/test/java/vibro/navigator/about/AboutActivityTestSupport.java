package vibro.navigator.about;

import static org.robolectric.Shadows.shadowOf;

import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Looper;
import android.view.View;

import androidx.annotation.NonNull;

import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowPackageManager;

import java.util.concurrent.TimeUnit;

final class AboutActivityTestSupport {
    private AboutActivityTestSupport() {
    }

    @NonNull
    static AboutActivity setupWithSettings() {
        AboutActivity activity = Robolectric.buildActivity(AboutActivity.class).setup().get();
        idleSettingsInitialization();
        return activity;
    }

    @NonNull
    static AboutActivity setupWithSettings(@NonNull Intent intent) {
        AboutActivity activity = Robolectric.buildActivity(AboutActivity.class, intent).setup().get();
        idleSettingsInitialization();
        return activity;
    }

    @NonNull
    static ActivityController<AboutActivity> setupControllerWithSettings() {
        ActivityController<AboutActivity> controller = Robolectric.buildActivity(AboutActivity.class).setup();
        idleSettingsInitialization();
        return controller;
    }

    static void idleSettingsInitialization() {
        shadowOf(Looper.getMainLooper()).idleFor(
                AboutActivity.SETTINGS_INITIALIZATION_DELAY_MS + 50,
                TimeUnit.MILLISECONDS
        );
    }

    static Intent clickAndReadIntent(AboutActivity activity, int rowId) {
        View row = activity.findViewById(rowId);
        row.performClick();
        return shadowOf(activity).getNextStartedActivity();
    }

    static void idleInitialDiagnosticRender() {
        shadowOf(Looper.getMainLooper()).idleFor(
                AboutDiagnosticRenderScheduler.INITIAL_DIAGNOSTIC_RENDER_DELAY_MS + 50,
                TimeUnit.MILLISECONDS
        );
    }

    static void registerResolvableIntent(AboutActivity activity, Intent intent) {
        ShadowPackageManager shadowPackageManager = shadowOf(activity.getPackageManager());
        String packageName = intent.getPackage() != null ? intent.getPackage() : "com.android.settings";
        ComponentName component = new ComponentName(packageName, packageName + ".SettingsActivity");
        shadowPackageManager.addActivityIfNotPresent(component);
        shadowPackageManager.addIntentFilterForActivity(component, intentFilterFor(intent));
    }

    private static IntentFilter intentFilterFor(Intent intent) {
        IntentFilter filter = new IntentFilter(intent.getAction());
        filter.addCategory(Intent.CATEGORY_DEFAULT);
        if (intent.getData() != null && intent.getData().getScheme() != null) {
            filter.addDataScheme(intent.getData().getScheme());
        }
        return filter;
    }

    static void finishOutputSaving(AboutActivity activity) {
        activity.flushDeferredSettings();
        shadowOf(Looper.getMainLooper()).idle();
        activity.flushDeferredSettings();
        shadowOf(Looper.getMainLooper()).idleFor(
                AboutDiagnosticRenderScheduler.INITIAL_DIAGNOSTIC_RENDER_DELAY_MS, TimeUnit.MILLISECONDS);
    }
}
