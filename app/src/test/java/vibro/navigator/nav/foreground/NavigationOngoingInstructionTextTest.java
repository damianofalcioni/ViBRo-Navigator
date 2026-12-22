package vibro.navigator.nav.foreground;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

import vibro.navigator.R;
import vibro.navigator.nav.format.TestNavigationTextResources;
import vibro.navigator.nav.guidance.NavigationArrivalTurnEvents;
import vibro.navigator.nav.model.NavGuidanceStatus;
import vibro.navigator.nav.model.NavManeuver;
import vibro.navigator.nav.route.VoiceHint;

public class NavigationOngoingInstructionTextTest {
    private final TestNavigationTextResources resources = TestNavigationTextResources.metric();

    @Test
    public void marksEachInstructionIndependentlyAndLeavesTheSharedLinesUnchanged() {
        var first = new NavManeuver(new VoiceHint(0, 2, 0, 0, 0), "Turn left", 20, 2);
        String next = "↰ 20 m - 2 s - Turn left";
        String following = "↱ 10 m - 1 s - Turn right";
        for (boolean firstUncertain : new boolean[] {true, false}) {
            var guidance = new NavGuidanceStatus(next, following, firstUncertain, !firstUncertain, List.of(first));
            var text = NavigationOngoingInstructionText.from(resources, guidance);
            String markedNext = firstUncertain ? "! " + next : next;
            String markedFollowing = firstUncertain ? following : "! " + following;
            assertEquals(markedNext, text.title());
            assertEquals(markedFollowing, text.collapsedBody());
            assertEquals(markedNext + "\n" + markedFollowing, text.expandedBody());
            assertEquals(next, guidance.nextLine);
            assertEquals(following, guidance.afterNextLine);
        }
    }

    @Test
    public void upcomingArrivalUsesRelativeEstimatesAndNeverClaimsItHasBeenReached() {
        var hint = new VoiceHint(1, NavigationArrivalTurnEvents.DESTINATION_ARRIVAL_COMMAND, 0, 0, 0);
        String reached = resources.getString(R.string.direction_arrive);
        var arrival = new NavManeuver(hint, reached, 20, 3);
        var preview = new NavManeuver(hint, reached, 0, 0);
        var turn = new NavManeuver(new VoiceHint(0, 5, 0, 0, 0), "Turn right", 20, 3);
        var guidance = new NavGuidanceStatus("Turn right", reached, false, true, List.of(turn, arrival), preview);
        var text = NavigationOngoingInstructionText.from(resources, guidance);
        assertEquals("! ■ 0 m - 0 s - Destination", text.collapsedBody());
        assertTrue(text.collapsedBody().contains("0 m"));
        assertTrue(text.collapsedBody().endsWith(resources.getString(R.string.label_destination)));
        assertFalse(text.expandedBody().contains(reached));

        var next = NavigationOngoingInstructionText.from(resources,
                new NavGuidanceStatus(reached, "", false, false, List.of(preview)));
        assertEquals(text.collapsedBody().substring(2), next.title());
        assertEquals(next.title(), next.expandedBody());
        assertEquals(next, NavigationOngoingInstructionText.from(resources,
                NavGuidanceStatus.roadStatus("", NavGuidanceStatus.RoadState.PROJECTED_END)));
        assertTrue(NavigationOngoingInstructionText.arrived(resources).title().endsWith(reached));
    }
}
