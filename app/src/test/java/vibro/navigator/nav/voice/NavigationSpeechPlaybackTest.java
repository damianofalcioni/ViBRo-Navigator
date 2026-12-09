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

        playback.speak(tts, "Roundabout, exit two", false);
        assertEquals(TextToSpeech.QUEUE_FLUSH, speechShadow.getQueueMode());
        playback.speak(tts, "Slight right", true);
        assertEquals(TextToSpeech.QUEUE_ADD, speechShadow.getQueueMode());
        playback.finish("maneuver-1");
        assertNull(audioShadow.getLastAbandonedAudioFocusRequest());

        playback.speak(tts, "Turn right", false);
        assertEquals(TextToSpeech.QUEUE_FLUSH, speechShadow.getQueueMode());
        playback.finish("maneuver-2");
        assertNull(audioShadow.getLastAbandonedAudioFocusRequest());
        playback.finish("maneuver-3");
        assertNotNull(audioShadow.getLastAbandonedAudioFocusRequest());
        tts.shutdown();
    }
}
