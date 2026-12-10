package vibro.navigator.nav.guidance;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;

/** Allows a second instruction to be heard before two nearby turns exhaust its notice window. */
final class NavigationCloseManeuvers {
    private static final double APPROACH_SECONDS = 8.0;
    private static final double NORMAL_FIX_SECONDS = 3.0;
    private static final double FOLLOW_UP_LEAD_SECONDS = 2.0;
    private static final double FOLLOW_UP_MAX_SECONDS = 5.0;

    @Nullable private TurnEventPlanner.TurnSignal announced;
    private int announcedIndex;

    void reset() {
        announced = null;
    }

    TurnEventPlanner.Progress reconcileProgress(TurnEventPlanner.Progress progress, int index,
            NavigationTurnManeuverCueState cues) {
        TurnEventPlanner.TurnSignal signal = index == announcedIndex ? announced : null;
        if (index >= announcedIndex) {
            reset();
        }
        cues.update(progress.signals);
        if (signal == null) {
            return progress;
        }
        cues.update(List.of(signal));
        var result = new ArrayList<TurnEventPlanner.TurnSignal>();
        for (var candidate : progress.signals) {
            if (candidate.hint != signal.hint) {
                result.add(candidate);
            }
        }
        return new TurnEventPlanner.Progress(progress.nextHintIdx, true, true, progress.advancedPastInstruction,
                result, progress.decision);
    }

    @Nullable
    String fastIntervalReason(NavigationGuidanceHintSequence sequence, GeoJsonRoute route, PolylineIndex index,
            double along, int segment, float speed, float acceleration) {
        if (NavigationRoundaboutAcquisition.shouldPollFast(route, index, along, segment, speed, acceleration)) {
            return "short_roundabout";
        }
        var travel = new Travel(route, index, along, segment, RouteMotionEstimate.withAcceleration(speed, acceleration));
        return shouldPollFast(sequence, travel) ? "close_maneuvers" : null;
    }

    private boolean shouldPollFast(NavigationGuidanceHintSequence sequence, Travel travel) {
        int next = sequence.nextIndex();
        return (isClosePair(sequence, next - 1, travel) || isClosePair(sequence, next, travel))
                && travel.secondsTo(sequence.hintAlongTrackMeters().get(next)) <= APPROACH_SECONDS;
    }

    List<TurnEventPlanner.TurnSignal> withFollowUp(TurnEventPlanner.Progress progress,
            NavigationGuidanceHintSequence sequence, GeoJsonRoute route, PolylineIndex index,
            double along, int segment, float speed, boolean trustworthyProgress) {
        if (!trustworthyProgress || !progress.notified5) {
            return progress.signals;
        }
        var followUp = announceIfNeeded(sequence, new Travel(route, index, along, segment,
                RouteMotionEstimate.speedOnly(speed)));
        if (followUp == null) {
            return progress.signals;
        }
        var signals = new ArrayList<>(progress.signals);
        signals.add(followUp);
        return signals;
    }

    @Nullable
    private TurnEventPlanner.TurnSignal announceIfNeeded(NavigationGuidanceHintSequence sequence, Travel travel) {
        int next = sequence.nextIndex();
        if (announced != null || !isClosePair(sequence, next, travel)
                || travel.secondsTo(sequence.hintAlongTrackMeters().get(next)) > FOLLOW_UP_LEAD_SECONDS) {
            return null;
        }
        double target = sequence.hintAlongTrackMeters().get(next + 1);
        double distance = target - travel.along;
        double seconds = travel.secondsTo(target);
        if (seconds > FOLLOW_UP_MAX_SECONDS
                || !TurnDistanceReliability.isImminentReliable(distance, travel.motion.speedMps, seconds)) {
            return null;
        }
        announcedIndex = next + 1;
        announced = TurnEventPlanner.TurnSignal.imminent(sequence.hints().get(announcedIndex), distance, seconds);
        return announced;
    }

    private static boolean isClosePair(NavigationGuidanceHintSequence sequence, int first, Travel travel) {
        int second = first + 1;
        if (first < 0 || second >= sequence.hints().size()
                || !sequence.hints().get(first).isRoadManeuver() || !sequence.hints().get(second).isRoadManeuver()) {
            return false;
        }
        double start = sequence.hintAlongTrackMeters().get(first);
        double end = sequence.hintAlongTrackMeters().get(second);
        return end > start && travel.secondsBetween(start, end) <= NORMAL_FIX_SECONDS;
    }

    private record Travel(GeoJsonRoute route, PolylineIndex index, double along, int segment, RouteMotionEstimate motion) {
        double secondsTo(double target) {
            if (motion.hasUsableSpeed(RouteTimeEstimator.MIN_LIVE_SPEED_METERS_PER_SECOND)) {
                return Math.max(0.0, target - along) / motion.speedMps;
            }
            return availableSeconds(RouteTimeEstimator.estimateSecondsToAlongTrack(
                    route, index, along, segment, target, motion));
        }

        double secondsBetween(double start, double end) {
            if (motion.hasUsableSpeed(RouteTimeEstimator.MIN_LIVE_SPEED_METERS_PER_SECOND)) {
                return (end - start) / motion.speedMps;
            }
            return availableSeconds(RouteTimeEstimator.estimateSecondsBetweenAlongTrack(route, index, start, end));
        }

        private static double availableSeconds(@Nullable Double seconds) {
            return seconds != null ? seconds : Double.POSITIVE_INFINITY;
        }
    }
}
