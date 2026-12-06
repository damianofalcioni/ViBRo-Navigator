package vibro.navigator.nav.session;


import vibro.navigator.nav.location.NavigationLocationUpdateResult;
import vibro.navigator.nav.routing.PendingRouteRecalculation;
import vibro.navigator.nav.routing.NavigationRouteRequestSnapshot;
import vibro.navigator.nav.routing.NavigationRouteRecalculationReason;
import vibro.navigator.nav.compass.CompassOrientationCue;
import vibro.navigator.nav.guidance.NavigationTurnEvent;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.model.NavState;
import android.content.Context;
import vibro.navigator.nav.location.NavigationLocation;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.nav.format.NavigationTextResources;
import vibro.navigator.nav.route.GeoJsonRoute;

import java.util.Collections;
import java.util.List;

// Session coordinator: explicit state collaborators make navigation handoffs auditable without a generic facade.
public final class NavigationSession {
    final NavigationSessionComponents components = new NavigationSessionComponents();
    @NonNull
    private final NavigationSessionSpeculativeRoutes speculativeRoutes =
            new NavigationSessionSpeculativeRoutes(this);
    @Nullable
    Context textResourcesContext;
    @Nullable
    NavigationTextResources textResources;
    boolean started;
    boolean paused;

    @NonNull
    NavigationRequest currentRequest = new NavigationRequest(null, null, null, Collections.emptyList());

    public void loadRequest(@NonNull NavigationRequest request) {
        currentRequest = request;
        NavigationSessionContextResources.logRequestLoaded(request);
    }

    public boolean start(@NonNull Context context, long nowMs) {
        return NavigationSessionResourceAdapter.start(this, NavigationSessionContextResources.textResources(this, context), nowMs);
    }

    public void stop() {
        started = false;
        paused = false;
        components.routeRequestManager.stop();
    }

    public boolean pause() {
        if (!started || paused) {
            return false;
        }
        paused = true;
        components.tripStatsTracker.breakLocationContinuity();
        components.headingResolver.clearRouteDisagreement();
        components.routeState.clearMotionEvidence(true);
        components.straightLineState.clearMotionEvidence();
        return true;
    }

    public boolean resume() {
        if (!started || !paused) {
            return false;
        }
        paused = false;
        components.headingResolver.clearRouteDisagreement();
        // A route result may have seeded evidence while location evaluation was paused.
        components.routeState.clearMotionEvidence(false);
        components.straightLineState.clearMotionEvidence();
        components.locationEvaluator.resetDepartureMonitoring();
        return true;
    }

    public boolean isPaused() {
        return paused;
    }

    public boolean isStarted() {
        return started;
    }

    public boolean hasActiveRoute() {
        return components.routeState.hasActiveRoute() || (started && currentRequest.isStraightLine());
    }

    @Nullable
    public String buildCurrentRouteGpx(@NonNull Context context) {
        return buildCurrentRouteGpx(NavigationSessionContextResources.textResources(this, context));
    }

    @Nullable
    public String buildCurrentRouteGpx(@NonNull NavigationTextResources textResources) {
        return NavigationSessionRouteExporter.export(
                textResources,
                components.routeState,
                components.straightLineState,
                components.locationState.getLastFilteredLocation(),
                components.acceptedFixHistory.snapshot(),
                currentRequest
        );
    }

    public void onProviderDisabled(@NonNull String provider) {
        components.locationState.onProviderDisabled(provider);
    }

    public void setActiveLocationProviders(@NonNull String providers) {
        components.locationState.setActiveProviders(providers);
    }

    @Nullable
    public NavigationLocation getLastFilteredLocation() {
        return components.locationState.getLastFilteredLocation();
    }

    public float lastFilteredSpeedMps() {
        NavigationLocation lastFiltered = components.locationState.getLastFilteredLocation();
        return lastFiltered == null ? 0f : components.locationState.speedMps(lastFiltered);
    }

    public boolean isLikelyStationaryForOrientation(long nowMs) {
        return components.locationState.isLikelyStationary(nowMs);
    }

    public boolean isRouteCalculationInProgress() {
        return !currentRequest.isStraightLine() && components.routeRequestManager.isRouteCalculationInProgress();
    }

    public boolean canAddBlockedWaypoint() {
        return components.blockedRoadAction.isAvailable(started, paused, currentRequest);
    }

    @Nullable
    public Double currentRouteBearingDegrees() {
        if (currentRequest.isStraightLine()) {
            return components.straightLineState.currentTargetBearingDegrees(
                    currentRequest,
                    components.locationState.getLastFilteredLocation()
            );
        }
        return components.routeState.currentRouteBearingDegrees(components.locationState.getLastFilteredLocation());
    }

    @NonNull
    public NavigationRequest currentNavigationRequest() {
        return currentRequest;
    }

    @NonNull
    public NavigationLocationUpdateResult onRawLocationChanged(@NonNull Context context, @NonNull NavigationLocation location, long nowMs) {
        return NavigationSessionResourceAdapter.onRawLocationChanged(
                this,
                NavigationSessionContextResources.textResources(this, context),
                location,
                nowMs,
                NavigationSessionContextResources.defaultLocationUpdateIntervalMs(),
                isSingleInstructionModeEnabled(context)
        );
    }

    @NonNull
    public NavigationLocationUpdateResult onRawLocationChanged(
            @NonNull Context context,
            @NonNull NavigationLocation location,
            long nowMs,
            long expectedUpdateIntervalMs
    ) {
        return NavigationSessionResourceAdapter.onRawLocationChanged(
                this,
                NavigationSessionContextResources.textResources(this, context),
                location,
                nowMs,
                expectedUpdateIntervalMs,
                isSingleInstructionModeEnabled(context)
        );
    }

    @NonNull
    public NavigationBlockedRoadActionResult performBlockedRoadAction(long nowMs) {
        return components.blockedRoadAction.perform(
                started,
                paused,
                currentRequest,
                components.locationState.getLastFilteredLocation(),
                nowMs,
                () -> speculativeRoutes.cancelRecalculation()
        );
    }

    @Nullable
    public NavigationRouteRequestSnapshot prepareRouteRequest(boolean force, long nowMs) {
        return prepareRouteRequest(force, nowMs, null);
    }

    @Nullable
    public NavigationRouteRequestSnapshot prepareRouteRequest(boolean force, long nowMs, @Nullable String inProgressNotice) {
        return prepareRouteRequest(
                force,
                nowMs,
                inProgressNotice,
                NavigationRouteRecalculationReason.EXPLICIT
        );
    }

    @Nullable
    public NavigationRouteRequestSnapshot prepareRouteRequest(
            boolean force,
            long nowMs,
            @Nullable String inProgressNotice,
            @NonNull NavigationRouteRecalculationReason reason
    ) {
        // A normal/explicit request supersedes any candidate for the previous beeline context.
        components.routeState.beelineRecovery().clearEvidence();
        NavigationRouteRequestSnapshot snapshot = components.routeRequestManager.prepare(
                force,
                nowMs,
                currentRequest,
                components.routeState.remainingIntermediateStops(currentRequest.stops),
                components.locationState.getLastFilteredLocation(),
                components.routeState.copyBlockedPoints(),
                inProgressNotice,
                reason
        );
        components.speculativeRouteState.onRouteRequestPrepared(snapshot, nowMs);
        return snapshot;
    }

    @NonNull
    public List<NavigationTurnEvent> applyRouteResult(
            @NonNull Context context,
            @NonNull NavigationRouteRequestSnapshot snapshot,
            @NonNull GeoJsonRoute newRoute,
            long beganAt,
            long routeAppliedAtElapsedMs
    ) {
        return NavigationSessionResourceAdapter.applyRouteResult(
                this,
                NavigationSessionContextResources.textResources(this, context),
                snapshot,
                newRoute,
                beganAt,
                routeAppliedAtElapsedMs,
                isSingleInstructionModeEnabled(context)
        );
    }

    public boolean isCurrentRouteRequest(@NonNull NavigationRouteRequestSnapshot snapshot) {
        return components.routeRequestManager.isCurrentRequest(snapshot);
    }

    @NonNull
    public NavigationSessionSpeculativeRoutes speculativeRoutes() {
        return speculativeRoutes;
    }

    public boolean applyRouteFailure(
            @NonNull Context context,
            @NonNull NavigationRouteRequestSnapshot snapshot,
            @NonNull Exception error
    ) {
        return NavigationSessionResourceAdapter.applyRouteFailure(
                this,
                NavigationSessionContextResources.textResources(this, context),
                snapshot,
                error
        );
    }

    @Nullable
    public PendingRouteRecalculation consumePendingRouteRecalculation() {
        return components.routeRequestManager.consumePendingRecalculation();
    }

    @NonNull
    public NavState buildState(
            @NonNull Context context,
            long nextEvaluationDeadlineElapsedMs,
            long nowMs,
            @Nullable Integer fixedSatelliteCount,
            @Nullable Double displayHeadingDegrees,
            @Nullable Float displayHeadingAccuracyDegrees
    ) {
        return buildState(
                context,
                nextEvaluationDeadlineElapsedMs,
                nowMs,
                fixedSatelliteCount,
                displayHeadingDegrees,
                displayHeadingAccuracyDegrees,
                null
        );
    }

    @NonNull
    public NavState buildState(
            @NonNull Context context,
            long nextEvaluationDeadlineElapsedMs,
            long nowMs,
            @Nullable Integer fixedSatelliteCount,
            @Nullable Double displayHeadingDegrees,
            @Nullable Float displayHeadingAccuracyDegrees,
            @Nullable CompassOrientationCue orientationCue
    ) {
        return NavigationSessionResourceAdapter.buildState(
                this,
                NavigationSessionContextResources.textResources(this, context),
                nextEvaluationDeadlineElapsedMs,
                nowMs,
                fixedSatelliteCount,
                displayHeadingDegrees,
                displayHeadingAccuracyDegrees,
                orientationCue,
                !NavigationSessionContextResources.isInstantZoomEnabled(context),
                NavigationSessionContextResources.isStationaryFullRouteZoomEnabled(context)
        );
    }

    static boolean isSingleInstructionModeEnabled(@NonNull Context context) {
        return NavigationSessionContextResources.isSingleInstructionModeEnabled(context);
    }

}
