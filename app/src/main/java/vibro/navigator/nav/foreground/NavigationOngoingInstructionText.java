package vibro.navigator.nav.foreground;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.R;
import vibro.navigator.nav.directions.VoiceHintMapper;
import vibro.navigator.nav.format.NavigationTextFormatter;
import vibro.navigator.nav.format.NavigationTextResources;
import vibro.navigator.nav.guidance.NavigationArrivalTurnEvents;
import vibro.navigator.nav.model.NavGuidanceStatus;
import vibro.navigator.nav.model.NavManeuver;
import vibro.navigator.nav.route.VoiceHint;

/** Phone-only presentation. Keep the shared/car guidance and transient alerts unchanged. */
public final class NavigationOngoingInstructionText {
    private static final int ARRIVAL = NavigationArrivalTurnEvents.DESTINATION_ARRIVAL_COMMAND;
    private static final VoiceHint ARRIVAL_HINT = new VoiceHint(0, ARRIVAL, 0, 0, 0);

    private NavigationOngoingInstructionText() { }

    @NonNull
    public static NavigationNotificationText arrived(@NonNull NavigationTextResources resources) {
        return new NavigationNotificationText(NavigationTextFormatter.formatTurnNotification(
                resources, ARRIVAL_HINT, 0.0, 0.0));
    }

    @NonNull
    public static NavigationNotificationText from(@NonNull NavigationTextResources resources,
            @NonNull NavGuidanceStatus guidance) {
        if (guidance.roadState == NavGuidanceStatus.RoadState.PROJECTED_END) {
            return NavigationNotificationText.instructions(
                    upcomingDestination(resources, 0.0, 0.0), "");
        }
        if (guidance.maneuvers.isEmpty()) {
            return new NavigationNotificationText(guidance.nextLine);
        }
        return NavigationNotificationText.instructions(
                line(resources, guidance.nextLine, guidance.maneuvers.get(0), guidance.nextUncertain),
                line(resources, guidance.afterNextLine, guidance.followingPreview, guidance.afterNextUncertain));
    }

    private static String line(NavigationTextResources resources, String displayed,
            @Nullable NavManeuver maneuver, boolean uncertain) {
        if (displayed.isEmpty()) {
            return displayed;
        }
        String text = maneuver != null && maneuver.hint.command == ARRIVAL
                ? upcomingDestination(resources, maneuver.distanceMeters, maneuver.timeSeconds)
                : displayed;
        return uncertain ? "! " + text : text;
    }

    private static String upcomingDestination(NavigationTextResources resources, double distanceMeters, double timeSeconds) {
        return resources.getString(R.string.format_turn_notification,
                NavigationTextFormatter.formatDirectionSymbol(VoiceHintMapper.toDirection(ARRIVAL_HINT)),
                NavigationTextFormatter.formatDistance(resources, distanceMeters),
                NavigationTextFormatter.formatTimeSeconds(resources, timeSeconds), resources.getString(R.string.label_destination));
    }
}
