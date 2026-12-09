package vibro.navigator.nav.route;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import vibro.navigator.geo.LatLon;

final class GeoJsonRoundaboutParser {
    private static final double MICRODEGREES = 1_000_000.0;
    private static final Pattern ROUNDABOUT_TAG = Pattern.compile("(?:^|\\s)junction=(roundabout|circular)(?:\\s|$)");

    private GeoJsonRoundaboutParser() {
    }

    @NonNull
    static Map<Integer, Integer> exitIndexes(@Nullable JSONArray messages, @NonNull List<LatLon> track) {
        JSONArray header = messages == null ? null : messages.optJSONArray(0);
        Columns columns = new Columns(
                columnIndex(header, "Longitude"),
                columnIndex(header, "Latitude"),
                columnIndex(header, "WayTags")
        );
        if (messages == null || !columns.isUsable()) {
            return Collections.emptyMap();
        }

        return matchRoundabouts(messages, track, columns);
    }

    private static Map<Integer, Integer> matchRoundabouts(JSONArray messages, List<LatLon> track, Columns columns) {
        Map<Integer, Integer> exits = new HashMap<>();
        int nextTrackIndex = 0;
        int row = afterTagRun(messages, 1, columns.tags, false);
        while (row < messages.length()) {
            int entryRow = row - 1;
            int after = afterTagRun(messages, row + 1, columns.tags, true);
            // Message coordinates end each way section. Require a following way to confirm an exit.
            if (messages.optJSONArray(after) != null) {
                nextTrackIndex = matchSpan(messages, track, columns, entryRow, after - 1, nextTrackIndex, exits);
            }
            row = afterTagRun(messages, after, columns.tags, false);
        }
        return exits;
    }

    private static int matchSpan(JSONArray messages, List<LatLon> track, Columns columns, int entryRow, int exitRow,
            int nextTrackIndex, Map<Integer, Integer> exits) {
        int entry = entryRow == 0 ? 0
                : findTrackIndex(track, nextTrackIndex, messages.optJSONArray(entryRow), columns);
        int exit = entry < 0 ? -1 : findTrackIndex(track, entry + 1, messages.optJSONArray(exitRow), columns);
        if (exit < 0 || exit >= track.size() - 1) {
            return nextTrackIndex;
        }
        exits.put(entry, exit);
        return exit + 1;
    }

    private static int afterTagRun(JSONArray messages, int start, int tagsColumn, boolean roundabout) {
        int row = start;
        while (row < messages.length() && isRoundabout(messages.optJSONArray(row), tagsColumn) == roundabout) {
            row++;
        }
        return row;
    }

    private static boolean isRoundabout(@Nullable JSONArray row, int tagsColumn) {
        return row != null && ROUNDABOUT_TAG.matcher(row.optString(tagsColumn, "")).find();
    }

    private static int findTrackIndex(List<LatLon> track, int start, @Nullable JSONArray row, Columns columns) {
        if (row == null) {
            return -1;
        }
        double longitude = row.optDouble(columns.longitude, Double.NaN);
        double latitude = row.optDouble(columns.latitude, Double.NaN);
        for (int i = start; i < track.size(); i++) {
            LatLon point = track.get(i);
            if (Math.round(point.lon * MICRODEGREES) == longitude
                    && Math.round(point.lat * MICRODEGREES) == latitude) {
                return i;
            }
        }
        return -1;
    }

    private static int columnIndex(@Nullable JSONArray header, String name) {
        if (header != null) {
            for (int i = 0; i < header.length(); i++) {
                if (name.equals(header.optString(i, ""))) {
                    return i;
                }
            }
        }
        return -1;
    }

    private record Columns(int longitude, int latitude, int tags) {
        boolean isUsable() {
            return longitude >= 0 && latitude >= 0 && tags >= 0;
        }
    }
}
