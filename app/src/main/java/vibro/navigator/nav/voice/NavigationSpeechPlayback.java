package vibro.navigator.nav.voice;

import android.content.Context;
import android.media.AudioAttributes;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.android.time.AndroidElapsedRealtimeClock;
import vibro.navigator.logging.AppLogger;
import vibro.navigator.nav.route.VoiceHint;

/** Keeps audio focus until Android finishes the latest queued instruction. */
final class NavigationSpeechPlayback {
    private static final String TAG = "NavManeuverSpeaker";
    private final Context context;
    private final NavigationSpeechAudioFocus audioFocus;
    private int utteranceSequence;
    @Nullable private String lastUtteranceId;
    @Nullable private VoiceHint protectedManeuver;
    @Nullable private DeferredTurn deferredTurn;

    NavigationSpeechPlayback(@NonNull Context context) {
        this.context = context;
        audioFocus = new NavigationSpeechAudioFocus(context);
    }

    @NonNull
    AudioAttributes audioAttributes() {
        return audioFocus.audioAttributes();
    }

    synchronized void speak(TextToSpeech tts, Utterance utterance) {
        if (protectedManeuver != null && utterance.maneuver != null && protectedManeuver != utterance.maneuver) {
            if (deferredTurn == null || !utterance.preparatory || deferredTurn.utterance.preparatory) {
                deferredTurn = new DeferredTurn(tts, utterance, AndroidElapsedRealtimeClock.INSTANCE.elapsedRealtimeMs());
            }
            return;
        }
        play(tts, utterance);
    }

    private void play(TextToSpeech tts, Utterance utterance) {
        String previousUtteranceId = lastUtteranceId;
        if (previousUtteranceId == null && !audioFocus.requestTransientMayDuckFocus()) {
            AppLogger.w(TAG, "Audio focus unavailable for maneuver speech");
            return;
        }
        lastUtteranceId = "maneuver-" + (++utteranceSequence);
        int queueMode = utterance.preparatory ? TextToSpeech.QUEUE_ADD : TextToSpeech.QUEUE_FLUSH;
        if (tts.speak(utterance.text, queueMode, new Bundle(), lastUtteranceId) == TextToSpeech.ERROR) {
            lastUtteranceId = previousUtteranceId;
            if (previousUtteranceId == null) {
                audioFocus.abandonFocus();
            }
            AppLogger.w(TAG, "TextToSpeech failed to speak maneuver utterance");
        } else if (!utterance.preparatory) {
            protectedManeuver = utterance.maneuver;
            deferredTurn = null;
        }
    }

    synchronized void finish(String utteranceId) {
        if (!utteranceId.equals(lastUtteranceId)) {
            return;
        }
        DeferredTurn next = deferredTurn;
        deferredTurn = null;
        protectedManeuver = null;
        if (next != null) {
            play(next.engine, next.forPlayback(context));
        }
        if (utteranceId.equals(lastUtteranceId)) {
            reset();
        }
    }

    synchronized void reset() {
        lastUtteranceId = null;
        protectedManeuver = null;
        deferredTurn = null;
        audioFocus.abandonFocus();
    }

    record Utterance(String text, boolean preparatory, @Nullable VoiceHint maneuver, double timeSeconds) {
        Utterance(String text, boolean preparatory, @Nullable VoiceHint maneuver) {
            this(text, preparatory, maneuver, Double.NaN);
        }

        static Utterance roadInstruction(String text, boolean preparatory, VoiceHint hint, double timeSeconds) {
            return new Utterance(text, preparatory, hint.isRoadManeuver() ? hint : null, timeSeconds);
        }

        boolean canReplace(@Nullable Utterance pending) {
            return !text.isEmpty() && (!preparatory || pending == null || pending.preparatory);
        }
    }

    private record DeferredTurn(TextToSpeech engine, Utterance utterance, long queuedAtMs) {
        Utterance forPlayback(Context context) {
            double elapsedSeconds = (AndroidElapsedRealtimeClock.INSTANCE.elapsedRealtimeMs() - queuedAtMs) / 1000.0;
            double remaining = Math.max(0.0, utterance.timeSeconds - elapsedSeconds);
            String text = NavigationManeuverSpeechFormatter.formatTurnSpeech(context, utterance.maneuver, remaining);
            return new Utterance(text, utterance.preparatory, utterance.maneuver, remaining);
        }
    }
}
