package vibro.navigator.auto;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;

import vibro.navigator.R;
import vibro.navigator.android.language.AndroidAppLanguage;

import vibro.navigator.logging.AppLogger;
import vibro.navigator.nav.compass.NavCompassState;
import vibro.navigator.nav.service.NavigationServiceBinder;
import vibro.navigator.nav.model.NavPauseStatus.LocationAvailability;
import vibro.navigator.nav.model.NavState;

final class ViBRoCarNavigationActions {
    interface BinderProvider {
        @Nullable
        NavigationServiceBinder currentBinder();
    }

    @NonNull
    private final ViBRoCarNavigationController.Host host;
    @NonNull
    private final BinderProvider binderProvider;
    private final CarContext carContext;

    ViBRoCarNavigationActions(
            @NonNull ViBRoCarNavigationController.Host host,
            @NonNull BinderProvider binderProvider,
            @NonNull CarContext carContext
    ) {
        this.host = host;
        this.binderProvider = binderProvider;
        this.carContext = carContext;
    }

    void setCompassStreetViewport(@Nullable NavCompassState compassState) {
        NavigationServiceBinder binder = binderProvider.currentBinder();
        if (binder != null) {
            binder.setCompassStreetViewport(compassState);
        }
    }

    void refreshLocationUpdateSettings() {
        NavigationServiceBinder binder = binderProvider.currentBinder();
        if (binder != null) {
            binder.refreshLocationUpdateSettings();
        }
    }

    void addBlockedWaypoint() {
        NavigationServiceBinder binder = binderForAction("Blocked-road");
        if (binder == null) {
            return;
        }
        if (!binder.canAddBlockedWaypoint()) {
            AppLogger.w(
                    ViBRoCarNavigationController.TAG,
                    "Blocked-road requested while its current action is unavailable"
            );
            return;
        }
        binder.addBlockedWaypoint();
    }

    void onStateChanged(boolean mapVisible, @Nullable NavState previous, NavState current) {
        if (mapVisible && previous != null && !previous.pauseStatus.paused
                && current.pauseStatus.locationAvailability == LocationAvailability.DISABLED) {
            showLocationOffNotice();
        }
    }

    void togglePaused() {
        NavigationServiceBinder binder = binderForAction("Pause/resume");
        if (binder == null) {
            return;
        }
        if (binder.isPaused()) {
            resume(binder);
        } else {
            binder.pause();
        }
    }

    private void resume(NavigationServiceBinder binder) {
        if (!binder.resume()) {
            showLocationOffNotice();
        }
    }

    private void showLocationOffNotice() {
        showToast(R.string.nav_turn_on_location_to_resume, CarToast.LENGTH_SHORT);
    }

    void showToast(int messageId, int duration) {
        String message = AndroidAppLanguage.getString(carContext, messageId);
        CarToast.makeText(carContext, message, duration).show();
    }

    void stopNavigation() {
        NavigationServiceBinder binder = binderForAction("Stop");
        if (binder == null) {
            return;
        }
        binder.stop();
        host.updateCurrentState(null);
    }

    @Nullable
    private NavigationServiceBinder binderForAction(@NonNull String actionName) {
        NavigationServiceBinder binder = binderProvider.currentBinder();
        if (binder != null) {
            return binder;
        }
        AppLogger.w(
                ViBRoCarNavigationController.TAG,
                actionName + " requested before service binding completed"
        );
        return null;
    }


}
