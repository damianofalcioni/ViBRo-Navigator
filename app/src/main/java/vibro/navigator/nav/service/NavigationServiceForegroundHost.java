package vibro.navigator.nav.service;


import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.nav.foreground.NavigationForegroundController;
import vibro.navigator.nav.foreground.NavigationForegroundCoordinator;
import vibro.navigator.nav.foreground.NavigationNotificationText;
import vibro.navigator.nav.model.NavGuidanceStatus;
import vibro.navigator.nav.session.NavigationSession;
import vibro.navigator.nav.session.NavigationSessionContextResources;

public final class NavigationServiceForegroundHost implements NavigationForegroundCoordinator.Host {
    public interface ForegroundControllerSupplier {
        @Nullable
        NavigationForegroundController get();
    }

    private final ForegroundControllerSupplier foregroundControllerSupplier;
    private final Runnable foregroundPromotion;
    private final Runnable navigationStop;
    private final Runnable serviceStop;

    public NavigationServiceForegroundHost(
            @NonNull ForegroundControllerSupplier foregroundControllerSupplier,
            @NonNull Runnable foregroundPromotion,
            @NonNull Runnable navigationStop,
            @NonNull Runnable serviceStop
    ) {
        this.foregroundControllerSupplier = foregroundControllerSupplier;
        this.foregroundPromotion = foregroundPromotion;
        this.navigationStop = navigationStop;
        this.serviceStop = serviceStop;
    }

    static void promoteNotification(Context context, NavigationSession session, NavigationServiceRuntime runtime) {
        runtime.foregroundController().promoteToForeground(session.currentNavigationRequest(), session.isPaused(),
                ongoingInstruction(context, session, runtime, runtime.elapsedRealtimeMs(), null));
    }

    static void updateOngoingInstruction(Context context, NavigationSession session, NavigationServiceRuntime runtime,
            long nowElapsedMs, @Nullable NavGuidanceStatus visibleGuidance) {
        runtime.foregroundController().updateOngoingInstruction(session.currentNavigationRequest(),
                ongoingInstruction(context, session, runtime, nowElapsedMs, visibleGuidance));
    }

    private static NavigationNotificationText ongoingInstruction(Context context, NavigationSession session,
            NavigationServiceRuntime runtime, long nowElapsedMs, @Nullable NavGuidanceStatus visibleGuidance) {
        return NavigationSessionContextResources.buildOngoingInstruction(
                session, context, nowElapsedMs,
                runtime.locationRecovery.isWaitingForFix() || runtime.locationRecovery.isInstructionFixUnavailable(),
                visibleGuidance);
    }

    @Override
    public boolean isOngoingNotificationVisible() {
        @Nullable NavigationForegroundController foregroundController = foregroundControllerSupplier.get();
        return foregroundController != null && foregroundController.isOngoingNotificationVisible();
    }

    @Override
    public void promoteToForeground() {
        foregroundPromotion.run();
    }

    @Override
    public void stopNavigation() {
        navigationStop.run();
    }

    @Override
    public void stopSelf() {
        serviceStop.run();
    }
}
