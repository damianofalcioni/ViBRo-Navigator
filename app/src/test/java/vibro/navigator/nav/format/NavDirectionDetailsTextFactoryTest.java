package vibro.navigator.nav.format;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import vibro.navigator.R;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.model.NavTarget;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.VoiceHint;

public class NavDirectionDetailsTextFactoryTest {
    private static final String DESTINATION = "Destination";
    private static final String DISTANCE_111_METERS = "111 m";

    private final NavigationTextResources context = TestNavigationTextResources.metric();

    @Test
    public void buildRelativeLinesFormatsAllRowsRelativeToPreviousDirection() {
        GeoJsonRoute route = new GeoJsonRoute(
                Arrays.asList(
                        new LatLon(0.0, 0.0),
                        new LatLon(0.0, 0.001),
                        new LatLon(0.0, 0.002),
                        new LatLon(0.0, 0.003)
                ),
                Arrays.asList(
                        new VoiceHint(1, 2, 0, 0.0, 0),
                        new VoiceHint(2, 3, 0, 0.0, 0)
                ),
                Arrays.asList(0.0, 20.0, 45.0, 75.0),
                75.0,
                333.0
        );

        List<String> lines = NavDirectionDetailsTextFactory.buildRelativeLines(
                route,
                new PolylineIndex(route.track),
                0.0,
                0,
                0,
                0f,
                false,
                -1,
                Collections.singletonList(new NavTarget(DESTINATION, 333.0)),
                context,
                Integer.MAX_VALUE
        );

        List<String> nextLine = NavDirectionDetailsTextFactory.buildRelativeLines(
                route, new PolylineIndex(route.track), 0.0, 0, 0, 0f, false, -1,
                Collections.singletonList(new NavTarget(DESTINATION, 333.0)), context, 1
        );

        assertEquals(Collections.singletonList(lines.get(0)), nextLine);
        assertEquals(3, lines.size());
        assertLineContains(lines.get(0), "20 s");
        assertLineContains(lines.get(1), "25 s");
        assertLineContains(lines.get(2), "30 s");
        assertTrue(lines.get(2).contains(context.getString(R.string.direction_arrive)));
    }

    @Test
    public void compactRowsMatchFullListOnLongTimedRouteWithATiedStop() {
        var track = new ArrayList<LatLon>();
        var times = new ArrayList<Double>();
        var hints = new ArrayList<VoiceHint>();
        for (int i = 0; i <= 40_000; i++) {
            track.add(new LatLon(0.0, i * 0.000045));
            times.add(i * 2.0);
            if (i > 0 && i % 50 == 0) {
                hints.add(new VoiceHint(i, 2, 0, 0.0, -90));
            }
        }
        var index = new PolylineIndex(track);
        double alongTrack = index.distanceAtPointIndex(10_000) + 2.0;
        var targets = Arrays.asList(new NavTarget("Stop", index.distanceAtPointIndex(10_050), 10_050),
                new NavTarget(DESTINATION, index.totalLengthMeters()));
        var route = new GeoJsonRoute(track, hints, times, 80_000, index.totalLengthMeters());
        var lines = NavDirectionDetailsTextFactory.buildRelativeLines(route, index, alongTrack, 200, 10_000,
                3f, false, -1, targets, context, Integer.MAX_VALUE);
        var compact = NavStateTextFactory.buildDirectionLines(route, index, alongTrack, 200, 10_000,
                3f, 4f, false, -1, targets, context);
        assertEquals(lines.subList(0, 2), compact);
        assertTrue(compact.get(0).contains(context.getString(R.string.direction_intermediate_arrive)));
        assertTrue(compact.get(1).contains("Turn left"));
        assertTrue(compact.get(1).contains("0 s"));
        assertTrue(lines.get(lines.size() - 1).contains(context.getString(R.string.direction_arrive)));
    }

    private static void assertLineContains(@NonNull String line, @NonNull String timeText) {
        assertTrue(line.contains(DISTANCE_111_METERS));
        assertTrue(line.contains(timeText));
    }
}
