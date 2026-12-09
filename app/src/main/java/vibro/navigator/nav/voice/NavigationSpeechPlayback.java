package vibro.navigator.nav.voice;

import android.content.Context;
import android.media.AudioAttributes;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.logging.AppLogger;

/** Keeps audio focus until Android finishes the latest queued instruction. */
final class NavigationSpeechPlayback {
    private static final String TAG = "NavManeuverSpeaker";
    private final NavigationSpeechAudioFocus audioFocus;
    private int utteranceSequence;
    @Nullable private String lastUtteranceId;

    NavigationSpeechPlayback(@NonNull Context context) {
        audioFocus = new NavigationSpeechAudioFocus(context);
    }

    @NonNull
    AudioAttributes audioAttributes() {
        return audioFocus.audioAttributes();
    }

    synchronized void speak(TextToSpeech tts, String text, boolean preparatory) {
        String previousUtteranceId = lastUtteranceId;
        if (previousUtteranceId == null && !audioFocus.requestTransientMayDuckFocus()) {
            AppLogger.w(TAG, "Audio focus unavailable for maneuver speech");
            return;
        }
        lastUtteranceId = "maneuver-" + (++utteranceSequence);
        int queueMode = preparatory ? TextToSpeech.QUEUE_ADD : TextToSpeech.QUEUE_FLUSH;
        if (tts.speak(text, queueMode, new Bundle(), lastUtteranceId) == TextToSpeech.ERROR) {
            lastUtteranceId = previousUtteranceId;
            if (previousUtteranceId == null) {
                audioFocus.abandonFocus();
            }
            AppLogger.w(TAG, "TextToSpeech failed to speak maneuver utterance");
        }
    }

    synchronized void finish(String utteranceId) {
        if (utteranceId.equals(lastUtteranceId)) {
            reset();
        }
    }

    synchronized void reset() {
        lastUtteranceId = null;
        audioFocus.abandonFocus();
    }
}
