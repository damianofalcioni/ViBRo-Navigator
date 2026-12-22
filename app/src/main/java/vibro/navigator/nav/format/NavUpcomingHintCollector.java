package vibro.navigator.nav.format;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import vibro.navigator.nav.guidance.RouteTimeEstimator;
import vibro.navigator.nav.model.NavTarget;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.RouteStartApproach;
import vibro.navigator.nav.route.VoiceHint;

final class NavUpcomingHintCollector {
    private static final double TRACK_INDEX_TOLERANCE_METERS = 1.0;
    private static final Comparator<Candidate> DISPLAY_ORDER = (first, second) -> {
        int distanceOrder = Double.compare(first.distanceMeters, second.distanceMeters);
        return distanceOrder != 0 ? distanceOrder
                : Integer.compare(arrivalSortPriority(first.hint.command), arrivalSortPriority(second.hint.command));
    };

    private NavUpcomingHintCollector() {
    }

    @NonNull
    static List<NavUpcomingHint> collect(
            @NonNull GeoJsonRoute route,
            @NonNull PolylineIndex index,
            double alongTrackMeters,
            int hintIdx,
            int currentSegmentIndex,
            float speedMps,
            @NonNull List<NavTarget> targets,
            int intermediateDestinationReachedTrackIndex,
            int maxHintCount
    ) {
        List<NavUpcomingHint> result = new ArrayList<>();
        if (maxHintCount <= 0 || route.track.isEmpty()) {
            return result;
        }
        int startHintIdx = Math.max(0, hintIdx);
        List<Candidate> candidates = routeCandidates(route, index, alongTrackMeters, startHintIdx);
        addIntermediateStops(candidates, index, route.track.size() - 1, alongTrackMeters, targets,
                intermediateDestinationReachedTrackIndex);
        addSyntheticArrival(candidates, route, index, alongTrackMeters, startHintIdx, maxHintCount);
        // Sort by distance and arrival priority, retaining the original order of ties.
        // Only the chosen rows need ETA interpolation, even when the route has hundreds of turns.
        Collections.sort(candidates, DISPLAY_ORDER);
        int count = Math.min(maxHintCount, candidates.size());
        for (int i = 0; i < count; i++) {
            Candidate candidate = candidates.get(i);
            Double seconds = RouteTimeEstimator.estimateSecondsToAlongTrack(
                    route, index, alongTrackMeters, currentSegmentIndex, candidate.alongTrackMeters, speedMps);
            result.add(new NavUpcomingHint(candidate.hint, candidate.distanceMeters,
                    seconds != null ? seconds : Double.NaN));
        }
        return result;
    }

    private static List<Candidate> routeCandidates(GeoJsonRoute route, PolylineIndex index,
            double alongTrackMeters, int startHintIdx) {
        List<Candidate> candidates = new ArrayList<>();
        for (int i = startHintIdx; i < route.voiceHints.size(); i++) {
            VoiceHint hint = route.voiceHints.get(i);
            double hintDistance = index.distanceAtPointIndex(hint.indexInTrack);
            // A reached beeline start is represented by active direct guidance, not a future turn.
            if (hint.command != RouteStartApproach.BEELINE_COMMAND || hintDistance > alongTrackMeters) {
                candidates.add(Candidate.at(hint, hintDistance, alongTrackMeters));
            }
        }
        return candidates;
    }

    private static void addIntermediateStops(List<Candidate> candidates, PolylineIndex index, int lastTrackIndex,
            double alongTrackMeters, List<NavTarget> targets, int reachedTrackIndex) {
        for (int i = 0; i < targets.size() - 1; i++) {
            NavTarget target = targets.get(i);
            if (target.alongTrackMeters <= alongTrackMeters) {
                continue;
            }
            int trackIndex = target.trackIndex >= 0 ? Math.min(target.trackIndex, lastTrackIndex)
                    : index.firstPointAtOrAfterDistance(target.alongTrackMeters - TRACK_INDEX_TOLERANCE_METERS);
            if (!isReachedIntermediateTarget(index, target, trackIndex, reachedTrackIndex)) {
                var hint = new VoiceHint(trackIndex, NavArrivalHintFactory.INTERMEDIATE_ARRIVAL_COMMAND, 0, 0.0, 0);
                candidates.add(Candidate.at(hint, target.alongTrackMeters, alongTrackMeters));
            }
        }
    }

    private static void addSyntheticArrival(List<Candidate> candidates, GeoJsonRoute route, PolylineIndex index,
            double alongTrackMeters, int startHintIdx, int maxHintCount) {
        double destinationDistance = index.distanceAtPointIndex(route.track.size() - 1);
        if (destinationDistance <= alongTrackMeters
                || (candidates.size() >= maxHintCount && hasHintBeforeEnd(candidates, index, destinationDistance))) {
            return;
        }
        VoiceHint arrival = NavArrivalHintFactory.syntheticArrivalUnlessProvided(route, startHintIdx);
        if (arrival != null) {
            candidates.add(Candidate.at(arrival, destinationDistance, alongTrackMeters));
        }
    }

    private static boolean isReachedIntermediateTarget(PolylineIndex index, NavTarget target, int targetTrackIndex,
            int reachedTrackIndex) {
        return reachedTrackIndex >= 0 && (targetTrackIndex == reachedTrackIndex
                || Math.abs(index.distanceAtPointIndex(reachedTrackIndex) - target.alongTrackMeters)
                <= TRACK_INDEX_TOLERANCE_METERS);
    }

    private static int arrivalSortPriority(int command) {
        if (command == NavArrivalHintFactory.INTERMEDIATE_ARRIVAL_COMMAND) {
            return 0;
        }
        return command == NavArrivalHintFactory.ARRIVAL_COMMAND ? 2 : 1;
    }

    private static boolean hasHintBeforeEnd(List<Candidate> candidates, PolylineIndex index, double endDistance) {
        for (Candidate candidate : candidates) {
            if (index.distanceAtPointIndex(candidate.hint.indexInTrack) < endDistance) {
                return true;
            }
        }
        return false;
    }

    private record Candidate(VoiceHint hint, double alongTrackMeters, double distanceMeters) {
        static Candidate at(VoiceHint hint, double targetMeters, double currentMeters) {
            return new Candidate(hint, targetMeters, Math.max(0.0, targetMeters - currentMeters));
        }
    }
}
