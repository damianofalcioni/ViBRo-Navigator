package vibro.navigator.nav.location;


import vibro.navigator.nav.guidance.NavigationRerouteNotice;
import vibro.navigator.nav.guidance.NavigationTurnEvent;
import vibro.navigator.nav.guidance.NavigationWrongDirectionNotice;
import vibro.navigator.nav.routing.NavigationRouteRecalculationReason;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.List;

public final class NavigationLocationUpdateResult {
    private static final long NO_SUGGESTED_INTERVAL = -1L;
    private enum Status { ACCEPTED, DROPPED, ACCEPTED_DUPLICATE }

    private final Status status;
    private final boolean shouldRecalculateRoute;
    private final boolean shouldSpeculativelyRecalculateRoute;
    private final boolean shouldCancelSpeculativeRouteRecalculation;
    private final long suggestedUpdateIntervalMs;
    @Nullable
    private final NavigationRerouteNotice rerouteNotice;
    @Nullable
    private final NavigationRouteRecalculationReason recalculationReason;
    @Nullable
    private final NavigationWrongDirectionNotice wrongDirectionNotice;
    @Nullable
    public final NavigationLocation filteredLocation;
    @NonNull
    public final List<NavigationTurnEvent> turnEvents;

    private NavigationLocationUpdateResult(
            Status status,
            boolean shouldRecalculateRoute,
            boolean shouldSpeculativelyRecalculateRoute,
            boolean shouldCancelSpeculativeRouteRecalculation,
            long suggestedUpdateIntervalMs,
            @Nullable NavigationRerouteNotice rerouteNotice,
            @Nullable NavigationRouteRecalculationReason recalculationReason,
            @Nullable NavigationWrongDirectionNotice wrongDirectionNotice,
            @Nullable NavigationLocation filteredLocation,
            @NonNull List<NavigationTurnEvent> turnEvents
    ) {
        this.status = status;
        this.shouldRecalculateRoute = shouldRecalculateRoute;
        this.shouldSpeculativelyRecalculateRoute = shouldSpeculativelyRecalculateRoute;
        this.shouldCancelSpeculativeRouteRecalculation = shouldCancelSpeculativeRouteRecalculation;
        this.suggestedUpdateIntervalMs = suggestedUpdateIntervalMs;
        this.rerouteNotice = rerouteNotice;
        this.recalculationReason = recalculationReason;
        this.wrongDirectionNotice = wrongDirectionNotice;
        this.filteredLocation = filteredLocation;
        this.turnEvents = turnEvents;
    }

    @NonNull
    public static NavigationLocationUpdateResult dropped() {
        return dropped(false);
    }

    @NonNull
    public static NavigationLocationUpdateResult dropped(boolean acceptedDuplicate) {
        return new NavigationLocationUpdateResult(
                acceptedDuplicate ? Status.ACCEPTED_DUPLICATE : Status.DROPPED,
                false,
                false,
                false,
                NO_SUGGESTED_INTERVAL,
                null,
                null,
                null,
                null,
                Collections.emptyList()
        );
    }

    @NonNull
    public static NavigationLocationUpdateResult accepted(
            @Nullable NavigationLocation filteredLocation,
            boolean shouldRecalculateRoute,
            @Nullable NavigationRerouteNotice rerouteNotice,
            @NonNull List<NavigationTurnEvent> turnEvents,
            long suggestedUpdateIntervalMs
    ) {
        return accepted(
                filteredLocation,
                shouldRecalculateRoute,
                false,
                false,
                rerouteNotice,
                null,
                null,
                turnEvents,
                suggestedUpdateIntervalMs
        );
    }

    @NonNull
    public static NavigationLocationUpdateResult accepted(
            @Nullable NavigationLocation filteredLocation,
            boolean shouldRecalculateRoute,
            @Nullable NavigationRerouteNotice rerouteNotice,
            @Nullable NavigationRouteRecalculationReason recalculationReason,
            @NonNull List<NavigationTurnEvent> turnEvents,
            long suggestedUpdateIntervalMs
    ) {
        return accepted(
                filteredLocation,
                shouldRecalculateRoute,
                false,
                false,
                rerouteNotice,
                recalculationReason,
                null,
                turnEvents,
                suggestedUpdateIntervalMs
        );
    }

    @NonNull
    public static NavigationLocationUpdateResult accepted(
            @Nullable NavigationLocation filteredLocation,
            boolean shouldRecalculateRoute,
            @Nullable NavigationRerouteNotice rerouteNotice,
            @Nullable NavigationRouteRecalculationReason recalculationReason,
            @Nullable NavigationWrongDirectionNotice wrongDirectionNotice,
            @NonNull List<NavigationTurnEvent> turnEvents,
            long suggestedUpdateIntervalMs
    ) {
        return accepted(
                filteredLocation,
                shouldRecalculateRoute,
                false,
                false,
                rerouteNotice,
                recalculationReason,
                wrongDirectionNotice,
                turnEvents,
                suggestedUpdateIntervalMs
        );
    }

    @NonNull
    public static NavigationLocationUpdateResult accepted(
            @Nullable NavigationLocation filteredLocation,
            boolean shouldRecalculateRoute,
            boolean shouldSpeculativelyRecalculateRoute,
            boolean shouldCancelSpeculativeRouteRecalculation,
            @Nullable NavigationRerouteNotice rerouteNotice,
            @Nullable NavigationRouteRecalculationReason recalculationReason,
            @Nullable NavigationWrongDirectionNotice wrongDirectionNotice,
            @NonNull List<NavigationTurnEvent> turnEvents,
            long suggestedUpdateIntervalMs
    ) {
        return new NavigationLocationUpdateResult(
                Status.ACCEPTED,
                shouldRecalculateRoute,
                shouldSpeculativelyRecalculateRoute,
                shouldCancelSpeculativeRouteRecalculation,
                suggestedUpdateIntervalMs,
                rerouteNotice,
                recalculationReason,
                wrongDirectionNotice,
                filteredLocation,
                turnEvents
        );
    }

    public boolean isDropped() {
        return status != Status.ACCEPTED;
    }

    @Nullable
    public NavigationLocation locationForSubscriptionEvidence(@NonNull NavigationLocation deliveredLocation) {
        return status == Status.ACCEPTED_DUPLICATE ? deliveredLocation : filteredLocation;
    }

    public boolean shouldRecalculateRoute() {
        return shouldRecalculateRoute;
    }

    public boolean shouldSpeculativelyRecalculateRoute() {
        return shouldSpeculativelyRecalculateRoute;
    }

    public boolean shouldCancelSpeculativeRouteRecalculation() {
        return shouldCancelSpeculativeRouteRecalculation;
    }

    public long getSuggestedUpdateIntervalMs() {
        return suggestedUpdateIntervalMs;
    }

    @Nullable
    public NavigationRerouteNotice getRerouteNotice() {
        return rerouteNotice;
    }

    @Nullable
    public NavigationRouteRecalculationReason getRecalculationReason() {
        return recalculationReason;
    }

    @Nullable
    public NavigationWrongDirectionNotice getWrongDirectionNotice() {
        return wrongDirectionNotice;
    }
}
