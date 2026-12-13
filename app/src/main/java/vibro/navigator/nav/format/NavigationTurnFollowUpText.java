package vibro.navigator.nav.format;

import android.content.Context;

import java.util.Locale;

import vibro.navigator.R;
import vibro.navigator.nav.route.VoiceHint;

/** Uses the same explicit order in audible and visible turn previews. */
public final class NavigationTurnFollowUpText {
    private NavigationTurnFollowUpText() { }

    public static String format(Context context, VoiceHint hint) {
        var resources = new AndroidNavigationTextResources(context);
        String direction = NavigationTextFormatter.maneuverInstruction(resources, hint);
        String lowercased = direction.isEmpty() ? direction
                : direction.substring(0, 1).toLowerCase(Locale.getDefault()) + direction.substring(1);
        return resources.getString(R.string.format_turn_preview_speech, lowercased);
    }
}
