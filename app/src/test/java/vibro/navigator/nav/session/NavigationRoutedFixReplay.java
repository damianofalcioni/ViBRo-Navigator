package vibro.navigator.nav.session;

import static org.junit.Assert.assertNotNull;

import java.util.List;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.format.TestNavigationTextResources;
import vibro.navigator.nav.guidance.NavigationTurnEvent;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationLocationUpdateResult;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.model.NavigationRoutingMode;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.VoiceHint;

final class NavigationRoutedFixReplay extends NavigationSessionRouteStateTestSupport {
    static final long START_MS = 10_000;
    static final long NORMAL_MS = 3_000;
    static final int RIGHT = 5;
    static final int LEFT = 2;
    private static final long LOAD_MS = 9_000;
    private static final double METERS_PER_DEGREE = 111_320;
    private static final TestNavigationTextResources TEXT = TestNavigationTextResources.metric();
    final PolylineIndex track;
    private final NavigationSession session = new NavigationSession();
    private final boolean single;

    NavigationRoutedFixReplay(List<LatLon> points, List<VoiceHint> hints, List<LatLon> stops,
            NavigationRoutingMode mode, float speed, float accuracy, boolean single) {
        this(route(points, hints, speed), stops, mode, accuracy, single);
    }

    NavigationRoutedFixReplay(GeoJsonRoute route, List<LatLon> stops, NavigationRoutingMode mode, float accuracy,
            boolean single) {
        this.single = single;
        var points = route.track;
        track = new PolylineIndex(points);
        var destination = points.get(points.size() - 1);
        session.loadRequest(new NavigationRequest(mode, TREKKING_PROFILE, null, DESTINATION, destination, stops, 1_000));
        NavigationSessionResourceAdapter.start(session, TEXT, LOAD_MS);
        accept(LOAD_MS, points.get(0), accuracy, NORMAL_MS, 0, Double.NaN);
        var snapshot = session.prepareRouteRequest(true, LOAD_MS);
        assertNotNull(snapshot);
        NavigationSessionResourceAdapter.applyRouteResult(session, TEXT, snapshot, route, LOAD_MS, LOAD_MS, single);
    }

    static GeoJsonRoute route(List<LatLon> points, List<VoiceHint> hints, float speed) {
        double length = new PolylineIndex(points).totalLengthMeters();
        return new GeoJsonRoute(points, hints, length / speed, length);
    }

    boolean pause(long nowMs) {
        return NavigationSessionPause.pause(session, nowMs);
    }

    boolean resume(long nowMs) {
        return NavigationSessionPause.resume(session, nowMs);
    }

    int remainingTargetCount() {
        var route = session.components.routeState.components;
        return route.displayState.targetsForDetails(route.intermediateArrivalTracker.completedCount()).size();
    }

    List<LatLon> replacementStops(long nowMs) {
        var request = session.prepareRouteRequest(false, nowMs);
        assertNotNull(request);
        return request.intermediates;
    }

    double end() {
        return track.totalLengthMeters();
    }

    NavigationLocationUpdateResult sample(long time, double along, float speed, float accuracy, long interval) {
        var position = track.pointAtDistance(along);
        var next = track.pointAtDistance(along + .1);
        double bearing = GeoMath.bearingDegrees(position.lat, position.lon, next.lat, next.lon);
        return accept(time, position, accuracy, interval, along >= end() ? 0f : speed, bearing);
    }

    NavigationLocationUpdateResult accept(long time, LatLon point, float accuracy, long interval, float speed,
            double course) {
        NavigationLocation fix = location(point.lat, point.lon, time, accuracy);
        fix.setTime(time, time);
        if (Float.isFinite(speed)) {
            fix.setSpeed(speed);
            fix.setSpeedAccuracyMetersPerSecond(.2f);
        }
        if (Double.isFinite(course)) {
            fix.setBearing((float) course);
            fix.setBearingAccuracyDegrees(7);
        }
        return NavigationSessionResourceAdapter.onRawLocationChanged(session, TEXT, fix, time, interval, single);
    }

    static double course(PolylineIndex path, double along) {
        var before = path.pointAtDistance(along - .1);
        var after = path.pointAtDistance(along + .1);
        return GeoMath.bearingDegrees(before.lat, before.lon, after.lat, after.lon);
    }

    static LatLon point(double east, double north) {
        return new LatLon(north / METERS_PER_DEGREE, east / METERS_PER_DEGREE);
    }

    static VoiceHint turn(int index, int direction, double distance) {
        return new VoiceHint(index, direction, 0, distance, direction == RIGHT ? 90 : -90);
    }

    static boolean hasAlert(NavigationLocationUpdateResult fix, int index, int command) {
        return fix.turnEvents.stream().anyMatch(event -> event.type == NavigationTurnEvent.Type.IMMINENT
                && event.hint.indexInTrack == index && event.hint.command == command);
    }

    static long nextInterval(NavigationLocationUpdateResult update) {
        long request = update.getSuggestedUpdateIntervalMs();
        return request > 0 ? request : NORMAL_MS;
    }
}
