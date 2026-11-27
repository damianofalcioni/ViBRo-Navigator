package vibro.navigator.nav.service;

import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.model.NavPauseStatus.LocationAvailability;
import vibro.navigator.nav.startup.NavigationStartupLocationSelector;

final class NavigationServiceLocationPause {
    enum Action { SUSPEND, ACQUIRE, RESUME, REFRESH }

    interface ActionHandler {
        void handle(Action action);
    }

    private final ActionHandler actions;
    private boolean enabled = true;
    private boolean autoPaused;
    private long acquisitionStartedAt = -1L;

    NavigationServiceLocationPause(ActionHandler actions) {
        this.actions = actions;
    }

    void reset() {
        enabled = true;
        autoPaused = false;
        acquisitionStartedAt = -1L;
    }

    void onModeChanged(boolean available, boolean paused, long nowMs) {
        if (enabled == available) {
            return;
        }
        enabled = available;
        if (enabled && autoPaused) {
            acquisitionStartedAt = nowMs;
            actions.handle(Action.ACQUIRE);
            return;
        }
        acquisitionStartedAt = -1L;
        if (!enabled && (!paused || autoPaused)) {
            autoPaused = true;
            actions.handle(Action.SUSPEND);
        } else {
            actions.handle(Action.REFRESH);
        }
    }

    boolean isEnabled() {
        return enabled;
    }

    boolean isAcquiring() {
        return acquisitionStartedAt >= 0L;
    }

    boolean canUseRecoveryFix(NavigationLocation location, long nowMs) {
        long measuredAt = location.getElapsedRealtimeMs();
        return isAcquiring() && measuredAt >= acquisitionStartedAt && measuredAt <= nowMs
                && location.hasAccuracy() && location.getAccuracy() >= 0f
                && NavigationStartupLocationSelector.isUsable(location, nowMs);
    }

    void onRecoveryFixAccepted() {
        autoPaused = false;
        acquisitionStartedAt = -1L;
        actions.handle(Action.RESUME);
    }

    LocationAvailability availability(boolean streamStalled) {
        if (!enabled) {
            return LocationAvailability.DISABLED;
        }
        return isAcquiring() || streamStalled ? LocationAvailability.WAITING : LocationAvailability.AVAILABLE;
    }
}
