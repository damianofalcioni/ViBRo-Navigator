package vibro.navigator.nav.voice;

import android.content.Context;

import androidx.annotation.Nullable;

import vibro.navigator.android.dispatch.AndroidTaskScheduler;
import vibro.navigator.dispatch.TaskScheduler;
import vibro.navigator.nav.route.VoiceHint;
import vibro.navigator.nav.voice.NavigationSpeechPlayback.DeferredTurn;
import vibro.navigator.nav.voice.NavigationSpeechPlayback.Kind;
import vibro.navigator.nav.voice.NavigationSpeechPlayback.Utterance;

/** Gives an imminent turn time to be heard once the preceding maneuver has been passed. */
final class NavigationTurnSpeechDeadline {
    private static final double IMMINENT_SPEECH_LEAD_SECONDS = 2.0;
    private final TaskScheduler scheduler = AndroidTaskScheduler.main();
    private final Runnable playIfDue;

    NavigationTurnSpeechDeadline(Runnable playIfDue) {
        this.playIfDue = playIfDue;
    }

    void schedule(@Nullable DeferredTurn next, @Nullable Utterance active, boolean activePassed) {
        cancel();
        if (!canInterrupt(next, active, activePassed)) {
            return;
        }
        double remaining = next.remainingSeconds();
        if (remaining <= IMMINENT_SPEECH_LEAD_SECONDS) {
            playIfDue.run();
        } else {
            postDeadline(remaining);
        }
    }

    void cancel() {
        scheduler.removeCallbacks(playIfDue);
    }

    @Nullable
    Utterance urgentInstruction(Context context, @Nullable DeferredTurn next, @Nullable Utterance active,
            boolean activePassed) {
        if (!canInterrupt(next, active, activePassed)) {
            return null;
        }
        double remaining = next.remainingSeconds();
        if (remaining > IMMINENT_SPEECH_LEAD_SECONDS) {
            postDeadline(remaining);
            return null;
        }
        VoiceHint turn = next.utterance().maneuver();
        return remaining > 0.0 ? Utterance.roadInstruction(
                NavigationManeuverSpeechFormatter.formatTurnDirection(context, turn), Kind.IMMEDIATE, turn, remaining)
                : null;
    }

    private void postDeadline(double remaining) {
        scheduler.postDelayed(playIfDue, Math.max(1L, Math.round((remaining - IMMINENT_SPEECH_LEAD_SECONDS) * 1000)));
    }

    private static boolean canInterrupt(@Nullable DeferredTurn next, @Nullable Utterance active, boolean activePassed) {
        return activePassed && active != null && next != null && next.utterance().kind() == Kind.IMMEDIATE
                && next.utterance().maneuver() != null && next.utterance().maneuver() != active.maneuver();
    }
}
