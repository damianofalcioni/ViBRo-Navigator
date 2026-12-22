package vibro.navigator.nav.session;

import static vibro.navigator.nav.location.NavigationLocationController.DEFAULT_UPDATE_INTERVAL_MS;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.List;

import vibro.navigator.nav.guidance.NavigationRerouteNotice;
import vibro.navigator.nav.guidance.NavigationRouteDeviationHandler.PositionVerification;
import vibro.navigator.nav.guidance.NavigationTurnEvent;
import vibro.navigator.nav.guidance.NavigationWrongDirectionNotice;
import vibro.navigator.nav.guidance.RouteDeviationPolicy;
import vibro.navigator.nav.routing.NavigationRouteRecalculationReason;

public final class NavigationRouteEvaluation {
    private static final long NO_SUGGESTED_INTERVAL = -1L;
    private static final long DEVIATION_CONFIRMATION_INTERVAL_MS = 1_000L;

    private final boolean shouldRecalculateRoute;
    private final boolean requestBeelineRecovery;
    private final boolean stableOnRouteSample;
    private final boolean forwardProgress;
    private final PositionVerification tripPositionVerification;
    private final long suggestedUpdateIntervalMs;
    @Nullable
    final NavigationRouteRecalculationReason recalculationReason;
    @Nullable
    private final RouteDeviationPolicy.Reason pendingDeviationReason;
    @Nullable
    final NavigationRerouteNotice rerouteNotice;
    @Nullable
    final NavigationWrongDirectionNotice wrongDirectionNotice;
    @NonNull
    final List<NavigationTurnEvent> turnEvents;

    private NavigationRouteEvaluation(
            boolean shouldRecalculateRoute,
            boolean stableOnRouteSample,
            long suggestedUpdateIntervalMs,
            @Nullable NavigationRouteRecalculationReason recalculationReason,
            @Nullable RouteDeviationPolicy.Reason pendingDeviationReason,
            @Nullable NavigationRerouteNotice rerouteNotice,
            @Nullable NavigationWrongDirectionNotice wrongDirectionNotice,
            @NonNull List<NavigationTurnEvent> turnEvents
    ) {
        this(shouldRecalculateRoute, stableOnRouteSample, suggestedUpdateIntervalMs, recalculationReason,
                pendingDeviationReason, rerouteNotice, wrongDirectionNotice, turnEvents, false);
    }

    private NavigationRouteEvaluation(boolean shouldRecalculateRoute, boolean stableOnRouteSample,
            long suggestedUpdateIntervalMs, NavigationRouteRecalculationReason recalculationReason,
            RouteDeviationPolicy.Reason pendingDeviationReason, NavigationRerouteNotice rerouteNotice,
            NavigationWrongDirectionNotice wrongDirectionNotice, List<NavigationTurnEvent> turnEvents,
            boolean requestBeelineRecovery) {
        this(shouldRecalculateRoute, stableOnRouteSample, suggestedUpdateIntervalMs, recalculationReason,
                pendingDeviationReason, rerouteNotice, wrongDirectionNotice, turnEvents, requestBeelineRecovery,
                false, PositionVerification.NONE);
    }

    private NavigationRouteEvaluation(boolean shouldRecalculateRoute, boolean stableOnRouteSample,
            long suggestedUpdateIntervalMs, NavigationRouteRecalculationReason recalculationReason,
            RouteDeviationPolicy.Reason pendingDeviationReason, NavigationRerouteNotice rerouteNotice,
            NavigationWrongDirectionNotice wrongDirectionNotice, List<NavigationTurnEvent> turnEvents,
            boolean requestBeelineRecovery, boolean forwardProgress, PositionVerification tripPositionVerification) {
        this.forwardProgress = forwardProgress;
        this.tripPositionVerification = tripPositionVerification;
        this.requestBeelineRecovery = requestBeelineRecovery;
        this.shouldRecalculateRoute = shouldRecalculateRoute;
        this.stableOnRouteSample = stableOnRouteSample;
        this.suggestedUpdateIntervalMs = suggestedUpdateIntervalMs;
        this.recalculationReason = recalculationReason;
        this.pendingDeviationReason = pendingDeviationReason;
        this.rerouteNotice = rerouteNotice;
        this.wrongDirectionNotice = wrongDirectionNotice;
        this.turnEvents = turnEvents;
    }

    @NonNull
    public static NavigationRouteEvaluation requestRecalculation(@Nullable NavigationRerouteNotice rerouteNotice) {
        NavigationRouteRecalculationReason reason = rerouteNotice == null
                ? NavigationRouteRecalculationReason.EXPLICIT
                : NavigationRouteRecalculationReason.ROUTE_DEVIATION;
        return requestRecalculation(rerouteNotice, reason);
    }

    @NonNull
    public static NavigationRouteEvaluation requestRecalculation(
            @Nullable NavigationRerouteNotice rerouteNotice,
            @NonNull NavigationRouteRecalculationReason reason
    ) {
        return requestRecalculation(rerouteNotice, reason, NO_SUGGESTED_INTERVAL);
    }

    @NonNull
    static NavigationRouteEvaluation requestRecalculation(@Nullable NavigationRerouteNotice rerouteNotice,
            NavigationRouteRecalculationReason reason, long suggestedUpdateIntervalMs) {
        return new NavigationRouteEvaluation(
                true,
                false,
                suggestedUpdateIntervalMs,
                reason,
                null,
                rerouteNotice,
                null,
                Collections.emptyList()
        );
    }

    @NonNull
    public static NavigationRouteEvaluation keepRoute(
            @NonNull List<NavigationTurnEvent> turnEvents,
            long suggestedUpdateIntervalMs,
            boolean stableOnRouteSample
    ) {
        return keepRoute(turnEvents, suggestedUpdateIntervalMs, stableOnRouteSample, null);
    }

    @NonNull
    public static NavigationRouteEvaluation keepRoute(
            @NonNull List<NavigationTurnEvent> turnEvents,
            long suggestedUpdateIntervalMs,
            boolean stableOnRouteSample,
            @Nullable NavigationWrongDirectionNotice wrongDirectionNotice
    ) {
        return new NavigationRouteEvaluation(
                false,
                stableOnRouteSample,
                suggestedUpdateIntervalMs,
                null,
                null,
                null,
                wrongDirectionNotice,
                turnEvents
        );
    }

    public boolean shouldRecalculateRoute() {
        return shouldRecalculateRoute;
    }

    static NavigationRouteEvaluation destinationReached(List<NavigationTurnEvent> events, boolean stable) {
        return keepRoute(events, DEFAULT_UPDATE_INTERVAL_MS, stable);
    }

    @NonNull
    public static NavigationRouteEvaluation waitForDeviationConfirmation(
            @NonNull RouteDeviationPolicy.Reason pendingDeviationReason
    ) {
        return new NavigationRouteEvaluation(
                false,
                false,
                DEVIATION_CONFIRMATION_INTERVAL_MS,
                NavigationRouteRecalculationReason.ROUTE_DEVIATION,
                pendingDeviationReason,
                null,
                null,
                Collections.emptyList()
        );
    }

    @NonNull
    NavigationRouteEvaluation asNotificationOnly() {
        if (rerouteNotice == null || !shouldRecalculateRoute) {
            return this;
        }
        return new NavigationRouteEvaluation(
                false,
                stableOnRouteSample,
                suggestedUpdateIntervalMs,
                null,
                null,
                rerouteNotice.asNotificationOnly(),
                wrongDirectionNotice,
                turnEvents
        );
    }

    public boolean isStableOnRouteSample() {
        return stableOnRouteSample;
    }

    boolean hasForwardProgress() {
        return forwardProgress;
    }

    static NavigationRouteEvaluation keepForwardRoute(List<NavigationTurnEvent> turnEvents, long intervalMs,
            boolean stable, boolean forward) {
        return new NavigationRouteEvaluation(false, stable, intervalMs, null, null, null,
                null, turnEvents, false, forward, PositionVerification.NONE);
    }

    static NavigationRouteEvaluation holdForOffTrackPositionVerification(long intervalMs,
            PositionVerification tripPositionVerification) {
        return new NavigationRouteEvaluation(false, false, intervalMs, null, null, null,
                null, Collections.emptyList(), false, false, tripPositionVerification);
    }

    NavigationRouteEvaluation withTripPositionVerification(PositionVerification verification) {
        if (verification == tripPositionVerification) {
            return this;
        }
        return new NavigationRouteEvaluation(shouldRecalculateRoute, stableOnRouteSample, suggestedUpdateIntervalMs,
                recalculationReason, pendingDeviationReason, rerouteNotice, wrongDirectionNotice, turnEvents,
                requestBeelineRecovery, forwardProgress, verification);
    }

    PositionVerification tripPositionVerification() {
        // An independently confirmed departure can replace the active route before the
        // trip-only verification window settles. Commit its short follow-up fixes first.
        if (tripPositionVerification == PositionVerification.PENDING && shouldRecalculateRoute
                && rerouteNotice != null && rerouteNotice.reason == RouteDeviationPolicy.Reason.OFF_TRACK) {
            return PositionVerification.CONFIRMED_OFF_ROUTE;
        }
        return tripPositionVerification;
    }

    public long getSuggestedUpdateIntervalMs() {
        return suggestedUpdateIntervalMs;
    }

    public boolean isRouteDeviationConfirmationPending() {
        return !shouldRecalculateRoute
                && recalculationReason == NavigationRouteRecalculationReason.ROUTE_DEVIATION;
    }

    public static NavigationRouteEvaluation beelineRecovery(
            boolean request,
            @NonNull List<NavigationTurnEvent> turnEvents
    ) {
        return new NavigationRouteEvaluation(false, false, 3_000L,
                NavigationRouteRecalculationReason.BEELINE_RECOVERY, null, null, null, turnEvents, request);
    }

    public boolean shouldSpeculativelyRecalculateRoute() {
        return requestBeelineRecovery || (isRouteDeviationConfirmationPending()
                && pendingDeviationReason == RouteDeviationPolicy.Reason.OFF_TRACK);
    }

    public boolean shouldCancelSpeculativeRouteRecalculation() {
        return !shouldRecalculateRoute
                && recalculationReason != NavigationRouteRecalculationReason.BEELINE_RECOVERY
                && pendingDeviationReason != RouteDeviationPolicy.Reason.OFF_TRACK;
    }

    @Nullable
    public NavigationWrongDirectionNotice getWrongDirectionNotice() {
        return wrongDirectionNotice;
    }
}
