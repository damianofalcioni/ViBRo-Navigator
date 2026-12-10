package vibro.navigator.nav.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.media.AudioManager;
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
    private static final String EXIT_PROMPT = "Roundabout, exit two";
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
        playback.finish(FIRST_UTTERANCE);
        assertEquals("Slight right", speechShadow.getLastSpokenText());
        assertNull(audioShadow.getLastAbandonedAudioFocusRequest());

        playback.speak(tts, new Utterance("Turn right", Kind.IMMEDIATE));
        assertEquals(TextToSpeech.QUEUE_FLUSH, speechShadow.getQueueMode());
        playback.finish(SECOND_UTTERANCE);
        assertNull(audioShadow.getLastAbandonedAudioFocusRequest());
        playback.finish("maneuver-3");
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
        playback.finish(FIRST_UTTERANCE);
        assertEquals(replacementText, shadowOf(tts).getLastSpokenText());
        playback.finish(SECOND_UTTERANCE);
        assertEquals(replacementText, shadowOf(tts).getLastSpokenText());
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
        playback.finish(FIRST_UTTERANCE);
        assertEquals("Then turn right.", speechShadow.getLastSpokenText());
        assertNull(audioShadow.getLastAbandonedAudioFocusRequest());
        playback.finish(SECOND_UTTERANCE);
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
        var deferred = Utterance.roadInstruction("Turn right", Kind.IMMEDIATE, followUp, 2);

        playback.speak(tts, first);
        playback.speak(tts, deferred);
        playback.onTurnPassed(followUp);
        playback.finish(FIRST_UTTERANCE);
        assertEquals(first.text(), shadowOf(tts).getLastSpokenText());

        playback.speak(tts, first);
        playback.speak(tts, deferred);
        ShadowSystemClock.advanceBy(Duration.ofSeconds(3));
        playback.finish(SECOND_UTTERANCE);
        assertEquals(first.text(), shadowOf(tts).getLastSpokenText());
        assertNotNull(audioShadow.getLastAbandonedAudioFocusRequest());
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
        playback.finish(FIRST_UTTERANCE);
        assertEquals(warning.text(), shadowOf(tts).getLastSpokenText());
        assertNotNull(audioShadow.getLastAbandonedAudioFocusRequest());
        tts.shutdown();
    }
}
