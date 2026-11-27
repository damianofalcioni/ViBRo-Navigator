package vibro.navigator.nav.service;


import vibro.navigator.nav.location.NavigationLocationFormatter;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.compass.NavCompassState;
import vibro.navigator.nav.session.NavigationBlockedRoadActionResult;
import android.os.Binder;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

import vibro.navigator.R;
import vibro.navigator.brouter.NogoPoint;
import vibro.navigator.logging.AppLogger;
import vibro.navigator.nav.export.NavigationRouteGpxSource;

public final class NavigationServiceBinder extends Binder {

    private static final String TAG = "NavigationService";

    public interface Host {
        void registerListener(@NonNull NavigationService.Listener listener);

        void unregisterListener(@NonNull NavigationService.Listener listener);

        int listenerCount();

        void emitState();

        void ensureForegroundNotification();

        void setNavigationUiVisible(boolean visible);

        void setCarNavigationClient(boolean connected, boolean visible);

        void setCompassStreetViewport(@Nullable NavCompassState compassState);

        void refreshLocationUpdateSettings();

        boolean isNavigationStarted();

        boolean isNavigationPaused();

        @Nullable
        NavigationLocation getLastFilteredLocation();

        boolean canAddBlockedWaypoint();

        @NonNull
        NavigationBlockedRoadActionResult performBlockedRoadAction();

        @NonNull
        String getString(int resId);

        void requestBlockedRoadRouteRecalculation(@NonNull String inProgressNotice);

        void stopNavigationAndService();

        void pauseNavigation();

        boolean resumeNavigation();

        @Nullable
        String buildCurrentRouteGpx();

        @Nullable
        NavigationRouteGpxSource captureCurrentRouteGpx();

        @NonNull
        List<String> buildCurrentDirectionDetails();
    }

    private final Host host;
    private final NavigationServiceSimulation simulation;
    private final Runnable restartNavigation;

    NavigationServiceBinder(Host host, NavigationServiceSimulation simulation, Runnable restartNavigation) {
        this.host = host;
        this.simulation = simulation;
        this.restartNavigation = restartNavigation;
    }

    public void enableSimulation() { simulation.enable(restartNavigation); }

    public boolean consumeCarSimulationStartNotice() {
        return simulation.consumeCarStartNotice();
    }

    public boolean consumeSimulationStartNotice() {
        return simulation.consumePhoneStartNotice();
    }

    public void registerListener(@NonNull NavigationService.Listener listener) {
        host.registerListener(listener);
        AppLogger.d(TAG, "Listener registered totalListeners=" + host.listenerCount());
        host.emitState();
    }

    public void ensureForegroundNotification() {
        host.ensureForegroundNotification();
    }

    public void setNavigationUiVisible(boolean visible) {
        host.setNavigationUiVisible(visible);
    }

    public void setCarNavigationClient(boolean connected, boolean visible) {
        host.setCarNavigationClient(connected, visible);
    }

    public void setCompassStreetViewport(@Nullable NavCompassState compassState) {
        host.setCompassStreetViewport(compassState);
    }

    public void refreshLocationUpdateSettings() {
        host.refreshLocationUpdateSettings();
    }

    public boolean isNavigationStarted() {
        return host.isNavigationStarted();
    }

    public void unregisterListener(@NonNull NavigationService.Listener listener) {
        host.unregisterListener(listener);
        AppLogger.d(TAG, "Listener unregistered totalListeners=" + host.listenerCount());
    }

    public void addBlockedWaypoint() {
        if (!host.canAddBlockedWaypoint()) {
            AppLogger.w(TAG, "Blocked waypoint requested while blocked-road rerouting is unavailable");
            return;
        }
        if (host.isNavigationPaused()) {
            AppLogger.w(TAG, "Blocked waypoint requested while navigation is paused");
            return;
        }
        NavigationBlockedRoadActionResult result = host.performBlockedRoadAction();
        if (result.isTargetSkipped()) {
            AppLogger.i(TAG, "Active beeline target skipped through blocked-road action");
            host.emitState();
            return;
        }
        NavigationLocation currentLocation = host.getLastFilteredLocation();
        if (currentLocation == null) {
            AppLogger.w(TAG, "Blocked waypoint requested without a current filtered NavigationLocation");
            return;
        }
        if (!result.hasBlockedPoints()) {
            AppLogger.w(TAG, "Blocked-road reroute ignored because no route point ahead could be matched");
            return;
        }
        List<NogoPoint> added = result.addedBlockedPoints;
        AppLogger.i(TAG, "Blocked-road points added added=" + formatNogoPoints(added)
                + " location=" + NavigationLocationFormatter.format(currentLocation));
        host.requestBlockedRoadRouteRecalculation(host.getString(R.string.nav_route_notice_blocked_road_recalculating));
    }

    public boolean canAddBlockedWaypoint() {
        return host.canAddBlockedWaypoint();
    }

    public void stop() {
        AppLogger.i(TAG, "Stop requested through binder");
        host.stopNavigationAndService();
    }

    public void pause() {
        host.pauseNavigation();
    }

    /** Returns false when the user must turn on Android Location first. */
    public boolean resume() {
        return host.resumeNavigation();
    }

    public boolean isPaused() {
        return host.isNavigationPaused();
    }

    @Nullable
    public String buildCurrentRouteGpx() {
        return host.buildCurrentRouteGpx();
    }

    @Nullable
    public NavigationRouteGpxSource captureCurrentRouteGpx() {
        return host.captureCurrentRouteGpx();
    }

    @NonNull
    public List<String> buildCurrentDirectionDetails() {
        return host.buildCurrentDirectionDetails();
    }

    @NonNull
    private static String formatNogoPoints(@NonNull List<NogoPoint> values) {
        if (values.isEmpty()) {
            return "[]";
        }
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                sb.append("; ");
            }
            sb.append(values.get(i));
        }
        sb.append("]");
        return sb.toString();
    }
}
