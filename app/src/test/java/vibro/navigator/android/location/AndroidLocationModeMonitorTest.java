package vibro.navigator.android.location;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.provider.Settings;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 26)
public class AndroidLocationModeMonitorTest {
    @Test
    @SuppressWarnings("deprecation") // Verify the legacy master setting independently of provider state.
    public void legacyLocationModeUsesTheMasterSetting() {
        Context app = ApplicationProvider.getApplicationContext();
        var monitor = new AndroidLocationModeMonitor(app, () -> { });
        Settings.Secure.putInt(app.getContentResolver(), Settings.Secure.LOCATION_MODE,
                Settings.Secure.LOCATION_MODE_OFF);
        assertFalse(monitor.isEnabled());
        Settings.Secure.putInt(app.getContentResolver(), Settings.Secure.LOCATION_MODE,
                Settings.Secure.LOCATION_MODE_SENSORS_ONLY);
        assertTrue(monitor.isEnabled());
    }
}
