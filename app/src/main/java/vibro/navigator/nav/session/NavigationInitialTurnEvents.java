package vibro.navigator.nav.session;

import androidx.annotation.NonNull;

import java.util.Collections;
import java.util.List;

import vibro.navigator.nav.guidance.NavigationArrivalConfirmation;
import vibro.navigator.nav.guidance.NavigationTurnEvent;
import vibro.navigator.nav.guidance.NavigationTurnState;
import vibro.navigator.nav.route.NavigationRouteGeometryState;

final class NavigationInitialTurnEvents {
    private NavigationInitialTurnEvents() {
    }

    @NonNull
    static List<NavigationTurnEvent> suppressForSingleInstructionMode(
            @NonNull List<NavigationTurnEvent> events,
            boolean singleInstructionMode
    ) {
        return singleInstructionMode ? Collections.emptyList() : events;
    }

    static List<NavigationTurnEvent> preferDueReplacementTurn(NavigationRouteResultInput input,
            NavigationRouteGeometryState geometry, NavigationTurnState turnState, List<NavigationTurnEvent> initialEvents,
            boolean eligibleHandoff, float speedMps, float accuracy) {
        var fix = input.lastFiltered;
        if (!eligibleHandoff || fix == null || !input.hasFreshLocation()
                || !NavigationArrivalConfirmation.hasUsableAccuracy(fix, accuracy)) {
            return initialEvents;
        }
        var match = geometry.match(fix, accuracy);
        if (match == null) {
            return initialEvents;
        }
        var due = turnState.announceDueTurnAtRouteHandoff(input.route, geometry.polylineIndex(), match, speedMps, accuracy,
                input.singleInstructionMode);
        return due.isEmpty() ? initialEvents : due;
    }
}
