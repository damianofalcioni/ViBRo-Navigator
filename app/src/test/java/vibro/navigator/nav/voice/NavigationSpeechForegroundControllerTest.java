package vibro.navigator.nav.voice;

import static org.junit.Assert.assertEquals;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.foreground.NavigationForegroundController;
import vibro.navigator.nav.foreground.NavigationNotificationText;
import vibro.navigator.nav.guidance.NavigationRerouteNotice;
import vibro.navigator.nav.guidance.NavigationTurnPreview;
import vibro.navigator.nav.guidance.NavigationWrongDirectionNotice;
import vibro.navigator.nav.guidance.RouteDeviationPolicy;
import vibro.navigator.nav.guidance.NavigationTurnState;
import vibro.navigator.nav.guidance.NavigationTurnEventDispatcher;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.orientation.StationaryOrientationAdvisor;
import vibro.navigator.nav.route.VoiceHint;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.service.NavigationServiceTurnNotificationSink;

public class NavigationSpeechForegroundControllerTest {

    @Test
    public void progressConfidenceSuppressionAndRecoveryKeepSpeechAndNotificationsTogether() {
        RecordingForegroundController foregroundController = new RecordingForegroundController();
        RecordingAlertSpeaker speaker = new RecordingAlertSpeaker();
        NavigationSpeechForegroundController controller =
                new NavigationSpeechForegroundController(foregroundController, speaker);
        NavigationTurnEventDispatcher dispatcher = new NavigationTurnEventDispatcher(
                new NavigationServiceTurnNotificationSink(controller));
        NavigationTurnState state = new NavigationTurnState();
        GeoJsonRoute route = new GeoJsonRoute(
                Arrays.asList(new LatLon(0.0, 0.0), new LatLon(0.0, 0.001)),
                Collections.singletonList(new VoiceHint(1, 1, 0, 0.0, 0)), 77.0, 111.0);
        PolylineIndex index = new PolylineIndex(route.track);
        state.onRouteApplied(route, index, Collections.emptyList(), new LatLon(0.0, 0.0), 1.45f, 4f);
        double alongTrackMeters = index.totalLengthMeters() - 7.0;

        dispatcher.dispatch(state.evaluate(route, index, alongTrackMeters,
                0, 1.45f, Float.NaN, false, 1_000L, 0L, false).turnEvents);
        assertEquals(0, foregroundController.turnNotifications);
        assertEquals(0, speaker.turnSpeechCalls);

        dispatcher.dispatch(state.evaluate(route, index, alongTrackMeters,
                0, 1.45f, Float.NaN, true, 4_000L, 0L, false).turnEvents);
        assertEquals(1, foregroundController.turnNotifications);
        assertEquals(1, speaker.turnSpeechCalls);
        assertEquals(foregroundController.lastTurnHint, speaker.lastTurnHint);
        assertEquals(foregroundController.lastTurnTimeSeconds, speaker.lastTurnSpeechTimeSeconds, 0.0);

        dispatcher.dispatch(state.evaluate(route, index, alongTrackMeters,
                0, 1.45f, Float.NaN, true, 7_000L, 0L, false).turnEvents);
        assertEquals(1, foregroundController.turnNotifications);
        assertEquals(1, speaker.turnSpeechCalls);
    }

    @Test
    public void preparatoryTurnAlertUsesPreparatorySpeechAndStillPostsItsNotification() {
        RecordingForegroundController foreground = new RecordingForegroundController();
        RecordingAlertSpeaker speaker = new RecordingAlertSpeaker();
        var controller = new NavigationSpeechForegroundController(foreground, speaker);
        var dispatcher = new NavigationTurnEventDispatcher(new NavigationServiceTurnNotificationSink(controller));
        var turn = new VoiceHint(1, 5, 0, 0.0, 90);
        var route = new GeoJsonRoute(Arrays.asList(new LatLon(0, 0), new LatLon(0, 0.001)),
                Collections.singletonList(turn), 22, 111);
        var index = new PolylineIndex(route.track);
        var state = new NavigationTurnState();
        state.onRouteApplied(route, index, Collections.emptyList(), route.track.get(0), 5f, 4f);

        dispatcher.dispatch(state.evaluate(route, index, index.totalLengthMeters() - 55,
                0, 5f, 1_000L, 0L).turnEvents);
        dispatcher.dispatch(state.evaluate(route, index, index.totalLengthMeters() - 15,
                0, 5f, 9_000L, 0L).turnEvents);

        assertEquals(2, foreground.turnNotifications);
        assertEquals(1, speaker.preparatorySpeechCalls);
        assertEquals(1, speaker.turnSpeechCalls);
    }

    @Test
    public void closeTurnPreviewLeavesTheFirstNotificationAndAlertsAgainAfterYielding() {
        var foreground = new RecordingForegroundController();
        var speaker = new RecordingAlertSpeaker();
        var controller = new NavigationSpeechForegroundController(foreground, speaker);
        var dispatcher = new NavigationTurnEventDispatcher(new NavigationServiceTurnNotificationSink(controller));
        var left = new VoiceHint(1, 2, 0, 14, -90);
        var right = new VoiceHint(2, 5, 0, 222, 90);
        var route = new GeoJsonRoute(
                Arrays.asList(new LatLon(0, 0), new LatLon(0, .001), new LatLon(.000126, .001),
                        new LatLon(.000126, .003)), Arrays.asList(left, right), 70, 347);
        var index = new PolylineIndex(route.track);
        var state = new NavigationTurnState();
        state.onRouteApplied(route, index, Collections.emptyList(), null, 5f, 4f);
        double first = index.distanceAtPointIndex(1);

        dispatcher.dispatch(state.evaluate(route, index, first - 20, 0, 5f, 1_000L, 0L).turnEvents);
        dispatcher.dispatch(state.evaluate(route, index, first - 5, 0, 5f, 4_000L, 0L).turnEvents);

        assertEquals(2, foreground.turnNotifications);
        assertEquals(left, foreground.lastTurnHint);
        assertEquals(right, foreground.lastPreview.followUp());
        assertEquals(1, speaker.turnSpeechCalls);
        assertEquals(1, speaker.previewSpeechCalls);
        assertEquals(right, speaker.lastTurnHint);

        for (long nowMs = 5_000L; nowMs <= 20_000L; nowMs += 1_000L) {
            dispatcher.dispatch(state.evaluate(route, index, first - 5, 0, Float.NaN, nowMs, 0L).turnEvents);
        }
        assertEquals(1, speaker.previewSpeechCalls);
        assertEquals(2, foreground.turnNotifications);

        dispatcher.dispatch(state.evaluate(route, index, first + 2, 1, 0f, Float.NaN,
                true, false, 21_000L, 0L, false).turnEvents);
        assertEquals(left, speaker.lastPassedHint);
        dispatcher.dispatch(state.evaluate(route, index, first + 2, 1, 0f, Float.NaN,
                true, false, 26_000L, 0L, false).turnEvents);
        assertEquals(2, foreground.turnNotifications);

        dispatcher.dispatch(state.evaluate(route, index, first + 4, 1, 2.5f, 27_000L, 0L).turnEvents);
        assertEquals(3, foreground.turnNotifications);
        assertEquals(right, foreground.lastTurnHint);
        assertEquals(2, speaker.turnSpeechCalls);
        assertEquals(right, speaker.lastTurnHint);
    }

    @Test
    public void alertAfterARecentPreviewChecksWhetherSpeechFinishedWithoutPostingAgain() {
        var foreground = new RecordingForegroundController();
        var speaker = new RecordingAlertSpeaker();
        var controller = new NavigationSpeechForegroundController(foreground, speaker);
        var hint = new VoiceHint(2, 5, 0, 0, 90);

        controller.speakTurnAfterPreview(hint, 2, false);

        assertEquals(0, foreground.turnNotifications);
        assertEquals(1, speaker.conditionalSpeechCalls);
        assertEquals(hint, speaker.lastTurnHint);
        assertEquals(2, speaker.lastTurnSpeechTimeSeconds, 0);
    }

    @Test
    public void missingDirectionalVibrationPostsWhileSpeechStillChecksThePreview() {
        var foreground = new RecordingForegroundController();
        var speaker = new RecordingAlertSpeaker();
        var controller = new NavigationSpeechForegroundController(foreground, speaker);
        var hint = new VoiceHint(2, 5, 0, 0, 90);

        controller.sendTurnNotificationAfterPreview(hint, 12, 2);

        assertEquals(1, foreground.turnNotifications);
        assertEquals(hint, foreground.lastTurnHint);
        assertEquals(1, speaker.conditionalSpeechCalls);
        assertEquals(hint, speaker.lastTurnHint);
    }

    @Test
    public void closeRoundaboutEntryPostsAnEarlyDirectionalAlertAndKeepsTheBendsCue() {
        assertRoundaboutPreview(5_000L, false);
        assertRoundaboutPreview(20_000L, true);
    }

    private static void assertRoundaboutPreview(long passageTimeMs, boolean singleInstructionMode) {
        var foreground = new RecordingForegroundController();
        var speaker = new RecordingAlertSpeaker();
        var controller = new NavigationSpeechForegroundController(foreground, speaker);
        var dispatcher = new NavigationTurnEventDispatcher(new NavigationServiceTurnNotificationSink(controller));
        var bend = new VoiceHint(1, 6, 0, 8, 24);
        var roundabout = new VoiceHint(2, 13, 2, 80, -110);
        var route = new GeoJsonRoute(
                Arrays.asList(new LatLon(0, 0), new LatLon(0, .001), new LatLon(0, .00107),
                        new LatLon(.001, .00107)), Arrays.asList(bend, roundabout), 45, 230);
        var index = new PolylineIndex(route.track);
        var state = new NavigationTurnState();
        state.onRouteApplied(route, index, Collections.emptyList(), null, 6f, 3f);
        double first = index.distanceAtPointIndex(1);

        dispatcher.dispatch(state.evaluate(route, index, first - 20, 0, 6f, 1_000L, 0L, singleInstructionMode).turnEvents);
        dispatcher.dispatch(state.evaluate(route, index, first - 8, 0, 6f, 3_000L, 0L, singleInstructionMode).turnEvents);
        assertEquals(2, foreground.turnNotifications);
        assertEquals(bend, foreground.lastTurnHint);
        assertEquals(roundabout, foreground.lastPreview.followUp());
        assertEquals(bend, state.maneuverCueHint(false, index, first - 8));
        assertEquals(1, speaker.previewSpeechCalls);

        dispatcher.dispatch(state.evaluate(route, index, first + 3, 1, 6f, passageTimeMs, 0L,
                singleInstructionMode).turnEvents);
        assertEquals(3, foreground.turnNotifications);
        assertEquals(roundabout, foreground.lastTurnHint);
        assertEquals(roundabout, state.maneuverCueHint(false, index, first + 3));
        assertEquals(singleInstructionMode ? 0 : 1, speaker.conditionalSpeechCalls);
        assertEquals(singleInstructionMode ? 2 : 1, speaker.turnSpeechCalls);
    }

    @Test
    public void sendAlertNotificationsDelegatesAndSpeaksMatchingAlert() {
        RecordingForegroundController foregroundController = new RecordingForegroundController();
        RecordingAlertSpeaker speaker = new RecordingAlertSpeaker();
        NavigationSpeechForegroundController controller =
                new NavigationSpeechForegroundController(foregroundController, speaker);
        NavigationRerouteNotice rerouteNotice = NavigationRerouteNotice.fromDecision(
                new RouteDeviationPolicy().evaluate(25.0, 8f, 90.0, 90.0)
        );

        controller.sendImminentTurnNotification(new VoiceHint(0, 2, 0, 0.0, 0), 50.0, 5.0);
        controller.sendStationaryOrientationNotification(new StationaryOrientationAdvisor.Decision(-42.0));
        controller.sendOffRouteNotification(rerouteNotice);
        controller.sendWrongDirectionNotification(new NavigationWrongDirectionNotice(90.0, 270.0, 180.0));

        assertEquals(1, foregroundController.turnNotifications);
        assertEquals(1, foregroundController.stationaryOrientationNotifications);
        assertEquals(1, foregroundController.offRouteNotifications);
        assertEquals(1, foregroundController.wrongDirectionNotifications);
        assertEquals(1, speaker.turnSpeechCalls);
        assertEquals(5.0, speaker.lastTurnSpeechTimeSeconds, 0.0);
        assertEquals(1, speaker.stationaryOrientationSpeechCalls);
        assertEquals(1, speaker.offRouteSpeechCalls);
        assertEquals(1, speaker.wrongDirectionSpeechCalls);
    }

    private static final class RecordingForegroundController implements NavigationForegroundController {
        int turnNotifications;
        VoiceHint lastTurnHint;
        double lastTurnTimeSeconds;
        int stationaryOrientationNotifications;
        int offRouteNotifications;
        int wrongDirectionNotifications;
        NavigationTurnPreview lastPreview;

        @Override
        public void ensureChannels() {
        }

        @Override
        public void promoteToForeground(@NonNull NavigationRequest request, boolean paused, @NonNull NavigationNotificationText text) {
        }

        @Override
        public void updateOngoingInstruction(@NonNull NavigationRequest request, @NonNull NavigationNotificationText text) {
        }

        @Override
        public void stopForegroundService() {
        }

        @Override
        public boolean isOngoingNotificationVisible() {
            return true;
        }

        @Override
        public void sendImminentTurnNotification(
                @NonNull VoiceHint hint,
                double distanceMeters,
                double timeSeconds
        ) {
            turnNotifications++;
            lastTurnHint = hint;
            lastTurnTimeSeconds = timeSeconds;
        }

        @Override
        public void sendTurnPreviewNotification(@NonNull NavigationTurnPreview preview) {
            turnNotifications++;
            lastPreview = preview;
            lastTurnHint = preview.first();
            lastTurnTimeSeconds = preview.firstTimeSeconds();
        }

        @Override
        public void sendStationaryOrientationNotification(
                @NonNull StationaryOrientationAdvisor.Decision decision
        ) {
            stationaryOrientationNotifications++;
        }

        @Override
        public void sendOffRouteNotification(@NonNull NavigationRerouteNotice rerouteNotice) {
            offRouteNotifications++;
        }

        @Override
        public void sendWrongDirectionNotification(@NonNull NavigationWrongDirectionNotice wrongDirectionNotice) {
            wrongDirectionNotifications++;
        }
    }

    private static final class RecordingAlertSpeaker implements NavigationAlertSpeaker {
        int turnSpeechCalls;
        int preparatorySpeechCalls;
        int previewSpeechCalls;
        int conditionalSpeechCalls;
        VoiceHint lastTurnHint;
        VoiceHint lastPassedHint;
        double lastTurnSpeechTimeSeconds;
        int stationaryOrientationSpeechCalls;
        int offRouteSpeechCalls;
        int wrongDirectionSpeechCalls;

        @Override
        public void speakTurn(@NonNull VoiceHint hint, double timeSeconds) {
            turnSpeechCalls++;
            lastTurnHint = hint;
            lastTurnSpeechTimeSeconds = timeSeconds;
        }

        @Override
        public void speakPreparatoryTurn(@NonNull VoiceHint hint, double timeSeconds) {
            preparatorySpeechCalls++;
            lastTurnHint = hint;
            lastTurnSpeechTimeSeconds = timeSeconds;
        }

        @Override
        public void speakTurnPreview(@NonNull VoiceHint hint, double timeSeconds) {
            previewSpeechCalls++;
            lastTurnHint = hint;
        }

        @Override
        public void speakTurnUnlessPreviewFinished(@NonNull VoiceHint hint, double timeSeconds, boolean preparatory) {
            conditionalSpeechCalls++;
            lastTurnHint = hint;
            lastTurnSpeechTimeSeconds = timeSeconds;
        }

        @Override
        public void onTurnPassed(@NonNull VoiceHint hint) {
            lastPassedHint = hint;
        }

        @Override
        public void speakStationaryOrientation(@NonNull StationaryOrientationAdvisor.Decision decision) {
            stationaryOrientationSpeechCalls++;
        }

        @Override
        public void speakOffRoute(@NonNull NavigationRerouteNotice rerouteNotice) {
            offRouteSpeechCalls++;
        }

        @Override
        public void speakWrongDirection() {
            wrongDirectionSpeechCalls++;
        }

        @Override
        public void clearReplacedRouteSpeech() {
        }
    }
}
