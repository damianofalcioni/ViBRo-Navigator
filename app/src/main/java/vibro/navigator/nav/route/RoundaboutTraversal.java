package vibro.navigator.nav.route;

import androidx.annotation.Nullable;

import java.util.List;

public final class RoundaboutTraversal {
    // Measure the part of the circle the route actually travels.
    private static final double MAX_SHORT_TRAVERSAL_METERS = 50.0;

    private RoundaboutTraversal() {
    }

    @Nullable
    public static VoiceHint shortTraversalAtOrAhead(List<VoiceHint> hints, PolylineIndex index, double alongTrack) {
        for (VoiceHint hint : hints) {
            if (isShortTraversal(hint, index)
                    && alongTrack < index.distanceAtPointIndex(hint.roundaboutExitTrackIndex)) {
                return hint;
            }
        }
        return null;
    }

    public static boolean isShortTraversal(VoiceHint hint, PolylineIndex index) {
        return hint.roundaboutExitTrackIndex != VoiceHint.UNKNOWN_ROUNDABOUT_EXIT
                && !isLong(index.distanceAtPointIndex(hint.roundaboutExitTrackIndex)
                        - index.distanceAtPointIndex(hint.indexInTrack));
    }

    @Nullable
    public static VoiceHint verifiedTraversalAtOrAhead(List<VoiceHint> hints, PolylineIndex index, double alongTrack) {
        for (VoiceHint hint : hints) {
            if (hint.roundaboutExitTrackIndex != VoiceHint.UNKNOWN_ROUNDABOUT_EXIT
                    && index.distanceAtPointIndex(hint.roundaboutExitTrackIndex) > alongTrack) {
                return hint;
            }
        }
        return null;
    }

    public static boolean isLong(double traversalMeters) {
        return traversalMeters > MAX_SHORT_TRAVERSAL_METERS;
    }
}
