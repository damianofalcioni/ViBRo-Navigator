package vibro.navigator.nav.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.media.AudioManager;
import android.speech.tts.TextToSpeech;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowSystemClock;

import java.time.Duration;

import vibro.navigator.nav.route.VoiceHint;
import vibro.navigator.nav.voice.NavigationSpeechPlayback.Utterance;

@RunWith(RobolectricTestRunner.class)
public class NavigationSpeechPlaybackTest {
    @Test
    public void preparatorySpeechQueuesAndTheLatestUtteranceOwnsAudioFocus() {
        Context context = RuntimeEnvironment.getApplication();
        AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        var audioShadow = shadowOf(audio);
        audioShadow.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        var playback = new NavigationSpeechPlayback(context);
        var tts = new TextToSpeech(context, status -> { });
        var speechShadow = shadowOf(tts);

        playback.speak(tts, new Utterance("Roundabout, exit two", false, null));
        assertEquals(TextToSpeech.QUEUE_FLUSH, speechShadow.getQueueMode());
        playback.speak(tts, new Utterance("Slight right", true, null));
        assertEquals(TextToSpeech.QUEUE_ADD, speechShadow.getQueueMode());
        playback.finish("maneuver-1");
        assertNull(audioShadow.getLastAbandonedAudioFocusRequest());

        playback.speak(tts, new Utterance("Turn right", false, null));
        assertEquals(TextToSpeech.QUEUE_FLUSH, speechShadow.getQueueMode());
        playback.finish("maneuver-2");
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
        playback.speak(tts, Utterance.roadInstruction("Old exit", false, exit, 2));
        playback.speak(tts, Utterance.roadInstruction("Old follow-up", false, followUp, 3));

        String replacementText = "Replacement turn";
        playback.reset();
        playback.speak(tts, Utterance.roadInstruction(replacementText, false, replacement, 4));
        assertEquals(replacementText, shadowOf(tts).getLastSpokenText());
        playback.finish("maneuver-1");
        assertEquals(replacementText, shadowOf(tts).getLastSpokenText());
        playback.finish("maneuver-2");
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

        playback.speak(tts, new Utterance("Roundabout, exit two", false, exit, 1));
        playback.speak(tts, new Utterance("In eight seconds, turn right", true, followUp, 8));
        playback.speak(tts, new Utterance("In two seconds, turn right", false, followUp, 2));
        assertEquals("Roundabout, exit two", speechShadow.getLastSpokenText());

        ShadowSystemClock.advanceBy(Duration.ofSeconds(2));
        playback.finish("maneuver-1");
        assertEquals(NavigationManeuverSpeechFormatter.formatTurnSpeech(context, followUp, 0),
                speechShadow.getLastSpokenText());
        assertNull(audioShadow.getLastAbandonedAudioFocusRequest());
        playback.finish("maneuver-2");
        assertNotNull(audioShadow.getLastAbandonedAudioFocusRequest());
        tts.shutdown();
    }
}
