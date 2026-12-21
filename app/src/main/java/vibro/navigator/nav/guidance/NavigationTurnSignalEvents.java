package vibro.navigator.nav.guidance;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import vibro.navigator.nav.route.VoiceHint;

/** Definitive arrival comes only from arrival confirmation, never from an ETA hint signal. */
final class NavigationTurnSignalEvents {
    private NavigationTurnSignalEvents() { }

    static List<NavigationTurnEvent> empty() { return new ArrayList<>(); }

    static List<NavigationTurnEvent> single(@Nullable TurnEventPlanner.TurnSignal signal) {
        List<NavigationTurnEvent> result = empty();
        if (signal != null) {
            append(result, signal, null, NavigationTurnEvent.Delivery.STANDARD);
        }
        return result;
    }

    static List<NavigationTurnEvent> convert(List<TurnEventPlanner.TurnSignal> signals, @Nullable VoiceHint previewed,
            NavigationTurnEvent.Delivery previewDelivery) {
        List<NavigationTurnEvent> events = empty();
        for (TurnEventPlanner.TurnSignal signal : signals) {
            append(events, signal, previewed, previewDelivery);
        }
        return events;
    }

    static boolean containsImminent(List<NavigationTurnEvent> events) {
        for (NavigationTurnEvent event : events) {
            if (isVisualAlert(event)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    static NavigationTurnEvent takeVisualAlert(List<NavigationTurnEvent> events, VoiceHint hint) {
        var candidates = events.iterator();
        while (candidates.hasNext()) {
            var event = candidates.next();
            if (event.hint == hint && isVisualAlert(event)) {
                candidates.remove();
                return event;
            }
        }
        return null;
    }

    private static boolean isVisualAlert(NavigationTurnEvent event) {
        return event.type == NavigationTurnEvent.Type.IMMINENT && !event.delivery.playsSpeechOnly();
    }

    private static void append(List<NavigationTurnEvent> events, TurnEventPlanner.TurnSignal signal,
            @Nullable VoiceHint previewed, NavigationTurnEvent.Delivery previewDelivery) {
        if (NavigationTurnManeuverCueState.isSyntheticArrivalHint(signal.hint)) {
            return;
        }
        switch (signal.type) {
            case PASSED:
                events.add(NavigationTurnEvent.passed(signal.hint));
                break;
            case INITIAL:
                events.add(NavigationTurnEvent.initial(signal.hint, signal.distanceMeters, signal.timeSeconds));
                break;
            case IMMINENT:
                events.add(NavigationTurnEvent.imminent(
                        signal.hint, signal.distanceMeters, signal.timeSeconds, signal.preparatory,
                        signal.hint == previewed ? previewDelivery.afterPreviewFor(signal.preparatory)
                                : NavigationTurnEvent.Delivery.STANDARD));
                break;
        }
    }
}
