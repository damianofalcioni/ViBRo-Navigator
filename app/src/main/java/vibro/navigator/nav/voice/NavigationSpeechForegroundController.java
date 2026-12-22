package vibro.navigator.nav.voice;

import androidx.annotation.NonNull;

import vibro.navigator.nav.foreground.NavigationForegroundController;
import vibro.navigator.nav.foreground.NavigationNotificationText;
import vibro.navigator.nav.guidance.NavigationRerouteNotice;
import vibro.navigator.nav.guidance.NavigationTurnPreview;
import vibro.navigator.nav.guidance.NavigationWrongDirectionNotice;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.orientation.StationaryOrientationAdvisor;
import vibro.navigator.nav.route.VoiceHint;

public final class NavigationSpeechForegroundController implements NavigationForegroundController {
    @NonNull
    private final NavigationForegroundController delegate;
    @NonNull
    private final NavigationAlertSpeaker speaker;

    public NavigationSpeechForegroundController(
            @NonNull NavigationForegroundController delegate,
            @NonNull NavigationAlertSpeaker speaker
    ) {
        this.delegate = delegate;
        this.speaker = speaker;
    }

    @Override
    public void ensureChannels() {
        delegate.ensureChannels();
    }

    @Override
    public void promoteToForeground(@NonNull NavigationRequest request, boolean paused, @NonNull NavigationNotificationText text) {
        delegate.promoteToForeground(request, paused, text);
    }

    @Override
    public void updateOngoingInstruction(@NonNull NavigationRequest request, @NonNull NavigationNotificationText text) {
        delegate.updateOngoingInstruction(request, text);
    }

    @Override
    public void stopForegroundService() {
        delegate.stopForegroundService();
    }

    @Override
    public boolean isOngoingNotificationVisible() {
        return delegate.isOngoingNotificationVisible();
    }

    @Override
    public void sendImminentTurnNotification(
            @NonNull VoiceHint hint,
            double distanceMeters,
            double timeSeconds
    ) {
        delegate.sendImminentTurnNotification(hint, distanceMeters, timeSeconds);
        speaker.speakTurn(hint, timeSeconds);
    }

    @Override
    public void sendPreparatoryTurnNotification(@NonNull VoiceHint hint, double distanceMeters, double timeSeconds) {
        delegate.sendPreparatoryTurnNotification(hint, distanceMeters, timeSeconds);
        speaker.speakPreparatoryTurn(hint, timeSeconds);
    }

    @Override
    public void sendTurnPreviewNotification(@NonNull NavigationTurnPreview preview) {
        delegate.sendTurnPreviewNotification(preview);
        if (preview.firstPreviewRecent()) {
            speaker.speakTurnUnlessPreviewFinished(preview.first(), preview.firstTimeSeconds(), false);
        } else if (preview.firstAlertDue()) {
            speaker.speakTurn(preview.first(), preview.firstTimeSeconds());
        }
        speaker.speakTurnPreview(preview.followUp(), preview.followUpTimeSeconds());
    }

    @Override
    public void sendTurnNotificationAfterPreview(@NonNull VoiceHint hint, double distanceMeters, double timeSeconds) {
        delegate.sendTurnNotificationAfterPreview(hint, distanceMeters, timeSeconds);
        speaker.speakTurnUnlessPreviewFinished(hint, timeSeconds, false);
    }

    @Override
    public void speakTurnAfterPreview(@NonNull VoiceHint hint, double timeSeconds, boolean preparatory) {
        speaker.speakTurnUnlessPreviewFinished(hint, timeSeconds, preparatory);
    }

    @Override
    public void onTurnPassed(@NonNull VoiceHint hint) {
        speaker.onTurnPassed(hint);
    }

    @Override
    public void clearReplacedRouteSpeech() {
        speaker.clearReplacedRouteSpeech();
    }

    @Override
    public void sendStationaryOrientationNotification(
            @NonNull StationaryOrientationAdvisor.Decision decision
    ) {
        delegate.sendStationaryOrientationNotification(decision);
        speaker.speakStationaryOrientation(decision);
    }

    @Override
    public void sendOffRouteNotification(@NonNull NavigationRerouteNotice rerouteNotice) {
        delegate.sendOffRouteNotification(rerouteNotice);
        speaker.speakOffRoute(rerouteNotice);
    }

    @Override
    public void sendWrongDirectionNotification(@NonNull NavigationWrongDirectionNotice wrongDirectionNotice) {
        delegate.sendWrongDirectionNotification(wrongDirectionNotice);
        speaker.speakWrongDirection();
    }
}
