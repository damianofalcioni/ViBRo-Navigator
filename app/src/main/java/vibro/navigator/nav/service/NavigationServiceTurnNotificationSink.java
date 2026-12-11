package vibro.navigator.nav.service;


import vibro.navigator.nav.foreground.NavigationForegroundController;
import vibro.navigator.nav.guidance.NavigationTurnEventDispatcher;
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
    public void speakTurnPreview(@NonNull VoiceHint hint, double timeSeconds) {
        foregroundController.speakTurnPreview(hint, timeSeconds);
    }

    @Override
    public void sendRoundaboutPreviewNotification(@NonNull VoiceHint hint, double distanceMeters, double timeSeconds) {
        foregroundController.sendRoundaboutPreviewNotification(hint, distanceMeters, timeSeconds);
    }

    @Override
    public void speakTurnAfterRoundaboutPreview(@NonNull VoiceHint hint, double timeSeconds,
            boolean preparatory, boolean previewRecent) {
        foregroundController.speakTurnAfterRoundaboutPreview(hint, timeSeconds, preparatory, previewRecent);
    }

    @Override
    public void sendTurnNotificationAfterPreview(@NonNull VoiceHint hint, double distanceMeters,
            double timeSeconds, boolean preparatory) {
        foregroundController.sendTurnNotificationAfterPreview(hint, distanceMeters, timeSeconds, preparatory);
    }

    @Override
    public void onTurnPassed(@NonNull VoiceHint hint) {
        foregroundController.onTurnPassed(hint);
    }
}
