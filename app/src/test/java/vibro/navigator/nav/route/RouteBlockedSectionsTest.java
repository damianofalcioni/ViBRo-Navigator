package vibro.navigator.nav.route;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

import vibro.navigator.brouter.NogoPoint;
import vibro.navigator.geo.LatLon;

public class RouteBlockedSectionsTest {
    @Test
    public void sparseSegmentReportsTheEntryAndExitRatherThanItsEndpoints() {
        var sections = sections(List.of(east(0), east(200)), new NogoPoint(0, east(100).lon, 12));

        assertEquals(88, sections.distanceAhead(0), 0.15);
        assertEquals(0, sections.distanceAhead(105), 0.0);
        assertTrue(Double.isInfinite(sections.distanceAhead(113)));
    }

    @Test
    public void aLaterPassThroughTheSameCircleIsStillAheadAfterTheFirstExit() {
        var sections = sections(List.of(east(0), east(200), east(200), east(0)),
                new NogoPoint(0, east(100).lon, 12), new NogoPoint(0, east(80).lon, 12));

        assertEquals(68, sections.distanceAhead(0), 0.15);
        assertEquals(0, sections.distanceAhead(95), 0.0);
        assertEquals(138, sections.distanceAhead(150), 0.5);
        assertTrue(Double.isInfinite(sections.distanceAhead(335)));
    }

    @Test
    public void dateLineCrossingDoesNotIntersectACircleOnTheOtherSideOfTheWorld() {
        var track = List.of(new LatLon(0, 179.999), new LatLon(0, -179.999));
        assertEquals(99, sections(track, new NogoPoint(0, 180, 12)).distanceAhead(0), 0.3);
        assertTrue(Double.isInfinite(sections(track, new NogoPoint(0, 0, 12)).distanceAhead(0)));
    }

    private static RouteBlockedSections sections(List<LatLon> track, NogoPoint... points) {
        return new RouteBlockedSections(new PolylineIndex(track), track, List.of(points));
    }

    private static LatLon east(double meters) {
        return new LatLon(0, meters / 111_320);
    }
}
