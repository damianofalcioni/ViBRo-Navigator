package vibro.navigator.nav.session;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.compass.CompassOrientationCue;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.RoundaboutTraversal;
import vibro.navigator.nav.route.VoiceHint;

final class RoundaboutOrientationCue {
    private static final double LOCAL_LOOKAHEAD_METERS = 5.0;
    private static final double EXIT_LOOKAHEAD_METERS = 10.0;
    private static final double MIN_BEARING_BASELINE_METERS = 1.0;

    private RoundaboutOrientationCue() {
    }

    @Nullable
    static CompassOrientationCue resolve(@Nullable VoiceHint maneuver, @NonNull PolylineIndex index,
            @NonNull PolylineIndex.Match match, boolean followShortRoundabout) {
        if (followShortRoundabout) {
            return alongRoute(index, match.alongTrackMeters, LOCAL_LOOKAHEAD_METERS, match.segmentBearingDegrees);
        }
        if (maneuver == null) {
            return null;
        }
        double entry = index.distanceAtPointIndex(maneuver.indexInTrack);
        if (match.alongTrackMeters >= entry) {
            return null;
        }
        double exit = index.distanceAtPointIndex(maneuver.roundaboutExitTrackIndex);
        if (RoundaboutTraversal.isLong(exit - entry)) {
            return alongRoute(index, exit, EXIT_LOOKAHEAD_METERS, match.segmentBearingDegrees);
        }
        return new CompassOrientationCue((float) match.segmentBearingDegrees);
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
