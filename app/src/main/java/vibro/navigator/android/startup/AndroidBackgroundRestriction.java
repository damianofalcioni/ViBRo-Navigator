package vibro.navigator.android.startup;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.util.Consumer;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import vibro.navigator.R;

public final class AndroidBackgroundRestriction {
    public enum Status {
        NOT_RESTRICTED(R.string.permission_status_ok),
        RESTRICTED(R.string.permission_status_needs_attention),
        UNAVAILABLE(R.string.nav_status_unavailable);

        @StringRes
        private final int label;

        Status(@StringRes int label) {
            this.label = label;
        }
    }

    private static final String SAMSUNG_SETTINGS_ACTION =
            "com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY";
    private static final String SAMSUNG_DEVICE_CARE_PACKAGE = "com.samsung.android.lool";
    private static final String SAMSUNG_LIST_TYPE_EXTRA = "activity_type";
    private static final int SAMSUNG_NEVER_SLEEPING_APPS = 2;
    private static final Map<String, Integer> GUIDANCE_BY_BRAND = new HashMap<>();

    static {
        GUIDANCE_BY_BRAND.put("huawei", R.string.about_background_restriction_huawei);
        GUIDANCE_BY_BRAND.put("honor", R.string.about_background_restriction_huawei);
        GUIDANCE_BY_BRAND.put("samsung", R.string.about_background_restriction_samsung);
        GUIDANCE_BY_BRAND.put("xiaomi", R.string.about_background_restriction_xiaomi);
        GUIDANCE_BY_BRAND.put("redmi", R.string.about_background_restriction_xiaomi);
        GUIDANCE_BY_BRAND.put("poco", R.string.about_background_restriction_xiaomi);
        GUIDANCE_BY_BRAND.put("oppo", R.string.about_background_restriction_oppo);
        GUIDANCE_BY_BRAND.put("oneplus", R.string.about_background_restriction_oppo);
        GUIDANCE_BY_BRAND.put("realme", R.string.about_background_restriction_oppo);
        GUIDANCE_BY_BRAND.put("vivo", R.string.about_background_restriction_vivo);
        GUIDANCE_BY_BRAND.put("iqoo", R.string.about_background_restriction_vivo);
        GUIDANCE_BY_BRAND.put("motorola", R.string.about_background_restriction_motorola);
        GUIDANCE_BY_BRAND.put("google", R.string.about_background_restriction_app_battery);
    }

    private AndroidBackgroundRestriction() {
    }

    @NonNull
    public static Status inspect(@NonNull Activity activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return Status.UNAVAILABLE;
        }
        ActivityManager manager = activity.getApplication().getSystemService(ActivityManager.class);
        if (manager == null) {
            return Status.UNAVAILABLE;
        }
        return manager.isBackgroundRestricted() ? Status.RESTRICTED : Status.NOT_RESTRICTED;
    }

    public static void openSettings(@NonNull Activity activity) {
        int guidance = guidanceForDevice();
        Status status = inspect(activity);
        Intent shortcut = settingsShortcut(guidance, status);
        if (shortcut != null && AndroidNavigationSettingsLauncher.launchDirect(activity, shortcut)) {
            return;
        }
        guidanceDialog(activity, guidance, status)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_open_settings, (dialog, which) -> {
                    if (!AndroidNavigationSettingsLauncher.launch(activity, manualSettings(activity, guidance, status))) {
                        Toast.makeText(activity, R.string.msg_open_settings_failed, Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    @NonNull
    public static AlertDialog showStartupGuidance(
            @NonNull Activity activity,
            @NonNull Consumer<Intent> openSettings,
            @NonNull Runnable onContinue
    ) {
        int guidance = guidanceForDevice();
        Status status = inspect(activity);
        return guidanceDialog(activity, guidance, status)
                .setPositiveButton(R.string.action_open_settings,
                        (dialog, which) -> openSettings.accept(startupSettings(activity, guidance, status)))
                .setNegativeButton(R.string.action_continue, (dialog, which) -> onContinue.run())
                .setOnCancelListener(dialog -> onContinue.run())
                .show();
    }

    @NonNull
    private static AlertDialog.Builder guidanceDialog(
            @NonNull Activity activity, @StringRes int guidance, @NonNull Status status
    ) {
        String title = activity.getString(R.string.label_permission_background_restriction)
                + " · " + activity.getString(status.label);
        String appName = activity.getString(R.string.app_name);
        String steps = activity.getString(guidance, appName);
        if (isSamsungRestricted(guidance, status)) {
            steps = activity.getString(R.string.about_background_restriction_app_battery, appName) + "\n\n" + steps;
        }
        String note = activity.getString(R.string.about_background_restriction_status_note);
        return new AlertDialog.Builder(activity)
                .setTitle(title)
                .setMessage(steps + "\n\n" + note);
    }

    @NonNull
    private static Intent startupSettings(@NonNull Activity activity, @StringRes int guidance, @NonNull Status status) {
        Intent shortcut = settingsShortcut(guidance, status);
        if (shortcut != null && shortcut.resolveActivity(activity.getPackageManager()) != null) {
            return shortcut;
        }
        return manualSettings(activity, guidance, status);
    }

    @NonNull
    private static Intent manualSettings(@NonNull Activity activity, @StringRes int guidance, @NonNull Status status) {
        if (guidance == R.string.about_background_restriction_generic
                || guidance == R.string.about_background_restriction_app_battery
                || isSamsungRestricted(guidance, status)) {
            return AndroidNavigationPreflight.newAppDetailsSettingsIntent(activity);
        }
        return new Intent(Settings.ACTION_SETTINGS);
    }

    @Nullable
    private static Intent settingsShortcut(@StringRes int guidance, @NonNull Status status) {
        if (guidance != R.string.about_background_restriction_samsung || status == Status.RESTRICTED) {
            return null;
        }
        return new Intent(SAMSUNG_SETTINGS_ACTION)
                .setPackage(SAMSUNG_DEVICE_CARE_PACKAGE)
                .putExtra(SAMSUNG_LIST_TYPE_EXTRA, SAMSUNG_NEVER_SLEEPING_APPS);
    }

    private static boolean isSamsungRestricted(@StringRes int guidance, @NonNull Status status) {
        return guidance == R.string.about_background_restriction_samsung && status == Status.RESTRICTED;
    }

    @StringRes
    private static int guidanceForDevice() {
        int guidance = guidanceFor(Build.BRAND);
        return guidance == R.string.about_background_restriction_generic
                ? guidanceFor(Build.MANUFACTURER)
                : guidance;
    }

    @StringRes
    private static int guidanceFor(@NonNull String brand) {
        Integer guidance = GUIDANCE_BY_BRAND.get(brand.toLowerCase(Locale.ROOT));
        return guidance == null ? R.string.about_background_restriction_generic : guidance;
    }
}
