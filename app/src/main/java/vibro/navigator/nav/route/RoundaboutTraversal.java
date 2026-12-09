package vibro.navigator.nav.route;

import java.util.List;

public final class RoundaboutTraversal {
    // Measure the part of the circle the route actually travels.
    private static final double MAX_SHORT_TRAVERSAL_METERS = 50.0;

    private RoundaboutTraversal() {
    }

    public static boolean containsShortTraversal(List<VoiceHint> hints, PolylineIndex index, double alongTrack) {
        for (VoiceHint hint : hints) {
            if (hint.roundaboutExitTrackIndex == VoiceHint.UNKNOWN_ROUNDABOUT_EXIT) {
                continue;
            }
            double entry = index.distanceAtPointIndex(hint.indexInTrack);
            double exit = index.distanceAtPointIndex(hint.roundaboutExitTrackIndex);
            if (alongTrack >= entry && alongTrack < exit && !isLong(exit - entry)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isLong(double traversalMeters) {
        return traversalMeters > MAX_SHORT_TRAVERSAL_METERS;
    }
}
