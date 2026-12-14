package vibro.navigator.nav.service;


import vibro.navigator.nav.foreground.NavigationForegroundController;
import vibro.navigator.nav.guidance.NavigationTurnEventDispatcher;
import vibro.navigator.nav.guidance.NavigationTurnPreview;
import androidx.annotation.NonNull;

import vibro.navigator.nav.route.VoiceHint;

public final class NavigationServiceTurnNotificationSink implements NavigationTurnEventDispatcher.TurnNotificationSink {
    private final NavigationForegroundController foregroundController;

    public NavigationServiceTurnNotificationSink(
            @NonNull NavigationForegroundController foregroundController
    ) {
        this.foregroundController = foregroundController;
    }

    @Override
    public void sendImminentTurnNotification(
            @NonNull VoiceHint hint,
            double distanceMeters,
            double timeSeconds
    ) {
        foregroundController.sendImminentTurnNotification(hint, distanceMeters, timeSeconds);
    }

    @Override
    public void sendPreparatoryTurnNotification(@NonNull VoiceHint hint, double distanceMeters, double timeSeconds) {
        foregroundController.sendPreparatoryTurnNotification(hint, distanceMeters, timeSeconds);
    }

    @Override
    public void sendTurnPreviewNotification(@NonNull NavigationTurnPreview preview) {
        foregroundController.sendTurnPreviewNotification(preview);
    }

    @Override
    public void sendTurnNotificationAfterPreview(@NonNull VoiceHint hint, double distanceMeters, double timeSeconds) {
        foregroundController.sendTurnNotificationAfterPreview(hint, distanceMeters, timeSeconds);
    }

    @Override
    public void speakTurnAfterPreview(@NonNull VoiceHint hint, double timeSeconds,
            boolean preparatory, boolean previewRecent) {
        foregroundController.speakTurnAfterPreview(hint, timeSeconds, preparatory, previewRecent);
    }

    @Override
    public void onTurnPassed(@NonNull VoiceHint hint) {
        foregroundController.onTurnPassed(hint);
    }
}
