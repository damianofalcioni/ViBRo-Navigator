package vibro.navigator.android.location;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.location.LocationManager;
import android.os.Build;
import android.provider.Settings;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

public final class AndroidLocationModeMonitor {
    private final Context context;
    private final BroadcastReceiver receiver;

    public AndroidLocationModeMonitor(@NonNull Context context, @NonNull Runnable onModeChanged) {
        this.context = context;
        receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context ignored, Intent intent) {
                if (LocationManager.MODE_CHANGED_ACTION.equals(intent.getAction())) {
                    onModeChanged.run();
                }
            }
        };
    }

    public boolean isEnabled() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return isLegacyLocationEnabled();
        }
        LocationManager manager = context.getSystemService(LocationManager.class);
        return manager != null && manager.isLocationEnabled();
    }

    @SuppressWarnings("deprecation") // Android 6–8.1 exposes the master switch through this setting.
    private boolean isLegacyLocationEnabled() {
        return Settings.Secure.getInt(context.getContentResolver(), Settings.Secure.LOCATION_MODE,
                Settings.Secure.LOCATION_MODE_OFF) != Settings.Secure.LOCATION_MODE_OFF;
    }

    public void start() {
        // This is a protected system broadcast. Always read the current setting on receipt.
        ContextCompat.registerReceiver(context, receiver, new IntentFilter(LocationManager.MODE_CHANGED_ACTION),
                ContextCompat.RECEIVER_EXPORTED);
    }

    public void stop() {
        context.unregisterReceiver(receiver);
    }
}
