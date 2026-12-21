package vibro.navigator.nav.voice;

import android.content.Context;
import android.speech.tts.TextToSpeech;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.logging.AppLogger;
import vibro.navigator.nav.guidance.NavigationRerouteNotice;
import vibro.navigator.nav.orientation.StationaryOrientationAdvisor;
import vibro.navigator.nav.route.VoiceHint;
import vibro.navigator.settings.AppSettings;
import vibro.navigator.nav.voice.NavigationSpeechPlayback.Kind;
import vibro.navigator.nav.voice.NavigationSpeechPlayback.Utterance;

public final class NavigationManeuverSpeaker implements NavigationAlertSpeaker {
    private static final String TAG = "NavManeuverSpeaker";

    @NonNull
    private final Context appContext;
    @NonNull
    private final NavigationSpeechPlayback playback;
    @NonNull
    private final NavigationManeuverVoiceApplier voiceApplier;
    private final PendingSpeech pending = new PendingSpeech();
    @Nullable
    private TextToSpeech tts;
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
        speakRoadInstruction(hint, timeSeconds, Kind.IMMEDIATE);
    }

    @Override
    public void speakPreparatoryTurn(@NonNull VoiceHint hint, double timeSeconds) {
        speakRoadInstruction(hint, timeSeconds, Kind.PREPARATORY);
    }

    @Override
    public void speakTurnPreview(@NonNull VoiceHint hint, double timeSeconds) {
        speakUtterance(Utterance.roadInstruction(
                NavigationManeuverSpeechFormatter.formatTurnPreview(appContext, hint), Kind.FOLLOW_UP, hint, timeSeconds));
    }

    @Override
    public void speakTurnUnlessPreviewFinished(@NonNull VoiceHint hint, double timeSeconds, boolean preparatory) {
        speakUtterance(new Utterance(NavigationManeuverSpeechFormatter.formatTurnSpeech(appContext, hint, timeSeconds),
                preparatory ? Kind.PREPARATORY : Kind.IMMEDIATE, hint, timeSeconds, true));
    }

    private void speakRoadInstruction(VoiceHint hint, double timeSeconds, Kind kind) {
        speakUtterance(Utterance.roadInstruction(
                NavigationManeuverSpeechFormatter.formatTurnSpeech(appContext, hint, timeSeconds), kind, hint, timeSeconds));
    }

    @Override
    public void speakStationaryOrientation(@NonNull StationaryOrientationAdvisor.Decision decision) {
        speakImmediate(NavigationManeuverSpeechFormatter.formatStationaryOrientationSpeech(appContext, decision));
    }

    @Override
    public void speakOffRoute(@NonNull NavigationRerouteNotice rerouteNotice) {
        speakUtterance(new Utterance(NavigationManeuverSpeechFormatter.formatOffRouteSpeech(appContext, rerouteNotice),
                rerouteNotice.routeRecalculationExpected ? Kind.OFF_ROUTE_WARNING : Kind.IMMEDIATE));
    }

    @Override
    public void speakWrongDirection() {
        speakImmediate(NavigationManeuverSpeechFormatter.formatWrongDirectionSpeech(appContext));
    }

    private void speakImmediate(@NonNull String utterance) {
        speakUtterance(new Utterance(utterance, Kind.IMMEDIATE));
    }

    private synchronized void speakUtterance(@NonNull Utterance utterance) {
        if (!AppSettings.isManeuverSpeechEnabled(appContext)) {
            stop();
            releaseEngine();
            return;
        }
        if (!pending.offer(utterance)) {
            return;
        }
        prepareEngineIfEnabled();
        speakPendingIfReady();
    }

    @Override
    public synchronized void onTurnPassed(@NonNull VoiceHint hint) {
        playback.onTurnPassed(hint);
        pending.onTurnPassed(hint);
    }

    @Override
    public synchronized void clearReplacedRouteSpeech() {
        pending.clearReplacedRouteSpeech();
        if (playback.clearReplacedRouteSpeech()) {
            stopEngine();
        }
    }

    public synchronized void stop() {
        pending.clear();
        playback.reset();
        stopEngine();
    }

    private void stopEngine() {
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
        playback.configureEngine(tts);
        ready = true;
        speakPendingIfReady();
    }

    private void speakPendingIfReady() {
        if (!ready || tts == null || pending.isEmpty()) {
            return;
        }
        if (!voiceApplier.applyConfiguredVoice(tts, this::restartEngine, pending::clear)) {
            return;
        }
        pending.play(tts, playback);
    }

    private void restartEngine() {
        releaseEngine();
        prepareEngineIfEnabled();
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

    /** Keeps the current turn ahead of its preview while the speech engine starts. */
    private static final class PendingSpeech {
        @Nullable private Utterance first;
        @Nullable private Utterance preview;

        boolean isEmpty() {
            return first == null;
        }

        boolean offer(Utterance utterance) {
            if (!utterance.canReplace(first)) {
                return false;
            }
            if (utterance.kind() == Kind.FOLLOW_UP && first != null) {
                preview = utterance;
            } else {
                first = utterance;
                preview = null;
            }
            return true;
        }

        void onTurnPassed(VoiceHint hint) {
            if (preview != null && preview.maneuver() == hint) {
                preview = null;
            }
            if (first != null && first.maneuver() == hint) {
                first = preview;
                preview = null;
            }
        }

        void clearReplacedRouteSpeech() {
            if (first != null && first.kind() != Kind.OFF_ROUTE_WARNING) {
                first = null;
            }
            preview = null;
        }

        void clear() {
            first = null;
            preview = null;
        }

        void play(TextToSpeech tts, NavigationSpeechPlayback playback) {
            Utterance current = first;
            Utterance followUp = preview;
            clear();
            playback.speak(tts, current);
            if (followUp != null) {
                playback.speak(tts, followUp);
            }
        }
    }
}
