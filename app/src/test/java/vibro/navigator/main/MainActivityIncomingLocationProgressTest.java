package vibro.navigator.main;

import static org.junit.Assert.assertEquals;

import android.content.Intent;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.view.View;
import android.view.WindowInsets;

import androidx.test.core.app.ApplicationProvider;

import java.io.IOException;
import java.nio.file.Files;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import vibro.navigator.R;
import vibro.navigator.settings.AppMainUiSettings;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {Build.VERSION_CODES.R, Build.VERSION_CODES.VANILLA_ICE_CREAM})
public class MainActivityIncomingLocationProgressTest {
    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void loadingRowReservesSpaceForSystemBarsAndDisplayCutouts() throws IOException {
        AppMainUiSettings.completeWelcome(ApplicationProvider.getApplicationContext());
        var route = temp.newFile("route.gpx");
        Files.writeString(route.toPath(), "<gpx><wpt lat=\"48.21\" lon=\"16.37\" /></gpx>");
        Intent gpx = new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.fromFile(route), "application/gpx+xml");
        WindowInsets insets = new WindowInsets.Builder()
                .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, 24, 0, 0))
                .setVisible(WindowInsets.Type.statusBars(), true)
                .setInsets(WindowInsets.Type.displayCutout(), Insets.of(40, 0, 32, 0))
                .setVisible(WindowInsets.Type.displayCutout(), true)
                .build();

        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            View root = activity.findViewById(R.id.mainRoot);
            View panel = activity.findViewById(R.id.incomingRouteProgress);
            int left = panel.getPaddingLeft();
            int right = panel.getPaddingRight();

            root.dispatchApplyWindowInsets(insets);
            assertEquals(View.GONE, panel.getVisibility());
            controller.newIntent(gpx);
            assertEquals(View.VISIBLE, panel.getVisibility());
            assertEquals(24, panel.getPaddingTop());
            root.dispatchApplyWindowInsets(insets);
            assertEquals(24, panel.getPaddingTop());
            assertEquals(left + 40, panel.getPaddingLeft());
            assertEquals(right + 32, panel.getPaddingRight());

            activity.findViewById(R.id.skipIncomingRouteButton).performClick();
            assertEquals(View.GONE, panel.getVisibility());
        }
    }
}
