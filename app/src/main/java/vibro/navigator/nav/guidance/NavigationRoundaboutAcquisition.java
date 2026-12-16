package vibro.navigator.nav.guidance;

import androidx.annotation.Nullable;

import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.RoundaboutTraversal;
import vibro.navigator.nav.route.VoiceHint;

final class NavigationRoundaboutAcquisition {
    private static final double APPROACH_WINDOW_SECONDS = 8.0;
    private static final double EXIT_CONFIRMATION_METERS = 25.0;

    private double fastUntilAlongTrackMeters = -1;
    @Nullable private String activeReason;

    void reset() {
        fastUntilAlongTrackMeters = -1;
        activeReason = null;
    }

    @Nullable
    String intervalReason(GeoJsonRoute route, PolylineIndex index,
            double alongTrackMeters, int currentSegmentIndex, RouteMotionEstimate motion) {
        if (alongTrackMeters < fastUntilAlongTrackMeters) {
            return activeReason;
        }
        // A wrong exit can project onto the exit road while it is still within the GPS corridor.
        VoiceHint roundabout = RoundaboutTraversal.verifiedTraversalAtOrAhead(
                route.voiceHints, index, alongTrackMeters - EXIT_CONFIRMATION_METERS);
        if (!isNearEntry(route, index, alongTrackMeters, currentSegmentIndex, motion, roundabout)) {
            return null;
        }
        String reason = RoundaboutTraversal.isShortTraversal(roundabout, index) ? "short_roundabout" : "long_roundabout";
        return holdUntil(index.distanceAtPointIndex(roundabout.roundaboutExitTrackIndex)
                + EXIT_CONFIRMATION_METERS, reason);
    }

    private String holdUntil(double untilAlongTrackMeters, String reason) {
        fastUntilAlongTrackMeters = untilAlongTrackMeters;
        activeReason = reason;
        return reason;
    }

    private static boolean isNearEntry(GeoJsonRoute route, PolylineIndex index, double alongTrackMeters,
            int currentSegmentIndex, RouteMotionEstimate motion, @Nullable VoiceHint roundabout) {
        if (roundabout == null) {
            return false;
        }
        double entryMeters = index.distanceAtPointIndex(roundabout.indexInTrack);
        if (alongTrackMeters >= entryMeters) {
            return true;
        }
        Double secondsToEntry = RouteTimeEstimator.estimateSecondsToAlongTrack(route, index, alongTrackMeters,
                currentSegmentIndex, entryMeters, motion);
        return secondsToEntry != null && secondsToEntry <= APPROACH_WINDOW_SECONDS;
    }
}
