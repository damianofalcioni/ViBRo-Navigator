package vibro.navigator.nav.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.media.AudioManager;
import android.os.Looper;
import android.speech.tts.TextToSpeech;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

import java.time.Duration;

import vibro.navigator.nav.route.VoiceHint;
import vibro.navigator.nav.voice.NavigationSpeechPlayback.Kind;
import vibro.navigator.nav.voice.NavigationSpeechPlayback.Utterance;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "en")
public class NavigationSpeechPlaybackTest {
    private static final String TURN_RIGHT = "Turn right";
    private static final String EXIT_PROMPT = "Roundabout, exit two";
    private static final String RIGHT_PREVIEW = "Then turn right.";
    private static final String FIRST_UTTERANCE = "maneuver-1";
    private static final String SECOND_UTTERANCE = "maneuver-2";

    @Test
    public void preparatorySpeechQueuesAndTheLatestUtteranceOwnsAudioFocus() {
        Context context = RuntimeEnvironment.getApplication();
        AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        var audioShadow = shadowOf(audio);
        audioShadow.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        var playback = new NavigationSpeechPlayback(context);
        var tts = new TextToSpeech(context, status -> { });
        var speechShadow = shadowOf(tts);

        playback.speak(tts, new Utterance(EXIT_PROMPT, Kind.IMMEDIATE));
        playback.speak(tts, new Utterance("Slight right", Kind.PREPARATORY));
        assertEquals(EXIT_PROMPT, speechShadow.getLastSpokenText());
        playback.finish(FIRST_UTTERANCE, true);
        assertEquals("Slight right", speechShadow.getLastSpokenText());
        assertNull(audioShadow.getLastAbandonedAudioFocusRequest());

        playback.speak(tts, new Utterance(TURN_RIGHT, Kind.IMMEDIATE));
        assertEquals(TextToSpeech.QUEUE_FLUSH, speechShadow.getQueueMode());
        playback.finish(SECOND_UTTERANCE, true);
        assertNull(audioShadow.getLastAbandonedAudioFocusRequest());
        playback.finish("maneuver-3", true);
        assertNotNull(audioShadow.getLastAbandonedAudioFocusRequest());
        tts.shutdown();
    }

    @Test
    public void routeReplacementClearsTheDeferredTurnAndIgnoresTheOldCompletionCallback() {
        Context context = RuntimeEnvironment.getApplication();
        AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        shadowOf(audio).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        var playback = new NavigationSpeechPlayback(context);
        var tts = new TextToSpeech(context, status -> { });
        var exit = new VoiceHint(1, 13, 2, 20, 35);
        var followUp = new VoiceHint(3, 5, 0, 60, 90);
        var replacement = new VoiceHint(2, 2, 0, 40, -90);
        playback.speak(tts, Utterance.roadInstruction("Old exit", Kind.IMMEDIATE, exit, 2));
        playback.speak(tts, Utterance.roadInstruction("Old follow-up", Kind.IMMEDIATE, followUp, 3));

        String replacementText = "Replacement turn";
        assertTrue(playback.clearReplacedRouteSpeech());
        playback.speak(tts, Utterance.roadInstruction(replacementText, Kind.IMMEDIATE, replacement, 4));
        assertEquals(replacementText, shadowOf(tts).getLastSpokenText());
        playback.finish(FIRST_UTTERANCE, true);
        assertEquals(replacementText, shadowOf(tts).getLastSpokenText());
        playback.finish(SECOND_UTTERANCE, true);
        assertEquals(replacementText, shadowOf(tts).getLastSpokenText());
        tts.shutdown();
    }

    @Test
    public void closestAlertLetsThePreparatoryDirectionForThatTurnFinish() {
        Context context = RuntimeEnvironment.getApplication();
        AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        shadowOf(audio).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        var playback = new NavigationSpeechPlayback(context);
        var tts = new TextToSpeech(context, status -> { });
        var turn = new VoiceHint(1, 5, 0, 20, 90);
        var preparatory = Utterance.roadInstruction("In eight seconds, turn right", Kind.PREPARATORY, turn, 8);

        playback.speak(tts, preparatory);
        playback.speak(tts, Utterance.roadInstruction(TURN_RIGHT, Kind.IMMEDIATE, turn, 2));
        assertEquals(preparatory.text(), shadowOf(tts).getLastSpokenText());
        playback.finish(FIRST_UTTERANCE, true);
        assertEquals(preparatory.text(), shadowOf(tts).getLastSpokenText());
        assertNotNull(shadowOf(audio).getLastAbandonedAudioFocusRequest());
        tts.shutdown();
    }

    @Test
    public void imminentFollowUpWaitsForExitAndSupersedesItsPreparatorySpeech() {
        Context context = RuntimeEnvironment.getApplication();
        AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        var audioShadow = shadowOf(audio);
        audioShadow.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        var playback = new NavigationSpeechPlayback(context);
        var tts = new TextToSpeech(context, status -> { });
        var speechShadow = shadowOf(tts);
        var exit = new VoiceHint(1, 13, 2, 20, 35);
        var followUp = new VoiceHint(3, 5, 0, 60, 90);

        playback.speak(tts, Utterance.roadInstruction(EXIT_PROMPT, Kind.IMMEDIATE, exit, 1));
        playback.speak(tts, Utterance.roadInstruction("In eight seconds, turn right", Kind.PREPARATORY, followUp, 8));
        String preview = NavigationManeuverSpeechFormatter.formatTurnPreview(context, followUp);
        playback.speak(tts, Utterance.roadInstruction(preview, Kind.FOLLOW_UP, followUp, 2));
        assertEquals(EXIT_PROMPT, speechShadow.getLastSpokenText());

        ShadowSystemClock.advanceBy(Duration.ofSeconds(1));
        playback.onTurnPassed(exit);
        playback.finish(FIRST_UTTERANCE, true);
        assertEquals(RIGHT_PREVIEW, speechShadow.getLastSpokenText());
        assertNull(audioShadow.getLastAbandonedAudioFocusRequest());
        playback.finish(SECOND_UTTERANCE, true);
        assertNotNull(audioShadow.getLastAbandonedAudioFocusRequest());
        tts.shutdown();
    }

    @Test
    public void passedAndExpiredTurnsAreDiscardedBeforeSpeechStarts() {
        Context context = RuntimeEnvironment.getApplication();
        AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        var audioShadow = shadowOf(audio);
        audioShadow.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        var playback = new NavigationSpeechPlayback(context);
        var tts = new TextToSpeech(context, status -> { });
        var turn = new VoiceHint(1, 13, 2, 20, 35);
        var followUp = new VoiceHint(3, 5, 0, 60, 90);
        var first = Utterance.roadInstruction(EXIT_PROMPT, Kind.IMMEDIATE, turn, 1);
        var deferred = Utterance.roadInstruction(TURN_RIGHT, Kind.IMMEDIATE, followUp, 2);

        playback.speak(tts, first);
        playback.speak(tts, deferred);
        playback.onTurnPassed(followUp);
        playback.finish(FIRST_UTTERANCE, true);
        assertEquals(first.text(), shadowOf(tts).getLastSpokenText());

        playback.speak(tts, first);
        playback.speak(tts, deferred);
        ShadowSystemClock.advanceBy(Duration.ofSeconds(3));
        playback.finish(SECOND_UTTERANCE, true);
        assertEquals(first.text(), shadowOf(tts).getLastSpokenText());
        assertNotNull(audioShadow.getLastAbandonedAudioFocusRequest());
        tts.shutdown();
    }

    @Test
    public void imminentAlertGetsPlaybackTimeAfterThePreviousTurnIsPassed() {
        Context context = RuntimeEnvironment.getApplication();
        AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        shadowOf(audio).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        var playback = new NavigationSpeechPlayback(context);
        var tts = new TextToSpeech(context, status -> { });
        var exit = new VoiceHint(1, 13, 2, 20, 35);
        var right = new VoiceHint(3, 5, 0, 60, 90);

        playback.speak(tts, Utterance.roadInstruction(EXIT_PROMPT, Kind.IMMEDIATE, exit, 1.2));
        playback.speak(tts, Utterance.roadInstruction(RIGHT_PREVIEW, Kind.FOLLOW_UP, right, 3.4));
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2));
        playback.onTurnPassed(exit);
        playback.speak(tts, new Utterance("1 second, turn right", Kind.IMMEDIATE, right, 1.4, true));

        assertEquals(TURN_RIGHT, shadowOf(tts).getLastSpokenText());
        playback.finish(FIRST_UTTERANCE, false);
        assertEquals(TURN_RIGHT, shadowOf(tts).getLastSpokenText());
        playback.finish(SECOND_UTTERANCE, true);
        tts.shutdown();
    }

    @Test
    public void imminentSpeechDeadlineWaitsThenPreemptsAProlongedPreviousPrompt() {
        Context context = RuntimeEnvironment.getApplication();
        AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        shadowOf(audio).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        var playback = new NavigationSpeechPlayback(context);
        var tts = new TextToSpeech(context, status -> { });
        var exit = new VoiceHint(1, 13, 2, 20, 35);
        var right = new VoiceHint(3, 5, 0, 60, 90);

        playback.speak(tts, Utterance.roadInstruction(EXIT_PROMPT, Kind.IMMEDIATE, exit, 1));
        playback.onTurnPassed(exit);
        playback.speak(tts, Utterance.roadInstruction("In three seconds, turn right", Kind.IMMEDIATE, right, 3));
        assertEquals(EXIT_PROMPT, shadowOf(tts).getLastSpokenText());

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        assertEquals(TURN_RIGHT, shadowOf(tts).getLastSpokenText());
        playback.finish(SECOND_UTTERANCE, true);
        tts.shutdown();
    }

    @Test
    public void routeReplacementLetsTheOffRouteWarningFinishAndDropsQueuedRoadSpeech() {
        Context context = RuntimeEnvironment.getApplication();
        AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        var audioShadow = shadowOf(audio);
        audioShadow.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        var playback = new NavigationSpeechPlayback(context);
        var tts = new TextToSpeech(context, status -> { });
        var warning = new Utterance("Off route. Recalculating", Kind.OFF_ROUTE_WARNING);
        var turn = new VoiceHint(1, 2, 0, 60, -90);
        playback.speak(tts, warning);
        playback.speak(tts, Utterance.roadInstruction("In eight seconds, turn left", Kind.PREPARATORY, turn, 8));

        assertFalse(playback.clearReplacedRouteSpeech());
        assertNull(audioShadow.getLastAbandonedAudioFocusRequest());
        playback.finish(FIRST_UTTERANCE, true);
        assertEquals(warning.text(), shadowOf(tts).getLastSpokenText());
        assertNotNull(audioShadow.getLastAbandonedAudioFocusRequest());
        tts.shutdown();
    }

    @Test
    public void alertRefreshesAnUnplayedPreviewWithoutLosingItsPlaceInTheQueue() {
        Context context = RuntimeEnvironment.getApplication();
        AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        shadowOf(audio).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        var playback = new NavigationSpeechPlayback(context);
        var tts = new TextToSpeech(context, status -> { });
        var exit = new VoiceHint(1, 13, 2, 20, 35);
        var right = new VoiceHint(3, 5, 0, 60, 90);
        var left = new VoiceHint(4, 2, 0, 100, -90);
        playback.speak(tts, Utterance.roadInstruction(EXIT_PROMPT, Kind.IMMEDIATE, exit, 2));
        playback.speak(tts, Utterance.roadInstruction(RIGHT_PREVIEW, Kind.FOLLOW_UP, right, 2));

        ShadowSystemClock.advanceBy(Duration.ofMillis(1_500));
        playback.speak(tts, new Utterance("In two seconds, turn right", Kind.IMMEDIATE, right, 2, true));
        playback.speak(tts, Utterance.roadInstruction("Then turn left.", Kind.FOLLOW_UP, left, 3));
        ShadowSystemClock.advanceBy(Duration.ofSeconds(1));
        playback.finish(FIRST_UTTERANCE, true);

        assertEquals("1 second, turn right", shadowOf(tts).getLastSpokenText());
        tts.shutdown();
    }

    @Test
    public void finishedPreviewSuppressesFallbackSpeech() {
        Context context = RuntimeEnvironment.getApplication();
        AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        shadowOf(audio).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        var playback = new NavigationSpeechPlayback(context);
        var tts = new TextToSpeech(context, status -> { });
        var right = new VoiceHint(3, 5, 0, 60, 90);
        var preview = Utterance.roadInstruction(RIGHT_PREVIEW, Kind.FOLLOW_UP, right, 2);
        var alert = new Utterance("In two seconds, turn right", Kind.IMMEDIATE, right, 2, true);

        playback.speak(tts, preview);
        playback.speak(tts, alert);
        assertEquals(preview.text(), shadowOf(tts).getLastSpokenText());
        playback.finish(FIRST_UTTERANCE, true);
        playback.speak(tts, alert);

        assertEquals(preview.text(), shadowOf(tts).getLastSpokenText());
        tts.shutdown();
    }

    @Test
    public void failedPreviewLetsThePendingAlertSpeak() {
        Context context = RuntimeEnvironment.getApplication();
        AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        shadowOf(audio).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        var playback = new NavigationSpeechPlayback(context);
        var tts = new TextToSpeech(context, status -> { });
        var right = new VoiceHint(3, 5, 0, 60, 90);

        playback.speak(tts, Utterance.roadInstruction(RIGHT_PREVIEW, Kind.FOLLOW_UP, right, 2));
        playback.speak(tts, new Utterance("In two seconds, turn right", Kind.IMMEDIATE, right, 2, true));
        playback.finish(FIRST_UTTERANCE, false);

        assertEquals("2 seconds, turn right", shadowOf(tts).getLastSpokenText());
        tts.shutdown();
    }
}
