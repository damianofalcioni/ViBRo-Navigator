package vibro.navigator.nav.route;

import java.util.List;

public final class RoundaboutTraversal {
    // Measure the part of the circle the route actually travels.
    private static final double MAX_SHORT_TRAVERSAL_METERS = 50.0;

    private RoundaboutTraversal() {
    }

    public static boolean containsShortTraversal(List<VoiceHint> hints, PolylineIndex index, double alongTrack) {
        for (VoiceHint hint : hints) {
            if (isShortTraversal(hint, index)
                    && alongTrack >= index.distanceAtPointIndex(hint.indexInTrack)
                    && alongTrack < index.distanceAtPointIndex(hint.roundaboutExitTrackIndex)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isShortTraversal(VoiceHint hint, PolylineIndex index) {
        return hint.roundaboutExitTrackIndex != VoiceHint.UNKNOWN_ROUNDABOUT_EXIT
                && !isLong(index.distanceAtPointIndex(hint.roundaboutExitTrackIndex)
                        - index.distanceAtPointIndex(hint.indexInTrack));
    }

    public static boolean isLong(double traversalMeters) {
        return traversalMeters > MAX_SHORT_TRAVERSAL_METERS;
    }
}
