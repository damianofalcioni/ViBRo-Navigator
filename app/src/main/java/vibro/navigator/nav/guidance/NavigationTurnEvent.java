package vibro.navigator.nav.guidance;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.nav.route.RouteStartApproach;
import vibro.navigator.nav.route.VoiceHint;

public final class NavigationTurnEvent {
    public enum Type {
        PASSED,
        IMMINENT,
        INITIAL
    }

    enum Delivery {
        STANDARD,
        PREVIEW,
        ALERT_AFTER_PREVIEW,
        SPEECH_AFTER_PREVIEW,
        SPEECH_AFTER_EXPIRED_PREVIEW;

        boolean playsSpeechOnly() {
            return this == SPEECH_AFTER_PREVIEW || this == SPEECH_AFTER_EXPIRED_PREVIEW;
        }

        Delivery afterPreviewFor(boolean preparatory) {
            return preparatory && this == ALERT_AFTER_PREVIEW ? SPEECH_AFTER_PREVIEW : this;
        }
    }

    @NonNull
    public final Type type;
    @NonNull
    public final VoiceHint hint;
    public final double distanceMeters;
    public final double timeSeconds;
    final boolean preparatory;
    final Delivery delivery;
    @Nullable final NavigationTurnPreview preview;

    private NavigationTurnEvent(@NonNull Type type, @NonNull VoiceHint hint, double distanceMeters, double timeSeconds,
            boolean preparatory, Delivery delivery, @Nullable NavigationTurnPreview preview) {
        this.type = type;
        this.hint = hint;
        this.distanceMeters = distanceMeters;
        this.timeSeconds = timeSeconds;
        this.preparatory = preparatory;
        this.delivery = delivery;
        this.preview = preview;
    }

    @NonNull
    public static NavigationTurnEvent passed(@NonNull VoiceHint hint) {
        return new NavigationTurnEvent(Type.PASSED, hint, 0.0, 0.0, false, Delivery.STANDARD, null);
    }

    @NonNull
    public static NavigationTurnEvent imminent(@NonNull VoiceHint hint, double distanceMeters, double timeSeconds) {
        return imminent(hint, distanceMeters, timeSeconds, false, Delivery.STANDARD);
    }

    @NonNull
    static NavigationTurnEvent imminent(@NonNull VoiceHint hint, double distanceMeters, double timeSeconds,
            boolean preparatory, Delivery delivery) {
        return new NavigationTurnEvent(Type.IMMINENT, hint, distanceMeters, timeSeconds, preparatory, delivery, null);
    }

    static NavigationTurnEvent preview(NavigationTurnPreview preview, double followUpDistanceMeters) {
        return new NavigationTurnEvent(Type.IMMINENT, preview.followUp(), followUpDistanceMeters,
                preview.followUpTimeSeconds(), false, Delivery.PREVIEW, preview);
    }

    @NonNull
    public static NavigationTurnEvent initial(@NonNull VoiceHint hint, double distanceMeters, double timeSeconds) {
        return new NavigationTurnEvent(Type.INITIAL, hint, distanceMeters, timeSeconds, false, Delivery.STANDARD, null);
    }

    @NonNull
    public static NavigationTurnEvent beeline(double distanceMeters, double timeSeconds) {
        VoiceHint hint = new VoiceHint(0, RouteStartApproach.BEELINE_COMMAND, 0, 0.0, 0);
        return imminent(hint, distanceMeters, timeSeconds);
    }
}
