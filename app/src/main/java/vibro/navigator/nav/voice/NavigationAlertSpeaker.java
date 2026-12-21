package vibro.navigator.nav.voice;

import androidx.annotation.NonNull;

import vibro.navigator.nav.guidance.NavigationRerouteNotice;
import vibro.navigator.nav.orientation.StationaryOrientationAdvisor;
import vibro.navigator.nav.route.VoiceHint;

public interface NavigationAlertSpeaker {
    void speakTurn(@NonNull VoiceHint hint, double timeSeconds);

    default void speakPreparatoryTurn(@NonNull VoiceHint hint, double timeSeconds) {
        speakTurn(hint, timeSeconds);
    }

    void speakTurnPreview(@NonNull VoiceHint hint, double timeSeconds);

    void speakTurnUnlessPreviewFinished(@NonNull VoiceHint hint, double timeSeconds, boolean preparatory);

    void onTurnPassed(@NonNull VoiceHint hint);

    void clearReplacedRouteSpeech();

    void speakStationaryOrientation(@NonNull StationaryOrientationAdvisor.Decision decision);

    void speakOffRoute(@NonNull NavigationRerouteNotice rerouteNotice);

    void speakWrongDirection();
}
