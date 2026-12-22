package vibro.navigator.nav.foreground;

import androidx.annotation.NonNull;

/** Localized text for the collapsed and expanded ongoing phone notification. */
public record NavigationNotificationText(
        @NonNull String title, @NonNull String collapsedBody, @NonNull String expandedBody
) {
    public static final NavigationNotificationText EMPTY = new NavigationNotificationText("");

    public NavigationNotificationText(@NonNull String title) {
        this(title, "", "");
    }

    public static NavigationNotificationText instructions(@NonNull String next, @NonNull String following) {
        return new NavigationNotificationText(next, following, following.isEmpty() ? next : next + "\n" + following);
    }
}
