package vibro.navigator.nav.session;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import vibro.navigator.R;
import vibro.navigator.nav.compass.CompassOrientationCue;
import vibro.navigator.nav.model.NavGuidanceStatus;
import vibro.navigator.nav.model.NavState;
import vibro.navigator.nav.time.NavigationDisplayTime;
import vibro.navigator.logging.AppLogger;
import vibro.navigator.nav.format.AndroidNavigationTextResources;
import vibro.navigator.nav.format.NavigationTextResources;
import vibro.navigator.nav.foreground.NavigationNotificationText;
import vibro.navigator.nav.location.NavigationLocationController;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationLocationUpdateResult;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.settings.AppCompassSettings;
import vibro.navigator.settings.AppNotificationSettings;

public final class NavigationSessionContextResources {
    private static final String TAG = "NavigationSession";

    private NavigationSessionContextResources() {
    }

    public static boolean isDestinationReached(@NonNull NavigationSession session) {
        return session.currentRequest.isStraightLine()
                ? session.components.straightLineState.isDestinationReachedForDisplay()
                : session.components.routeState.isDestinationReached();
    }

    @NonNull
    public static NavigationLocationUpdateResult onStartupLocationSeed(NavigationSession session, Context context,
            NavigationLocation seed, long nowMs, long expectedUpdateIntervalMs) {
        session.components.routeState.setSingleInstructionMode(NavigationSession.isSingleInstructionModeEnabled(context));
        return session.components.locationEvaluator.onStartupLocationSeed(
                textResources(session, context), session.currentRequest, seed, nowMs, expectedUpdateIntervalMs);
    }

    public static void prepareProviderRecovery(@NonNull NavigationSession session) {
        session.components.locationState.prepareProviderRecovery();
    }

    @NonNull
    public static NavigationLocationUpdateResult onRecoveryLocation(NavigationSession session, Context context,
            NavigationLocation location, long nowMs, long expectedUpdateIntervalMs, Runnable onAccepted) {
        session.components.routeState.setSingleInstructionMode(isSingleInstructionModeEnabled(context));
        return session.components.locationEvaluator.onRecoveryLocation(textResources(session, context),
                session.currentRequest, location, nowMs, expectedUpdateIntervalMs, onAccepted);
    }

    @NonNull
    public static NavigationNotificationText buildOngoingInstruction(@NonNull NavigationSession session, @NonNull Context context,
            long nowElapsedMs, boolean waitingForFix, @Nullable NavGuidanceStatus visibleGuidance) {
        if (!session.isStarted() || session.isPaused()) {
            return NavigationNotificationText.EMPTY;
        }
        var resources = textResources(session, context);
        if (!isDestinationReached(session)) {
            int status = ongoingStatusResource(session, waitingForFix);
            if (status != 0) {
                return new NavigationNotificationText(resources.getString(status));
            }
        }
        NavGuidanceStatus guidance = visibleGuidance != null ? visibleGuidance
                : session.components.directionDetailsBuilder.buildUpcoming(resources, session.currentRequest, nowElapsedMs);
        // Only actionable instructions get a wrapping duplicate of the title in the expanded body.
        return guidance.maneuvers.isEmpty() ? new NavigationNotificationText(guidance.nextLine)
                : NavigationNotificationText.instructions(guidance.nextLine, guidance.afterNextLine);
    }

    private static int ongoingStatusResource(NavigationSession session, boolean waitingForFix) {
        if (waitingForFix) {
            return R.string.nav_waiting_for_location_title;
        }
        var routeRequests = session.components.routeRequestManager;
        if (routeRequests.isVisibleRouteCalculationInProgress()) {
            return R.string.nav_calculating_route_title;
        }
        if (!session.hasActiveRoute() && routeRequests.getLastRouteFailure() != null) {
            return R.string.nav_route_unavailable_title;
        }
        return session.components.locationState.getLastFilteredLocation() == null || !session.hasActiveRoute()
                ? R.string.nav_waiting_for_location_title : 0;
    }

    @NonNull
    public static NavState buildState(
            @NonNull NavigationSession session,
            @NonNull Context context,
            long nextEvaluationDeadlineElapsedMs,
            @NonNull NavigationDisplayTime time,
            @Nullable Integer fixedSatelliteCount,
            @Nullable Double displayHeadingDegrees,
            @Nullable Float displayHeadingAccuracyDegrees,
            @Nullable CompassOrientationCue orientationCue
    ) {
        return NavigationSessionResourceAdapter.buildState(
                session,
                textResources(session, context),
                nextEvaluationDeadlineElapsedMs,
                time,
                fixedSatelliteCount,
                displayHeadingDegrees,
                displayHeadingAccuracyDegrees,
                orientationCue,
                !isInstantZoomEnabled(context),
                isStationaryFullRouteZoomEnabled(context)
        );
    }

    @NonNull
    static NavigationTextResources textResources(
            @NonNull NavigationSession session,
            @NonNull Context context
    ) {
        if (session.textResources == null || context != session.textResourcesContext) {
            session.textResourcesContext = context;
            session.textResources = new AndroidNavigationTextResources(context);
        }
        return session.textResources;
    }

    static void logRequestLoaded(@NonNull NavigationRequest request) {
        AppLogger.i(TAG, "Navigation request loaded " + request.describe());
    }

    static long defaultLocationUpdateIntervalMs() {
        return NavigationLocationController.DEFAULT_UPDATE_INTERVAL_MS;
    }

    static boolean isInstantZoomEnabled(@NonNull Context context) {
        return AppCompassSettings.isInstantZoomEnabled(context);
    }

    static boolean isStationaryFullRouteZoomEnabled(@NonNull Context context) {
        return AppCompassSettings.isStationaryFullRouteZoomEnabled(context);
    }

    static boolean isSingleInstructionModeEnabled(@NonNull Context context) {
        return AppNotificationSettings.isSingleInstructionModeEnabled(context);
    }
}
