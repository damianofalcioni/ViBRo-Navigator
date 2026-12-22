package vibro.navigator.main;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.ComponentName;
import android.graphics.Rect;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.os.Looper;
import android.widget.ImageButton;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import vibro.navigator.R;
import vibro.navigator.about.AboutActivity;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = Build.VERSION_CODES.Q, qualifiers = "en")
public class MainActivityAboutButtonTest {
    @Test
    public void cornerBadgesArePartOfOneLabeledAboutButton() {
        try (var controller = Robolectric.buildActivity(Activity.class).create()) {
            Activity activity = controller.get();
            activity.setTheme(R.style.Theme_ViBRoNavigator);
            activity.setContentView(R.layout.activity_main);
            ImageButton button = activity.findViewById(R.id.aboutButton);
            assertTrue(button.getDrawable() instanceof InsetDrawable);
            assertEquals(ImageButton.ScaleType.FIT_CENTER, button.getScaleType());

            LayerDrawable badges = (LayerDrawable) button.getForeground();
            badges.setBounds(0, 0, button.getLayoutParams().width, button.getLayoutParams().height);
            assertEquals(2, badges.getNumberOfLayers());
            Rect info = badges.getDrawable(0).getBounds();
            Rect gear = badges.getDrawable(1).getBounds();
            assertEquals(badges.getBounds().left + button.getPaddingLeft(), info.left);
            assertEquals(badges.getBounds().right - button.getPaddingRight(), gear.right);
            assertEquals(badges.getBounds().bottom - button.getPaddingBottom(), info.bottom);
            assertEquals(info.bottom, gear.bottom);
            assertTrue(info.right < gear.left && info.top < info.bottom && gear.top < gear.bottom);
            assertEquals("Settings and about", button.getContentDescription());

            MainActivityAboutLauncher.configure(activity, button);
            assertTrue(button.performClick());
            shadowOf(Looper.getMainLooper()).runToEndOfTasks();
            assertEquals(new ComponentName(activity, AboutActivity.class),
                    shadowOf(activity).getNextStartedActivity().getComponent());
        }
    }
}
