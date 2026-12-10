package vibro.navigator.nav.voice;

import android.content.Context;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.logging.AppLogger;
import vibro.navigator.nav.guidance.NavigationRerouteNotice;
import vibro.navigator.nav.orientation.StationaryOrientationAdvisor;
import vibro.navigator.nav.route.VoiceHint;
import vibro.navigator.settings.AppSettings;
import vibro.navigator.nav.voice.NavigationSpeechPlayback.Utterance;

public final class NavigationManeuverSpeaker implements NavigationAlertSpeaker {
    private static final String TAG = "NavManeuverSpeaker";

    @NonNull
    private final Context appContext;
    @NonNull
    private final NavigationSpeechPlayback playback;
    @NonNull
    private final NavigationManeuverVoiceApplier voiceApplier;
    @Nullable
    private TextToSpeech tts;
    @Nullable
    private Utterance pendingUtterance;
    private boolean initCallbackReceived;
    private boolean ready;
    private int initStatus = TextToSpeech.ERROR;

    public NavigationManeuverSpeaker(@NonNull Context context) {
        appContext = context.getApplicationContext();
        playback = new NavigationSpeechPlayback(appContext);
        voiceApplier = new NavigationManeuverVoiceApplier(appContext);
        prepareEngineIfEnabled();
    }

    @Override
    public void speakTurn(@NonNull VoiceHint hint, double timeSeconds) {
        speakRoadInstruction(hint, timeSeconds, false);
    }

    @Override
    public void speakPreparatoryTurn(@NonNull VoiceHint hint, double timeSeconds) {
        speakRoadInstruction(hint, timeSeconds, true);
    }

    private void speakRoadInstruction(VoiceHint hint, double timeSeconds, boolean preparatory) {
        speakUtterance(Utterance.roadInstruction(
                NavigationManeuverSpeechFormatter.formatTurnSpeech(appContext, hint, timeSeconds),
                preparatory, hint, timeSeconds));
    }

    @Override
    public void speakStationaryOrientation(@NonNull StationaryOrientationAdvisor.Decision decision) {
        speakImmediate(NavigationManeuverSpeechFormatter.formatStationaryOrientationSpeech(appContext, decision));
    }

    @Override
    public void speakOffRoute(@NonNull NavigationRerouteNotice rerouteNotice) {
        speakImmediate(NavigationManeuverSpeechFormatter.formatOffRouteSpeech(appContext, rerouteNotice));
    }

    @Override
    public void speakWrongDirection() {
        speakImmediate(NavigationManeuverSpeechFormatter.formatWrongDirectionSpeech(appContext));
    }

    private void speakImmediate(@NonNull String utterance) {
        speakUtterance(new Utterance(utterance, false, null));
    }

    private synchronized void speakUtterance(@NonNull Utterance utterance) {
        if (!AppSettings.isManeuverSpeechEnabled(appContext)) {
            stop();
            releaseEngine();
            return;
        }
        if (!utterance.canReplace(pendingUtterance)) {
            return;
        }
        pendingUtterance = utterance;
        prepareEngineIfEnabled();
        speakPendingIfReady();
    }

    @Override
    public synchronized void stop() {
        pendingUtterance = null;
        playback.reset();
        if (tts != null) {
            tts.stop();
        }
    }

    public synchronized void shutdown() {
        stop();
        releaseEngine();
    }

    private void prepareEngineIfEnabled() {
        if (!AppSettings.isManeuverSpeechEnabled(appContext) || tts != null) {
            return;
        }
        initCallbackReceived = false;
        ready = false;
        initStatus = TextToSpeech.ERROR;
        try {
            TextToSpeech engine = new TextToSpeech(appContext, this::onTextToSpeechInit);
            tts = engine;
            handleTextToSpeechInitIfReady();
        } catch (RuntimeException e) {
            AppLogger.w(TAG, "Failed to initialize TextToSpeech", e);
        }
    }

    private synchronized void onTextToSpeechInit(int status) {
        initStatus = status;
        initCallbackReceived = true;
        handleTextToSpeechInitIfReady();
    }

    private void handleTextToSpeechInitIfReady() {
        if (!initCallbackReceived || tts == null) {
            return;
        }
        if (initStatus != TextToSpeech.SUCCESS) {
            AppLogger.w(TAG, "TextToSpeech unavailable status=" + initStatus);
            releaseEngine();
            return;
        }
        configureEngineAudio();
        ready = true;
        speakPendingIfReady();
    }

    private void speakPendingIfReady() {
        if (!ready || tts == null || pendingUtterance == null) {
            return;
        }
        if (!voiceApplier.applyConfiguredVoice(tts, this::restartEngine, this::clearPendingUtterance)) {
            return;
        }
        Utterance utterance = pendingUtterance;
        pendingUtterance = null;
        playback.speak(tts, utterance);
    }

    private void configureEngineAudio() {
        if (tts == null) {
            return;
        }
        int attributesResult = tts.setAudioAttributes(playback.audioAttributes());
        if (attributesResult == TextToSpeech.ERROR) {
            AppLogger.w(TAG, "TextToSpeech rejected navigation audio attributes");
        }
        int listenerResult = tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override
            public void onStart(String utteranceId) {
            }

            @Override
            public void onDone(String utteranceId) {
                playback.finish(utteranceId);
            }

            @Override
            @SuppressWarnings("deprecation")
            public void onError(String utteranceId) {
                playback.finish(utteranceId);
            }

            @Override
            public void onError(String utteranceId, int errorCode) {
                playback.finish(utteranceId);
            }

            @Override
            public void onStop(String utteranceId, boolean interrupted) {
                playback.finish(utteranceId);
            }
        });
        if (listenerResult == TextToSpeech.ERROR) {
            AppLogger.w(TAG, "TextToSpeech rejected maneuver progress listener");
        }
    }

    private void restartEngine() {
        releaseEngine();
        prepareEngineIfEnabled();
    }

    private void clearPendingUtterance() {
        pendingUtterance = null;
    }

    private void releaseEngine() {
        playback.reset();
        if (tts != null) {
            tts.shutdown();
            tts = null;
        }
        ready = false;
        initCallbackReceived = false;
        initStatus = TextToSpeech.ERROR;
        voiceApplier.reset();
    }

}
