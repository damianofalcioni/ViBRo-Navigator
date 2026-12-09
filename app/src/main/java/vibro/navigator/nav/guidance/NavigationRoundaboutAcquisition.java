package vibro.navigator.nav.guidance;

import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.RoundaboutTraversal;
import vibro.navigator.nav.route.VoiceHint;

final class NavigationRoundaboutAcquisition {
    private static final double APPROACH_WINDOW_SECONDS = 8.0;
    private static final double EXIT_CONFIRMATION_METERS = 8.0;

    private NavigationRoundaboutAcquisition() {
    }

    static boolean shouldPollFast(GeoJsonRoute route, PolylineIndex index,
            double alongTrackMeters, int currentSegmentIndex, float speedMps, float accelerationMps2) {
        // A wrong exit can keep matching the end of the circle until the off-route checks have enough evidence.
        VoiceHint roundabout = RoundaboutTraversal.shortTraversalAtOrAhead(
                route.voiceHints, index, alongTrackMeters - EXIT_CONFIRMATION_METERS);
        if (roundabout == null) {
            return false;
        }
        double entryMeters = index.distanceAtPointIndex(roundabout.indexInTrack);
        if (alongTrackMeters >= entryMeters) {
            return true;
        }
        Double secondsToEntry = RouteTimeEstimator.estimateSecondsToAlongTrack(route, index, alongTrackMeters,
                currentSegmentIndex, entryMeters, RouteMotionEstimate.withAcceleration(speedMps, accelerationMps2));
        return secondsToEntry != null && secondsToEntry <= APPROACH_WINDOW_SECONDS;
    }
}
