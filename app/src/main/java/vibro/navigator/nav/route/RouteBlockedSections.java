package vibro.navigator.nav.route;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import vibro.navigator.brouter.NogoPoint;
import vibro.navigator.geo.GeoMath;
import vibro.navigator.geo.LatLon;

/** The along-route spans inside reported no-go circles, including each pass on a looping route. */
public final class RouteBlockedSections {
    private final PolylineIndex index;
    private final List<Span> spans = new ArrayList<>();

    private record Span(double start, double end) { }

    public RouteBlockedSections(@NonNull PolylineIndex index, @NonNull List<LatLon> track,
            @NonNull List<NogoPoint> blockedPoints) {
        this.index = index;
        for (NogoPoint circle : blockedPoints) {
            addIntersections(track, circle);
        }
    }

    public boolean isFor(@NonNull PolylineIndex routeIndex) {
        return index.equals(routeIndex);
    }

    /** Distance from matched progress to the next affected span, or infinity if none lies ahead. */
    public double distanceAhead(double progressMeters) {
        double nearest = Double.POSITIVE_INFINITY;
        for (Span span : spans) {
            if (span.end >= progressMeters) {
                nearest = Math.min(nearest, Math.max(0, span.start - progressMeters));
            }
        }
        return nearest;
    }

    private void addIntersections(List<LatLon> track, NogoPoint circle) {
        // Project into local meters around the small circle. Intersect segments, not just vertices:
        // a sparse route can cross the entire blocked area between two points.
        double lonScale = GeoMath.eastMeters(circle.lat, 0, circle.lat, 1);
        for (int i = 1; i < track.size(); i++) {
            double segmentStart = index.distanceAtPointIndex(i - 1);
            double length = index.distanceAtPointIndex(i) - segmentStart;
            if (length <= 0.0) {
                continue;
            }
            Span fractions = intersectionFractions(circle, lonScale, track.get(i - 1), track.get(i));
            if (fractions != null) {
                spans.add(new Span(segmentStart + fractions.start * length, segmentStart + fractions.end * length));
            }
        }
    }

    @Nullable
    private static Span intersectionFractions(NogoPoint circle, double lonScale, LatLon start, LatLon end) {
        double y = GeoMath.northMeters(circle.lat, start.lat);
        double endY = GeoMath.northMeters(circle.lat, end.lat);
        double radius = circle.radiusMeters;
        if (Math.min(y, endY) > radius || Math.max(y, endY) < -radius) {
            return null;
        }
        // Unwrap both endpoints around the same midpoint so a date-line crossing stays short.
        double lonSpan = GeoMath.normalizeLongitude(end.lon - start.lon);
        double midLonOffset = GeoMath.normalizeLongitude(start.lon + lonSpan / 2 - circle.lon);
        double x = (midLonOffset - lonSpan / 2) * lonScale;
        double dx = lonSpan * lonScale;
        double dy = endY - y;
        double lengthSquared = dx * dx + dy * dy;
        double cross = x * dy - y * dx;
        double radiusSquaredAlongSegment = radius * radius - cross * cross / lengthSquared;
        if (radiusSquaredAlongSegment < 0.0) {
            return null;
        }
        double center = -(x * dx + y * dy) / lengthSquared;
        double halfWidth = Math.sqrt(radiusSquaredAlongSegment / lengthSquared);
        double entry = Math.max(0, center - halfWidth);
        double exit = Math.min(1, center + halfWidth);
        return entry <= exit ? new Span(entry, exit) : null;
    }
}
