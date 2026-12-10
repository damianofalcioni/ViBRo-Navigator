package vibro.navigator.nav.voice;

import android.content.Context;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.android.time.AndroidElapsedRealtimeClock;
import vibro.navigator.logging.AppLogger;
import vibro.navigator.nav.route.VoiceHint;

/** Holds deferred speech until the active instruction completes or route progress invalidates it. */
final class NavigationSpeechPlayback {
    private static final String TAG = "NavManeuverSpeaker";
    private final Context context;
    private final NavigationSpeechAudioFocus audioFocus;
    private int utteranceSequence;
    @Nullable private String lastUtteranceId;
    @Nullable private Utterance activeUtterance;
    @Nullable private DeferredTurn deferredTurn;

    NavigationSpeechPlayback(@NonNull Context context) {
        this.context = context;
        audioFocus = new NavigationSpeechAudioFocus(context);
    }

    void configureEngine(@NonNull TextToSpeech tts) {
        if (tts.setAudioAttributes(audioFocus.audioAttributes()) == TextToSpeech.ERROR) {
            AppLogger.w(TAG, "TextToSpeech rejected navigation audio attributes");
        }
        int listenerResult = tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override
            public void onStart(String utteranceId) {
            }

            @Override
            public void onDone(String utteranceId) {
                finish(utteranceId);
            }

            @Override
            @SuppressWarnings("deprecation")
            public void onError(String utteranceId) {
                finish(utteranceId);
            }

            @Override
            public void onError(String utteranceId, int errorCode) {
                finish(utteranceId);
            }

            @Override
            public void onStop(String utteranceId, boolean interrupted) {
                finish(utteranceId);
            }
        });
        if (listenerResult == TextToSpeech.ERROR) {
            AppLogger.w(TAG, "TextToSpeech rejected maneuver progress listener");
        }
    }

    synchronized void speak(TextToSpeech tts, Utterance utterance) {
        if (activeUtterance != null && activeUtterance.shouldFinishBefore(utterance)) {
            if (deferredTurn == null || !utterance.isPreparatory() || deferredTurn.utterance.isPreparatory()) {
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
        if (tts.speak(utterance.text, TextToSpeech.QUEUE_FLUSH, new Bundle(), lastUtteranceId) == TextToSpeech.ERROR) {
            lastUtteranceId = previousUtteranceId;
            if (previousUtteranceId == null) {
                audioFocus.abandonFocus();
            }
            AppLogger.w(TAG, "TextToSpeech failed to speak maneuver utterance");
        } else {
            activeUtterance = utterance;
            deferredTurn = null;
        }
    }

    synchronized void finish(String utteranceId) {
        if (!utteranceId.equals(lastUtteranceId)) {
            return;
        }
        DeferredTurn next = deferredTurn;
        deferredTurn = null;
        if (next != null) {
            Utterance updated = next.forPlayback(context);
            if (updated != null) {
                play(next.engine, updated);
            }
        }
        if (utteranceId.equals(lastUtteranceId)) {
            reset();
        }
    }

    synchronized void reset() {
        lastUtteranceId = null;
        activeUtterance = null;
        deferredTurn = null;
        audioFocus.abandonFocus();
    }

    synchronized void onTurnPassed(VoiceHint hint) {
        if (deferredTurn != null && deferredTurn.utterance.maneuver == hint) {
            deferredTurn = null;
        }
    }

    synchronized boolean clearReplacedRouteSpeech() {
        deferredTurn = null;
        if (activeUtterance != null && activeUtterance.kind == Kind.OFF_ROUTE_WARNING) {
            return false;
        }
        reset();
        return true;
    }

    enum Kind { IMMEDIATE, PREPARATORY, FOLLOW_UP, OFF_ROUTE_WARNING }

    record Utterance(String text, Kind kind, @Nullable VoiceHint maneuver, double timeSeconds) {
        Utterance(String text, Kind kind) {
            this(text, kind, null, Double.NaN);
        }

        static Utterance roadInstruction(String text, Kind kind, VoiceHint hint, double timeSeconds) {
            return new Utterance(text, kind, hint.isRoadManeuver() ? hint : null, timeSeconds);
        }

        boolean isPreparatory() {
            return kind == Kind.PREPARATORY;
        }

        boolean shouldFinishBefore(Utterance next) {
            return next.isPreparatory()
                    || (!isPreparatory() && maneuver != null && next.maneuver != null && maneuver != next.maneuver);
        }

        boolean canReplace(@Nullable Utterance pending) {
            return !text.isEmpty() && (!isPreparatory() || pending == null || pending.isPreparatory());
        }
    }

    private record DeferredTurn(TextToSpeech engine, Utterance utterance, long queuedAtMs) {
        @Nullable
        Utterance forPlayback(Context context) {
            if (utterance.maneuver == null) {
                return utterance;
            }
            double elapsedSeconds = (AndroidElapsedRealtimeClock.INSTANCE.elapsedRealtimeMs() - queuedAtMs) / 1000.0;
            double remaining = utterance.timeSeconds - elapsedSeconds;
            if (remaining <= 0.0) {
                return null;
            }
            if (utterance.kind == Kind.FOLLOW_UP) {
                return utterance;
            }
            String text = NavigationManeuverSpeechFormatter.formatTurnSpeech(context, utterance.maneuver, remaining);
            return new Utterance(text, utterance.kind, utterance.maneuver, remaining);
        }
    }
}
