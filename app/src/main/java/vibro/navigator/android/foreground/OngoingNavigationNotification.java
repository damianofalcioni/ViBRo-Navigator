package vibro.navigator.android.foreground;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.service.notification.StatusBarNotification;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;

import vibro.navigator.R;
import vibro.navigator.android.intent.AndroidNavigationRequestIntentContract;
import vibro.navigator.logging.AppLogger;
import vibro.navigator.main.MainActivity;
import vibro.navigator.nav.foreground.NavigationNotificationText;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.service.NavigationService;
import vibro.navigator.nav.ui.NavigationActivity;

final class OngoingNavigationNotification {
    private static final String TAG = "OngoingNavNotification";
    private final Service service;
    @Nullable
    private NavigationRequest activeNotificationRequest;
    @NonNull
    private NavigationNotificationText postedText = NavigationNotificationText.EMPTY;

    OngoingNavigationNotification(@NonNull Service service) {
        this.service = service;
    }

    void promoteToForeground(@NonNull NavigationRequest request, boolean paused, @NonNull NavigationNotificationText text) {
        Notification notification = buildOngoingNotification(request, paused, text);
        ServiceCompat.startForeground(
                service,
                NavigationService.NOTIFICATION_ID_ONGOING,
                notification,
                foregroundServiceType()
        );
        activeNotificationRequest = paused ? null : request;
        postedText = text;
    }

    void updateOngoingInstruction(@NonNull NavigationRequest request, @NonNull NavigationNotificationText text) {
        if (activeNotificationRequest != request || postedText.equals(text)) {
            return;
        }
        NotificationManager manager = service.getSystemService(NotificationManager.class);
        // Refresh in place only; the foreground coordinator owns restoration and dismissal.
        if (manager != null && isVisible(manager)) {
            manager.notify(NavigationService.NOTIFICATION_ID_ONGOING,
                    buildOngoingNotification(request, false, text));
            postedText = text;
        }
    }

    void stopForegroundService() {
        activeNotificationRequest = null;
        ServiceCompat.stopForeground(service, ServiceCompat.STOP_FOREGROUND_REMOVE);
    }

    boolean isOngoingNotificationVisible() {
        NotificationManager notificationManager = service.getSystemService(NotificationManager.class);
        if (notificationManager == null) {
            AppLogger.w(TAG, "NotificationManager unavailable while checking foreground notification");
            return true;
        }
        return isVisible(notificationManager);
    }

    private static boolean isVisible(@NonNull NotificationManager manager) {
        try {
            StatusBarNotification[] notifications = manager.getActiveNotifications();
            for (StatusBarNotification notification : notifications) {
                if (notification.getId() == NavigationService.NOTIFICATION_ID_ONGOING) {
                    return true;
                }
            }
            return false;
        } catch (Exception e) {
            AppLogger.w(TAG, "Failed to query active notifications", e);
            return true;
        }
    }

    @NonNull
    private Notification buildOngoingNotification(@NonNull NavigationRequest request, boolean paused,
            @NonNull NavigationNotificationText text) {
        Intent stopNavigationIntent = new Intent(service, NavigationService.class);
        stopNavigationIntent.setAction(NavigationService.ACTION_STOP);
        PendingIntent stopNavigationPendingIntent = PendingIntent.getService(
                service,
                1,
                stopNavigationIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Intent openNavigationIntent = new Intent(service, MainActivity.class);
        openNavigationIntent.putExtra(MainActivity.EXTRA_OPEN_NAVIGATION, true);
        openNavigationIntent.putExtra(NavigationActivity.EXTRA_RESUME_EXISTING, true);
        openNavigationIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        AndroidNavigationRequestIntentContract.putInto(openNavigationIntent, request);
        PendingIntent openNavigationPendingIntent = PendingIntent.getActivity(
                service,
                0,
                openNavigationIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        String message = paused ? service.getString(R.string.notification_nav_paused_text) : text.collapsedBody();
        String expanded = paused ? message : text.expandedBody();
        var builder = new NotificationCompat.Builder(service, NavigationService.CHANNEL_ID_NAV)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(resolveTitle(paused, text))
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setOngoing(true)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setDeleteIntent(stopNavigationPendingIntent)
                .setContentIntent(openNavigationPendingIntent);
        if (!message.isEmpty()) {
            builder.setContentText(message);
        }
        if (!expanded.isEmpty()) {
            // The one-line collapsed title may hide the maneuver words. Give them the
            // wrapping body space in the standard expanded template, not a second title.
            var style = new NotificationCompat.BigTextStyle().bigText(expanded);
            if (!paused) {
                style.setBigContentTitle("");
            }
            builder.setStyle(style);
        }
        return builder.build();
    }

    private String resolveTitle(boolean paused, NavigationNotificationText text) {
        if (paused) {
            return service.getString(R.string.notification_nav_paused);
        }
        return text.title().isEmpty() ? service.getString(R.string.notification_nav_running) : text.title();
    }

    private static int foregroundServiceType() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return ForegroundServiceTypes.location();
        }
        return 0;
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private static final class ForegroundServiceTypes {
        private static int location() {
            return ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
        }
    }
}
