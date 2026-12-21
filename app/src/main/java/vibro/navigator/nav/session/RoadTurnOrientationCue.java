package vibro.navigator.nav.session;

import androidx.annotation.Nullable;

import java.util.List;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.compass.CompassOrientationCue;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.VoiceHint;

/** Keeps the turn arc local when a preceding corner would skew its incoming bearing. */
final class RoadTurnOrientationCue {
    private static final double MAX_PRECEDING_TURN_DISTANCE_METERS = 20.0;
    private static final double OUTBOUND_LOOKAHEAD_METERS = 5.0;
    private static final double MIN_TURN_TARGET_BASELINE_METERS = 3.0;

    private RoadTurnOrientationCue() { }

    @Nullable
    static CompassOrientationCue resolve(VoiceHint maneuver, PolylineIndex index, PolylineIndex.Match match,
            List<VoiceHint> hints, boolean moving) {
        int position = hints.indexOf(maneuver);
        if (position <= 0) {
            return null;
        }
        VoiceHint previous = hints.get(position - 1);
        double start = index.distanceAtPointIndex(previous.indexInTrack);
        double turn = index.distanceAtPointIndex(maneuver.indexInTrack);
        if (!hasClosePrecedingCorner(previous, start, turn, match.alongTrackMeters)) {
            return null;
        }
        double end = position + 1 < hints.size()
                ? index.distanceAtPointIndex(hints.get(position + 1).indexInTrack) : index.totalLengthMeters();
        float heading = (float) match.segmentBearingDegrees;
        if (match.segmentIndex < previous.indexInTrack) {
            // Both segments can project to the same corner. Use the road after that corner.
            heading = bearing(index.pointAtDistance(start),
                    index.pointAtDistance(Math.min(turn, start + OUTBOUND_LOOKAHEAD_METERS)), heading);
        }
        return outboundCue(index, start, turn, end, heading, moving, maneuver.angleDegrees);
    }

    @Nullable
    private static CompassOrientationCue outboundCue(PolylineIndex index, double start, double turn, double end,
            float heading, boolean moving, int turnDegrees) {
        LatLon from = index.pointAtDistance(turn);
        LatLon to = index.pointAtDistance(Math.min(turn + OUTBOUND_LOOKAHEAD_METERS, end));
        float target = bearing(from, to, Float.NaN);
        if (!Float.isFinite(target)) {
            return null;
        }
        if (!moving) {
            return CompassOrientationCue.forCloseRoadTurn(null, heading, target, turnDegrees);
        }
        float approach = bearing(index.pointAtDistance(Math.max(start, turn - OUTBOUND_LOOKAHEAD_METERS)),
                from, heading);
        // A bend in the connector can put the outgoing road on the wrong side of the current heading.
        boolean reversed = GeoMath.normalizeLongitude(target - heading) * GeoMath.normalizeLongitude(target - approach) < 0;
        return CompassOrientationCue.forCloseRoadTurn(reversed ? approach : heading, heading, target, turnDegrees);
    }

    private static float bearing(@Nullable LatLon from, @Nullable LatLon to, float fallback) {
        return from == null || to == null || GeoMath.distanceMeters(from.lat, from.lon, to.lat, to.lon) < 1.0
                ? fallback : (float) GeoMath.bearingDegrees(from.lat, from.lon, to.lat, to.lon);
    }

    private static boolean hasClosePrecedingCorner(VoiceHint previous, double start, double turn, double along) {
        return previous.isRoadManeuver() && !previous.isRoundabout() && along >= start && along < turn
                && turn - start <= MAX_PRECEDING_TURN_DISTANCE_METERS;
    }

    static CompassOrientationCue resolveRegular(VoiceHint maneuver, PolylineIndex index, float fallbackHeading) {
        double turn = index.distanceAtPointIndex(maneuver.indexInTrack);
        LatLon from = index.pointAtDistance(Math.max(0.0, turn - MAX_PRECEDING_TURN_DISTANCE_METERS));
        LatLon to = index.pointAtDistance(turn);
        float heading = from == null || to == null
                || GeoMath.distanceMeters(from.lat, from.lon, to.lat, to.lon) < MIN_TURN_TARGET_BASELINE_METERS
                ? fallbackHeading : (float) GeoMath.bearingDegrees(from.lat, from.lon, to.lat, to.lon);
        return CompassOrientationCue.fromRelativeTurn(heading, maneuver.angleDegrees);
    }
}
