package vibro.navigator.nav.guidance;

import androidx.annotation.Nullable;

import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.RoundaboutTraversal;
import vibro.navigator.nav.route.VoiceHint;

final class NavigationRoundaboutAcquisition {
    private static final double APPROACH_WINDOW_SECONDS = 8.0;

    private NavigationRoundaboutAcquisition() {
    }

    static boolean shouldPollFast(GeoJsonRoute route, PolylineIndex index, @Nullable VoiceHint next,
            double alongTrackMeters, int currentSegmentIndex, float speedMps, float accelerationMps2) {
        if (RoundaboutTraversal.containsShortTraversal(route.voiceHints, index, alongTrackMeters)) {
            return true;
        }
        if (next == null || !RoundaboutTraversal.isShortTraversal(next, index)) {
            return false;
        }
        double entryMeters = index.distanceAtPointIndex(next.indexInTrack);
        if (alongTrackMeters >= entryMeters) {
            return false;
        }
        Double secondsToEntry = RouteTimeEstimator.estimateSecondsToAlongTrack(route, index, alongTrackMeters,
                currentSegmentIndex, entryMeters, RouteMotionEstimate.withAcceleration(speedMps, accelerationMps2));
        return secondsToEntry != null && secondsToEntry <= APPROACH_WINDOW_SECONDS;
    }
}
