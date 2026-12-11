package vibro.navigator.nav.foreground;

import androidx.annotation.NonNull;

import vibro.navigator.nav.guidance.NavigationRerouteNotice;
import vibro.navigator.nav.guidance.NavigationWrongDirectionNotice;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.orientation.StationaryOrientationAdvisor;
import vibro.navigator.nav.route.VoiceHint;

public interface NavigationForegroundController {

    void ensureChannels();

    void promoteToForeground(@NonNull NavigationRequest request, boolean paused);

    void stopForegroundService();

    boolean isOngoingNotificationVisible();

    void sendImminentTurnNotification(@NonNull VoiceHint hint, double distanceMeters, double timeSeconds);

    default void sendPreparatoryTurnNotification(@NonNull VoiceHint hint, double distanceMeters, double timeSeconds) {
        sendImminentTurnNotification(hint, distanceMeters, timeSeconds);
    }

    default void speakTurnPreview(@NonNull VoiceHint hint, double timeSeconds) {
    }

    default void sendRoundaboutPreviewNotification(@NonNull VoiceHint hint, double distanceMeters, double timeSeconds) {
        sendImminentTurnNotification(hint, distanceMeters, timeSeconds);
    }

    default void speakTurnAfterRoundaboutPreview(@NonNull VoiceHint hint, double timeSeconds,
            boolean preparatory, boolean previewRecent) {
    }

    default void sendTurnNotificationAfterPreview(@NonNull VoiceHint hint, double distanceMeters,
            double timeSeconds, boolean preparatory) {
        if (preparatory) {
            sendPreparatoryTurnNotification(hint, distanceMeters, timeSeconds);
        } else {
            sendImminentTurnNotification(hint, distanceMeters, timeSeconds);
        }
    }

    default void onTurnPassed(@NonNull VoiceHint hint) {
    }

    default void clearReplacedRouteSpeech() {
    }

    void sendStationaryOrientationNotification(@NonNull StationaryOrientationAdvisor.Decision decision);

    void sendOffRouteNotification(@NonNull NavigationRerouteNotice rerouteNotice);

    void sendWrongDirectionNotification(@NonNull NavigationWrongDirectionNotice wrongDirectionNotice);
}
