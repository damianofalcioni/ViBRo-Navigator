package vibro.navigator.nav.session;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.compass.CompassOrientationCue;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.RoundaboutTraversal;
import vibro.navigator.nav.route.VoiceHint;

final class RoundaboutOrientationCue {
    private static final double MIN_LOCAL_LOOKAHEAD_METERS = 5.0;
    private static final double MAX_LOCAL_LOOKAHEAD_METERS = 20.0;
    private static final double LOCAL_LOOKAHEAD_SECONDS = 1.5;
    private static final double EXIT_LOOKAHEAD_METERS = 10.0;
    private static final double MIN_BEARING_BASELINE_METERS = 1.0;
    private static final double MIN_ENTRY_BEND_DEGREES = 5.0;

    private RoundaboutOrientationCue() {
    }

    @Nullable
    static CompassOrientationCue resolve(@Nullable VoiceHint maneuver, @NonNull PolylineIndex index,
            @NonNull PolylineIndex.Match match, @NonNull List<VoiceHint> routeHints, boolean moving, float speedMps,
            float routeDisplayBearing) {
        VoiceHint shortRoundabout = moving
                ? RoundaboutTraversal.shortTraversalAtOrAhead(routeHints, index, match.alongTrackMeters) : null;
        if (shortRoundabout != null && match.alongTrackMeters >= index.distanceAtPointIndex(shortRoundabout.indexInTrack)) {
            return followShortTraversal(shortRoundabout, index, match, speedMps);
        }
        return previewRoundabout(maneuver, index, match, moving, speedMps, routeDisplayBearing);
    }

    @Nullable
    private static CompassOrientationCue previewRoundabout(@Nullable VoiceHint maneuver, PolylineIndex index,
            PolylineIndex.Match match, boolean moving, float speedMps, float routeDisplayBearing) {
        if (maneuver == null) {
            return null;
        }
        double entry = index.distanceAtPointIndex(maneuver.indexInTrack);
        if (match.alongTrackMeters >= entry) {
            return null;
        }
        float segmentBearing = (float) match.segmentBearingDegrees;
        double exit = index.distanceAtPointIndex(maneuver.roundaboutExitTrackIndex);
        if (RoundaboutTraversal.isLong(exit - entry)) {
            return previewLongTraversal(index, match, entry, exit, moving, segmentBearing);
        }
        return moving ? approachCue(maneuver, index, match, speedMps, entry, routeDisplayBearing)
                : CompassOrientationCue.forStationaryApproach(segmentBearing);
    }

    private static CompassOrientationCue previewLongTraversal(PolylineIndex index, PolylineIndex.Match match,
            double entry, double exit, boolean moving, float segmentBearing) {
        if (moving && entry - match.alongTrackMeters <= MAX_LOCAL_LOOKAHEAD_METERS) {
            float entryBearing = bearingAlongRoute(index, entry, entry + MIN_LOCAL_LOOKAHEAD_METERS, segmentBearing);
            if (GeoMath.angularDiffDegrees(segmentBearing, entryBearing) >= MIN_ENTRY_BEND_DEGREES) {
                return CompassOrientationCue.forLocalRoute(segmentBearing, entryBearing);
            }
        }
        return CompassOrientationCue.forExitBearing(
                bearingAlongRoute(index, exit, exit + EXIT_LOOKAHEAD_METERS, segmentBearing));
    }

    private static CompassOrientationCue approachCue(VoiceHint roundabout, PolylineIndex index,
            PolylineIndex.Match match, float speedMps, double entry, float routeDisplayBearing) {
        if (RoundaboutTraversal.isShortTraversal(roundabout, index)
                && match.alongTrackMeters + localLookaheadMeters(speedMps) > entry) {
            return followShortTraversal(roundabout, index, match, speedMps);
        }
        float segmentBearing = (float) match.segmentBearingDegrees;
        return entry - match.alongTrackMeters <= MAX_LOCAL_LOOKAHEAD_METERS
                ? CompassOrientationCue.forLocalRoute(segmentBearing, segmentBearing)
                : new CompassOrientationCue(routeDisplayBearing);
    }

    private static CompassOrientationCue followShortTraversal(VoiceHint roundabout, PolylineIndex index,
            PolylineIndex.Match match, float speedMps) {
        double firstExitSegmentEnd = index.distanceAtPointIndex(roundabout.roundaboutExitTrackIndex + 1);
        double target = Math.min(match.alongTrackMeters + localLookaheadMeters(speedMps), firstExitSegmentEnd);
        float heading = (float) match.segmentBearingDegrees;
        return CompassOrientationCue.forLocalRoute(heading,
                bearingAlongRoute(index, match.alongTrackMeters, target, heading));
    }

    private static double localLookaheadMeters(float speedMps) {
        return Float.isFinite(speedMps) ? Math.max(MIN_LOCAL_LOOKAHEAD_METERS,
                Math.min(MAX_LOCAL_LOOKAHEAD_METERS, speedMps * LOCAL_LOOKAHEAD_SECONDS)) : MIN_LOCAL_LOOKAHEAD_METERS;
    }

    private static float bearingAlongRoute(PolylineIndex index, double start, double end, float fallbackBearing) {
        LatLon from = index.pointAtDistance(start);
        LatLon to = index.pointAtDistance(end);
        if (from != null && to != null
                && GeoMath.distanceMeters(from.lat, from.lon, to.lat, to.lon) >= MIN_BEARING_BASELINE_METERS) {
            return (float) GeoMath.bearingDegrees(from.lat, from.lon, to.lat, to.lon);
        }
        return fallbackBearing;
    }
}
