package vibro.navigator.nav.export;

import java.util.regex.Pattern;

public final class NavigationGpxTestSupport {
    private static final Pattern EXPORT_NAME = Pattern.compile(
            "<name>ViBRo-Navigator Export \\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}</name>");

    private NavigationGpxTestSupport() {
    }

    public static String withoutExportTimestamp(String gpx) {
        return EXPORT_NAME.matcher(gpx).replaceAll("<name>ViBRo-Navigator Export</name>");
    }
}
