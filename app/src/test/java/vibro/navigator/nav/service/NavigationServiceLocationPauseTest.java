package vibro.navigator.nav.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.model.NavPauseStatus.LocationAvailability;
import vibro.navigator.nav.service.NavigationServiceLocationPause.Action;

public class NavigationServiceLocationPauseTest {
    private final List<Action> actions = new ArrayList<>();
    private final NavigationServiceLocationPause pause = new NavigationServiceLocationPause(actions::add);

    @Test
    public void automaticPauseWaitsForNewUsableFixAndRestartsAcquisitionAfterAnotherToggle() {
        pause.onModeChanged(false, false, 1_000);
        pause.onModeChanged(false, true, 1_100);
        assertEquals(LocationAvailability.DISABLED, pause.availability(false));
        pause.onModeChanged(true, true, 2_000);
        assertEquals(LocationAvailability.WAITING, pause.availability(false));
        assertFalse(pause.canUseRecoveryFix(fix(1_999, 5), 2_500));
        assertFalse(pause.canUseRecoveryFix(fix(2_500, 60), 2_500));
        assertFalse(pause.canUseRecoveryFix(fix(2_501, 5), 2_500));
        assertTrue(pause.canUseRecoveryFix(fix(2_500, 5), 2_500));

        pause.onModeChanged(false, true, 3_000);
        assertFalse(pause.canUseRecoveryFix(fix(3_500, 5), 3_500));
        pause.onModeChanged(true, true, 4_000);
        assertFalse(pause.canUseRecoveryFix(fix(3_999, 5), 4_500));
        assertTrue(pause.canUseRecoveryFix(fix(4_500, 5), 4_500));
        pause.onRecoveryFixAccepted();

        assertEquals(LocationAvailability.AVAILABLE, pause.availability(false));
        assertEquals(List.of(Action.SUSPEND, Action.ACQUIRE, Action.SUSPEND, Action.ACQUIRE, Action.RESUME), actions);
    }

    @Test
    public void manualPauseAndSignalLossNeverStartAutomaticResume() {
        pause.onModeChanged(false, true, 1_000);
        assertFalse(pause.isEnabled());
        pause.onModeChanged(true, true, 2_000);
        assertTrue(pause.isEnabled());
        assertFalse(pause.isAcquiring());
        assertFalse(pause.canUseRecoveryFix(fix(2_500, 5), 2_500));
        assertEquals(LocationAvailability.WAITING, pause.availability(true));
        assertEquals(List.of(Action.REFRESH, Action.REFRESH), actions);
    }

    private static NavigationLocation fix(long timestampMs, float accuracy) {
        NavigationLocation fix = new NavigationLocation("gps");
        fix.setTime(timestampMs, timestampMs);
        fix.setAccuracy(accuracy);
        return fix;
    }
}
