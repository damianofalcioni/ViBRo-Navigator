package vibro.navigator.nav.guidance;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.VoiceHint;

import java.util.List;

final class NavigationTurnManeuverCueState {
    private static final double TURN_CUE_NOTIFICATION_THRESHOLD_SECONDS = 5.0;

    @Nullable
    private VoiceHint activeHint;

    void clear() {
        activeHint = null;
    }

    @Nullable
    VoiceHint activeHint() {
        return activeHint;
    }

    void update(@NonNull List<TurnEventPlanner.TurnSignal> signals, boolean singleInstructionMode) {
        for (TurnEventPlanner.TurnSignal signal : signals) {
            update(signal, singleInstructionMode);
        }
    }

    void clearIfPassed(@NonNull PolylineIndex polylineIndex, double alongTrackMeters) {
        if (activeHint != null && alongTrackMeters >= polylineIndex.distanceAtPointIndex(activeHint.indexInTrack)) {
            clear();
        }
    }

    @NonNull
    static List<NavigationTurnEvent> destinationArrival(int trackIndex) {
        return NavigationArrivalTurnEvents.destinationArrival(trackIndex);
    }

    @NonNull
    static List<NavigationTurnEvent> intermediateArrival(int trackIndex) {
        return NavigationArrivalTurnEvents.intermediateArrival(trackIndex);
    }

    private void update(@NonNull TurnEventPlanner.TurnSignal signal, boolean singleInstructionMode) {
        if (signal.type == TurnEventPlanner.TurnSignal.Type.PASSED) {
            clear();
            return;
        }
        if (isClosestTurnNotification(signal, singleInstructionMode)) {
            activeHint = signal.hint;
        }
    }

    private static boolean isClosestTurnNotification(@NonNull TurnEventPlanner.TurnSignal signal,
            boolean singleInstructionMode) {
        return signal.type == TurnEventPlanner.TurnSignal.Type.IMMINENT
                && !signal.preparatory
                && (!singleInstructionMode || signal.timeSeconds <= TURN_CUE_NOTIFICATION_THRESHOLD_SECONDS)
                && Double.isFinite(signal.timeSeconds)
                && !isSyntheticArrivalHint(signal.hint);
    }

    static boolean isSyntheticArrivalHint(@Nullable VoiceHint hint) {
        return hint != null && (hint.command == NavigationArrivalTurnEvents.DESTINATION_ARRIVAL_COMMAND
                || hint.command == NavigationArrivalTurnEvents.INTERMEDIATE_ARRIVAL_COMMAND);
    }
}
