package vibro.navigator.auto;

import static androidx.car.app.navigation.model.TravelEstimate.REMAINING_TIME_UNKNOWN;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.car.app.navigation.model.Maneuver;
import androidx.car.app.navigation.model.Trip;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import vibro.navigator.R;
import vibro.navigator.nav.format.AndroidNavigationTextResources;
import vibro.navigator.nav.model.NavGuidanceStatus;
import vibro.navigator.nav.model.NavState;
import vibro.navigator.nav.presentation.NavStateResourceComposer;

@RunWith(RobolectricTestRunner.class)
public class ViBRoCarTripGplayTest {
    private final Context context = ApplicationProvider.getApplicationContext();
    private final NavState base = CarNavigationTestStates.active(false, false);

    @Test
    public void roadInterruptionsPublishNeutralClusterStepsRatherThanLoadingOrOldManeuvers() {
        var resources = new AndroidNavigationTextResources(context);
        var icons = ViBRoCarManeuvers.Icons.from(context);
        var loading = ViBRoCarTrip.from(NavStateResourceComposer.calculatingRoute(resources), false, icons);
        assertTrue(loading.isLoading());
        assertTrue(loading.getSteps().isEmpty());

        var offRoute = clusterStatus(NavGuidanceStatus.RoadState.OFF_ROUTE, R.string.notification_off_route_title, icons);
        assertNotNull(offRoute.getSteps().get(0).getManeuver().getIcon());
        assertFalse(ViBRoCarTrip.sameProgress(offRoute, loading));
        var reversed = clusterStatus(NavGuidanceStatus.RoadState.WRONG_DIRECTION,
                R.string.notification_wrong_direction_title, icons);
        assertFalse(ViBRoCarTrip.sameProgress(reversed, offRoute));
        assertFalse(ViBRoCarTrip.sameProgress(ViBRoCarTrip.from(base, false, icons), reversed));
    }

    private Trip clusterStatus(NavGuidanceStatus.RoadState roadState, int title, ViBRoCarManeuvers.Icons icons) {
        String cue = context.getString(title);
        var trip = ViBRoCarTrip.from(new NavState(base.routeStatus.withGuidance(NavGuidanceStatus.roadStatus(cue, roadState)),
                base.gpsStatus, base.pauseStatus, base.tripStatus), false, icons);
        assertFalse(trip.isLoading());
        assertEquals(1, trip.getSteps().size());
        assertEquals(cue, trip.getSteps().get(0).getCue().toString());
        assertEquals(Maneuver.TYPE_UNKNOWN, trip.getSteps().get(0).getManeuver().getType());
        assertEquals(REMAINING_TIME_UNKNOWN, trip.getStepTravelEstimates().get(0).getRemainingTimeSeconds());
        return trip;
    }
}
