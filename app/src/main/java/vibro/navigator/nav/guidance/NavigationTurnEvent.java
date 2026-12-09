package vibro.navigator.nav.guidance;

import androidx.annotation.NonNull;

import vibro.navigator.nav.route.RouteStartApproach;
import vibro.navigator.nav.route.VoiceHint;

public final class NavigationTurnEvent {
    public enum Type {
        PASSED,
        IMMINENT,
        INITIAL
    }

    @NonNull
    public final Type type;
    @NonNull
    public final VoiceHint hint;
    public final double distanceMeters;
    public final double timeSeconds;
    final boolean preparatory;

    private NavigationTurnEvent(@NonNull Type type, @NonNull VoiceHint hint, double distanceMeters, double timeSeconds,
            boolean preparatory) {
        this.type = type;
        this.hint = hint;
        this.distanceMeters = distanceMeters;
        this.timeSeconds = timeSeconds;
        this.preparatory = preparatory;
    }

    @NonNull
    public static NavigationTurnEvent passed(@NonNull VoiceHint hint) {
        return new NavigationTurnEvent(Type.PASSED, hint, 0.0, 0.0, false);
    }

    @NonNull
    public static NavigationTurnEvent imminent(@NonNull VoiceHint hint, double distanceMeters, double timeSeconds) {
        return imminent(hint, distanceMeters, timeSeconds, false);
    }

    @NonNull
    static NavigationTurnEvent imminent(@NonNull VoiceHint hint, double distanceMeters, double timeSeconds,
            boolean preparatory) {
        return new NavigationTurnEvent(Type.IMMINENT, hint, distanceMeters, timeSeconds, preparatory);
    }

    @NonNull
    public static NavigationTurnEvent initial(@NonNull VoiceHint hint, double distanceMeters, double timeSeconds) {
        return new NavigationTurnEvent(Type.INITIAL, hint, distanceMeters, timeSeconds, false);
    }

    @NonNull
    public static NavigationTurnEvent beeline(double distanceMeters, double timeSeconds) {
        VoiceHint hint = new VoiceHint(0, RouteStartApproach.BEELINE_COMMAND, 0, 0.0, 0);
        return imminent(hint, distanceMeters, timeSeconds);
    }
}
