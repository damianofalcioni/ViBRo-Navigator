package vibro.navigator.nav.guidance;

import vibro.navigator.nav.directions.DirectionKind;
import vibro.navigator.nav.directions.VoiceHintMapper;
import vibro.navigator.nav.route.VoiceHint;

/** An ordered alert for two maneuvers when a separate second alert could arrive too late. */
public record NavigationTurnPreview(VoiceHint first, double firstDistanceMeters, double firstTimeSeconds,
        VoiceHint followUp, double followUpTimeSeconds, boolean firstAlertDue, boolean firstPreviewRecent) {
    public NavigationTurnPreview(VoiceHint first, double firstDistanceMeters, double firstTimeSeconds,
            VoiceHint followUp, double followUpTimeSeconds, boolean firstAlertDue) {
        this(first, firstDistanceMeters, firstTimeSeconds, followUp, followUpTimeSeconds, firstAlertDue, false);
    }

    public DirectionKind vibrationDirection() {
        var firstDirection = VoiceHintMapper.toDirection(first).kind;
        var followUpDirection = VoiceHintMapper.toDirection(followUp).kind;
        return firstAlertDue || firstDirection == followUpDirection ? firstDirection : DirectionKind.OTHER;
    }

    boolean conveysFollowUpDirection() {
        if (first.isRoundabout() || followUp.isRoundabout()) {
            return false;
        }
        var direction = VoiceHintMapper.toDirection(followUp).kind;
        return switch (direction) {
            // A single vibration reserved for the first turn does not announce a second turn.
            case LEFT, RIGHT -> !firstAlertDue && vibrationDirection() == direction;
            default -> true;
        };
    }
}
