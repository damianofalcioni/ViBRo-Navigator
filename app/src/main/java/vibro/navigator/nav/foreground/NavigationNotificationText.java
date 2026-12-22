package vibro.navigator.nav.foreground;

import androidx.annotation.NonNull;

/** Localized text for the ongoing phone notification. */
public record NavigationNotificationText(@NonNull String title, @NonNull String body) {
    public static final NavigationNotificationText EMPTY = new NavigationNotificationText("", "");

    public NavigationNotificationText(@NonNull String title) {
        this(title, "");
    }
}
