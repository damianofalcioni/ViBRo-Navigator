package vibro.navigator.android.foreground;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.Service;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;

import vibro.navigator.R;
import vibro.navigator.logging.AppLogger;
import vibro.navigator.android.time.AndroidElapsedRealtimeClock;
import vibro.navigator.nav.directions.VoiceHintMapper;
import vibro.navigator.nav.foreground.NavigationForegroundController;
import vibro.navigator.nav.foreground.NavigationNotificationText;
import vibro.navigator.nav.format.NavigationTextFormatter;
import vibro.navigator.nav.format.NavigationTurnFollowUpText;
import vibro.navigator.nav.guidance.NavigationRerouteNotice;
import vibro.navigator.nav.guidance.NavigationTurnPreview;
import vibro.navigator.nav.guidance.NavigationWrongDirectionNotice;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.orientation.StationaryOrientationAdvisor;
import vibro.navigator.nav.route.VoiceHint;
import vibro.navigator.nav.service.NavigationService;
import vibro.navigator.settings.AppNotificationSettings;

public final class AndroidNavigationForegroundController implements NavigationForegroundController {

    private static final String TAG = "NavForeground";

    @NonNull
    private final Service service;
    @NonNull
    private final TransientNotificationTimeout transientNotificationTimeout;
    @NonNull
    private final OngoingNavigationNotification ongoingNotification;

    public AndroidNavigationForegroundController(@NonNull Service service) {
        this.service = service;
        this.ongoingNotification = new OngoingNavigationNotification(service);
        this.transientNotificationTimeout = TransientNotificationTimeout.forService(service);
    }

    @Override
    public void ensureChannels() {
        AndroidNavigationNotificationChannels.ensure(service);
    }

    @Override
    public void promoteToForeground(@NonNull NavigationRequest request, boolean paused, @NonNull NavigationNotificationText text) {
        ongoingNotification.promoteToForeground(request, paused, text);
    }

    @Override
    public void updateOngoingInstruction(@NonNull NavigationRequest request, @NonNull NavigationNotificationText text) {
        ongoingNotification.updateOngoingInstruction(request, text);
    }

    @Override
    public void stopForegroundService() {
        transientNotificationTimeout.cancel();
        ongoingNotification.stopForegroundService();
    }

    @Override
    public boolean isOngoingNotificationVisible() {
        return ongoingNotification.isOngoingNotificationVisible();
    }

    @Override
    public void sendImminentTurnNotification(@NonNull VoiceHint hint, double distanceMeters, double timeSeconds) {
        if (!canSendNavigationNotification()) {
            return;
        }
        String message = NavigationTextFormatter.formatTurnNotification(service, hint, distanceMeters, timeSeconds);
        var direction = VoiceHintMapper.toDirection(hint).kind;
        sendGuidanceNotification(service.getString(R.string.app_name), message,
                AndroidNavigationNotificationChannels.turnChannel(direction),
                AndroidNavigationNotificationChannels.legacyTurnVibration(direction));
    }

    @Override
    public void sendTurnPreviewNotification(@NonNull NavigationTurnPreview preview) {
        if (!canSendNavigationNotification()) {
            return;
        }
        String first = NavigationTextFormatter.formatTurnNotification(service, preview.first(),
                preview.firstDistanceMeters(), preview.firstTimeSeconds());
        String next = NavigationTurnFollowUpText.format(service, preview.followUp());
        var vibration = preview.vibrationDirection();
        sendGuidanceNotification(first, next, AndroidNavigationNotificationChannels.turnChannel(vibration),
                AndroidNavigationNotificationChannels.legacyTurnVibration(vibration));
    }

    @Override
    public void sendStationaryOrientationNotification(@NonNull StationaryOrientationAdvisor.Decision decision) {
        if (!canSendNavigationNotification()) {
            return;
        }
        String channelId = decision.turnRight()
                ? NavigationService.CHANNEL_ID_TURN_RIGHT
                : NavigationService.CHANNEL_ID_TURN_LEFT;
        String message = NavigationTextFormatter.formatStationaryOrientationNotification(service, decision);

        long[] vibration = decision.turnRight() ? AndroidNavigationNotificationChannels.rightVibrationPattern()
                : AndroidNavigationNotificationChannels.leftVibrationPattern();
        sendGuidanceNotification(service.getString(R.string.app_name), message, channelId, vibration);
        AppLogger.i(TAG, "Sent stationary orientation notification message=" + message);
    }

    @Override
    public void sendOffRouteNotification(@NonNull NavigationRerouteNotice rerouteNotice) {
        if (!canSendNavigationNotification()) {
            return;
        }
        String title = service.getString(R.string.notification_off_route_title);
        String message = NavigationTextFormatter.formatOffRouteNotification(service, rerouteNotice);
        sendAlertNotification(title, message);
        AppLogger.i(TAG, "Sent off-route notification reason=" + rerouteNotice.reason + " message=" + message);
    }

    @Override
    public void sendWrongDirectionNotification(@NonNull NavigationWrongDirectionNotice wrongDirectionNotice) {
        if (!canSendNavigationNotification()) {
            return;
        }
        String title = service.getString(R.string.notification_wrong_direction_title);
        String message = NavigationTextFormatter.formatWrongDirectionNotification(service, wrongDirectionNotice);
        sendAlertNotification(title, message);
        AppLogger.i(TAG, "Sent wrong-direction notification message=" + message);
    }

    private void sendAlertNotification(@NonNull String title, @NonNull String message) {
        sendGuidanceNotification(title, message, NavigationService.CHANNEL_ID_ALERT,
                AndroidNavigationNotificationChannels.genericAlertVibrationPattern());
    }

    private boolean canSendNavigationNotification() {
        boolean enabled = AppNotificationSettings.areNavigationNotificationsEnabled(service);
        if (!enabled) {
            AppLogger.d(TAG, "Navigation alert notification suppressed by setting");
        }
        return enabled;
    }

    private void sendGuidanceNotification(String title, String message, String channelId, long[] legacyVibration) {
        NotificationCompat.Builder builder = AndroidNavigationNotificationChannels.guidanceAlert(service, channelId);
        if (builder == null) {
            return;
        }
        builder.setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(message))
                .setAutoCancel(true);

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            builder.setVibrate(legacyVibration);
        }

        NotificationManager notificationManager = (NotificationManager) service.getSystemService(Service.NOTIFICATION_SERVICE);
        if (notificationManager == null) {
            AppLogger.w(TAG, "NotificationManager unavailable, cannot send guidance notification");
            return;
        }
        postTransientNotification(notificationManager, builder.build());
        AppLogger.d(TAG, "Sent guidance notification channel=" + channelId
                + " notificationId=" + NavigationService.NOTIFICATION_ID_TURN
                + " message=" + message);
    }

    private void postTransientNotification(
            @NonNull NotificationManager notificationManager,
            @NonNull Notification notification
    ) {
        long postStartedMs = AndroidElapsedRealtimeClock.INSTANCE.elapsedRealtimeMs();
        notificationManager.notify(NavigationService.NOTIFICATION_ID_TURN, notification);
        AppLogger.d(TAG, "Notification post completed notificationId=" + NavigationService.NOTIFICATION_ID_TURN
                + " postedElapsedMs=" + AndroidElapsedRealtimeClock.INSTANCE.elapsedRealtimeMs()
                + " postCallDurationMs=" + (AndroidElapsedRealtimeClock.INSTANCE.elapsedRealtimeMs() - postStartedMs)
                + " deliveryReceipt=unobserved");
        transientNotificationTimeout.schedule();
    }
}
