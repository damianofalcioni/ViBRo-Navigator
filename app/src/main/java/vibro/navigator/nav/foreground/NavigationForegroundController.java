package vibro.navigator.nav.foreground;

import androidx.annotation.NonNull;

import vibro.navigator.nav.guidance.NavigationRerouteNotice;
import vibro.navigator.nav.guidance.NavigationTurnPreview;
import vibro.navigator.nav.guidance.NavigationWrongDirectionNotice;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.orientation.StationaryOrientationAdvisor;
import vibro.navigator.nav.route.VoiceHint;

public interface NavigationForegroundController {

    void ensureChannels();

    void promoteToForeground(@NonNull NavigationRequest request, boolean paused, @NonNull NavigationNotificationText text);
    void updateOngoingInstruction(@NonNull NavigationRequest request, @NonNull NavigationNotificationText text);

    void stopForegroundService();

    boolean isOngoingNotificationVisible();

    void sendImminentTurnNotification(@NonNull VoiceHint hint, double distanceMeters, double timeSeconds);

    default void sendPreparatoryTurnNotification(@NonNull VoiceHint hint, double distanceMeters, double timeSeconds) {
        sendImminentTurnNotification(hint, distanceMeters, timeSeconds);
    }

    default void sendTurnPreviewNotification(@NonNull NavigationTurnPreview preview) {
    }

    default void sendTurnNotificationAfterPreview(@NonNull VoiceHint hint, double distanceMeters, double timeSeconds) {
        sendImminentTurnNotification(hint, distanceMeters, timeSeconds);
    }

    default void speakTurnAfterPreview(@NonNull VoiceHint hint, double timeSeconds, boolean preparatory) {
    }

    default void onTurnPassed(@NonNull VoiceHint hint) {
    }

    default void clearReplacedRouteSpeech() {
    }

    void sendStationaryOrientationNotification(@NonNull StationaryOrientationAdvisor.Decision decision);

    void sendOffRouteNotification(@NonNull NavigationRerouteNotice rerouteNotice);

    void sendWrongDirectionNotification(@NonNull NavigationWrongDirectionNotice wrongDirectionNotice);
}
