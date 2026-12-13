package vibro.navigator.nav.guidance;

import vibro.navigator.nav.directions.DirectionKind;
import vibro.navigator.nav.directions.VoiceHintMapper;
import vibro.navigator.nav.route.VoiceHint;

/** An ordered alert for two maneuvers when a separate second alert could arrive too late. */
public record NavigationTurnPreview(VoiceHint first, double firstDistanceMeters, double firstTimeSeconds,
        VoiceHint followUp, double followUpTimeSeconds, boolean firstAlertDue) {
    public DirectionKind vibrationDirection() {
        var firstDirection = VoiceHintMapper.toDirection(first).kind;
        var followUpDirection = VoiceHintMapper.toDirection(followUp).kind;
        return firstAlertDue || firstDirection == followUpDirection ? firstDirection : DirectionKind.OTHER;
    }
}
