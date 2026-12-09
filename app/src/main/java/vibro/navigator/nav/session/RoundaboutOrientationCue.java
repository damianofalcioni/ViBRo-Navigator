package vibro.navigator.nav.session;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.compass.CompassOrientationCue;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.VoiceHint;

final class RoundaboutOrientationCue {
    // Measure the part of the circle the driver will actually travel.
    private static final double SHORT_TRAVERSAL_METERS = 50.0;
    private static final double LOCAL_LOOKAHEAD_METERS = 5.0;
    private static final double EXIT_LOOKAHEAD_METERS = 10.0;
    private static final double MIN_BEARING_BASELINE_METERS = 1.0;

    private RoundaboutOrientationCue() {
    }

    @Nullable
    static CompassOrientationCue resolve(@NonNull List<VoiceHint> routeHints, @Nullable VoiceHint maneuver,
            @NonNull PolylineIndex index, @NonNull PolylineIndex.Match match) {
        if (isInsideShortRoundabout(routeHints, index, match.alongTrackMeters)) {
            return alongRoute(index, match.alongTrackMeters, LOCAL_LOOKAHEAD_METERS, match.segmentBearingDegrees);
        }
        if (maneuver == null || !maneuver.isRoundabout()) {
            return null;
        }
        double entry = index.distanceAtPointIndex(maneuver.indexInTrack);
        if (match.alongTrackMeters >= entry) {
            return null;
        }
        double exit = index.distanceAtPointIndex(maneuver.roundaboutExitTrackIndex);
        if (exit - entry > SHORT_TRAVERSAL_METERS) {
            return alongRoute(index, exit, EXIT_LOOKAHEAD_METERS, match.segmentBearingDegrees);
        }
        return new CompassOrientationCue((float) match.segmentBearingDegrees);
    }

    private static boolean isInsideShortRoundabout(List<VoiceHint> hints, PolylineIndex index, double alongTrack) {
        for (VoiceHint hint : hints) {
            if (hint.roundaboutExitTrackIndex == VoiceHint.UNKNOWN_ROUNDABOUT_EXIT) {
                continue;
            }
            double entry = index.distanceAtPointIndex(hint.indexInTrack);
            double exit = index.distanceAtPointIndex(hint.roundaboutExitTrackIndex);
            if (alongTrack >= entry && alongTrack < exit && exit - entry <= SHORT_TRAVERSAL_METERS) {
                return true;
            }
        }
        return false;
    }

    @NonNull
    private static CompassOrientationCue alongRoute(PolylineIndex index, double start, double lookahead,
            double fallbackBearing) {
        LatLon from = index.pointAtDistance(start);
        LatLon to = index.pointAtDistance(start + lookahead);
        if (from != null && to != null
                && GeoMath.distanceMeters(from.lat, from.lon, to.lat, to.lon) >= MIN_BEARING_BASELINE_METERS) {
            return new CompassOrientationCue((float) GeoMath.bearingDegrees(from.lat, from.lon, to.lat, to.lon));
        }
        return new CompassOrientationCue((float) fallbackBearing);
    }
}
