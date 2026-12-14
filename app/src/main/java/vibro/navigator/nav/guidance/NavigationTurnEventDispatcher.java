package vibro.navigator.nav.guidance;

import androidx.annotation.NonNull;

import vibro.navigator.nav.directions.DirectionInfo;
import vibro.navigator.nav.directions.VoiceHintMapper;
import vibro.navigator.nav.route.VoiceHint;
import vibro.navigator.logging.AppLogger;

import java.util.List;
import java.util.Objects;

public final class NavigationTurnEventDispatcher {

    public interface TurnNotificationSink {
        void sendImminentTurnNotification(@NonNull VoiceHint hint, double distanceMeters, double timeSeconds);

        default void onTurnPassed(@NonNull VoiceHint hint) {
        }

        default void sendPreparatoryTurnNotification(@NonNull VoiceHint hint, double distanceMeters, double timeSeconds) {
            sendImminentTurnNotification(hint, distanceMeters, timeSeconds);
        }

        default void sendTurnPreviewNotification(@NonNull NavigationTurnPreview preview) {
        }

        default void sendTurnNotificationAfterPreview(@NonNull VoiceHint hint, double distanceMeters,
                double timeSeconds) {
            sendImminentTurnNotification(hint, distanceMeters, timeSeconds);
        }

        default void speakTurnAfterPreview(@NonNull VoiceHint hint, double timeSeconds,
                boolean preparatory, boolean previewRecent) {
        }
    }

    private static final String TAG = "NavTurnEvents";

    private final TurnNotificationSink notificationSink;

    public NavigationTurnEventDispatcher(@NonNull TurnNotificationSink notificationSink) {
        this.notificationSink = notificationSink;
    }

    public void dispatch(@NonNull List<NavigationTurnEvent> turnEvents) {
        for (NavigationTurnEvent event : turnEvents) {
            switch (event.type) {
                case PASSED:
                    AppLogger.i(TAG, "Passed voice hint hintTrackIndex=" + event.hint.indexInTrack);
                    notificationSink.onTurnPassed(event.hint);
                    break;
                case INITIAL:
                    AppLogger.i(TAG, "Sent initial turn notification distanceMeters=" + event.distanceMeters
                            + " timeSeconds=" + event.timeSeconds);
                    notifyTurn(event);
                    break;
                case IMMINENT:
                    notifyTurn(event);
                    break;
            }
        }
    }

    private void notifyTurn(@NonNull NavigationTurnEvent event) {
        VoiceHint hint = event.hint;
        DirectionInfo directionInfo = VoiceHintMapper.toDirection(hint);
        AppLogger.i(TAG, "Imminent turn kind=" + directionInfo.kind
                + " hintTrackIndex=" + hint.indexInTrack + " command=" + hint.command
                + " distanceMeters=" + event.distanceMeters
                + " timeSeconds=" + event.timeSeconds);
        switch (event.delivery) {
            case PREVIEW -> notificationSink.sendTurnPreviewNotification(Objects.requireNonNull(event.preview));
            case ALERT_AFTER_PREVIEW ->
                    notificationSink.sendTurnNotificationAfterPreview(hint, event.distanceMeters, event.timeSeconds);
            case SPEECH_AFTER_PREVIEW, SPEECH_AFTER_EXPIRED_PREVIEW ->
                    notificationSink.speakTurnAfterPreview(hint, event.timeSeconds, event.preparatory,
                            event.delivery == NavigationTurnEvent.Delivery.SPEECH_AFTER_PREVIEW);
            case STANDARD -> notifyStandardTurn(event);
        }
    }

    private void notifyStandardTurn(NavigationTurnEvent event) {
        if (event.preparatory) {
            notificationSink.sendPreparatoryTurnNotification(event.hint, event.distanceMeters, event.timeSeconds);
        } else {
            notificationSink.sendImminentTurnNotification(event.hint, event.distanceMeters, event.timeSeconds);
        }
    }
}
