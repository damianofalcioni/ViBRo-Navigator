package vibro.navigator.nav.foreground;


import vibro.navigator.nav.guidance.NavigationRerouteNotice;
import vibro.navigator.nav.guidance.NavigationTurnPreview;
import vibro.navigator.nav.guidance.NavigationWrongDirectionNotice;
import vibro.navigator.nav.guidance.RouteDeviationPolicy;
import vibro.navigator.nav.service.NavigationService;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.res.XmlResourceParser;
import android.os.Build;
import android.os.IBinder;
import android.service.notification.StatusBarNotification;

import androidx.test.core.app.ApplicationProvider;

import vibro.navigator.R;
import vibro.navigator.android.foreground.AndroidNavigationForegroundController;
import vibro.navigator.nav.orientation.StationaryOrientationAdvisor;
import vibro.navigator.nav.route.VoiceHint;
import vibro.navigator.settings.AppNotificationSettings;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.xmlpull.v1.XmlPullParser;

import java.util.Collections;

import vibro.navigator.nav.model.NavigationRequest;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
public class NavigationForegroundControllerTest {

    private static final String ANDROID_XML_NAMESPACE = "http://schemas.android.com/apk/res/android";

    @Test
    @Config(qualifiers = "en")
    public void previewKeepsTheFirstDirectionVisibleAndDoesNotVibrateForAnOpposingFollowUp() {
        ServiceController<TestService> serviceController = Robolectric.buildService(TestService.class).create();
        TestService service = serviceController.get();
        AppNotificationSettings.setNavigationNotificationsEnabled(service, true);
        var controller = new AndroidNavigationForegroundController(service);
        controller.ensureChannels();
        var left = new VoiceHint(0, 2, 0, 12, -90);
        var roundabout = new VoiceHint(1, 13, 2, 100, -90);
        controller.sendImminentTurnNotification(left, 15, 3);
        controller.sendTurnPreviewNotification(new NavigationTurnPreview(left, 6, 1, roundabout, 4, false));

        var manager = service.getSystemService(NotificationManager.class);
        var notification = lastPostedNotification(manager);
        assertEquals(NavigationService.CHANNEL_ID_ALERT, notification.getChannelId());
        assertTrue(notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString().contains("Turn left"));
        assertEquals("Then roundabout, exit 2.", notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString());
        serviceController.destroy();
    }

    @Test
    public void foregroundNotificationRequestsImmediateDisplay() {
        ServiceController<TestService> serviceController = Robolectric.buildService(TestService.class).create();
        TestService service = serviceController.get();
        NavigationForegroundController controller = new AndroidNavigationForegroundController(service);
        controller.ensureChannels();
        var request = new NavigationRequest(null, null, null, Collections.emptyList());
        controller.promoteToForeground(request, false, NavigationNotificationText.EMPTY);

        Notification notification = shadowOf(service).getLastForegroundNotification();
        assertNotNull(notification);
        // Check the platform's display decision, which is not exposed by the public SDK.
        assertTrue(ReflectionHelpers.<Boolean>callInstanceMethod(notification, "shouldShowForegroundImmediately"));
        serviceController.destroy();
    }

    @Test
    public void ensureChannelsCreatesSilentDirectionalChannelsAndRemovesLegacyIds() {
        ServiceController<TestService> serviceController = Robolectric.buildService(TestService.class).create();
        TestService service = serviceController.get();
        NotificationManager notificationManager = service.getSystemService(NotificationManager.class);
        assertNotNull(notificationManager);

        notificationManager.createNotificationChannel(new NotificationChannel(
                "navigator.alerts.v1",
                "Legacy alerts",
                NotificationManager.IMPORTANCE_HIGH
        ));
        notificationManager.createNotificationChannel(new NotificationChannel(
                "navigator.turn.left",
                "Legacy left",
                NotificationManager.IMPORTANCE_HIGH
        ));
        notificationManager.createNotificationChannel(new NotificationChannel(
                "navigator.turn.left.v2",
                "Legacy left v2",
                NotificationManager.IMPORTANCE_HIGH
        ));
        notificationManager.createNotificationChannel(new NotificationChannel(
                "navigator.turn.right",
                "Legacy right",
                NotificationManager.IMPORTANCE_HIGH
        ));
        notificationManager.createNotificationChannel(new NotificationChannel(
                "navigator.turn.right.v2",
                "Legacy right v2",
                NotificationManager.IMPORTANCE_HIGH
        ));

        NavigationForegroundController controller = new AndroidNavigationForegroundController(service);
        controller.ensureChannels();

        assertNull(notificationManager.getNotificationChannel("navigator.alerts.v1"));
        assertNull(notificationManager.getNotificationChannel("navigator.turn.left"));
        assertNull(notificationManager.getNotificationChannel("navigator.turn.left.v2"));
        assertNull(notificationManager.getNotificationChannel("navigator.turn.right"));
        assertNull(notificationManager.getNotificationChannel("navigator.turn.right.v2"));

        NotificationChannel navChannel = notificationManager.getNotificationChannel(NavigationService.CHANNEL_ID_NAV);
        assertNotNull(navChannel);
        assertFalse(navChannel.shouldVibrate());
        assertNull(navChannel.getSound());

        NotificationChannel alertChannel = notificationManager.getNotificationChannel(NavigationService.CHANNEL_ID_ALERT);
        assertNotNull(alertChannel);
        assertTrue(alertChannel.shouldVibrate());
        assertArrayEquals(new long[]{0L, 600L}, alertChannel.getVibrationPattern());
        assertNull(alertChannel.getSound());

        NotificationChannel leftChannel = notificationManager.getNotificationChannel(NavigationService.CHANNEL_ID_TURN_LEFT);
        assertNotNull(leftChannel);
        assertArrayEquals(new long[]{0L, 300L, 100L, 300L}, leftChannel.getVibrationPattern());
        assertNull(leftChannel.getSound());

        NotificationChannel rightChannel = notificationManager.getNotificationChannel(NavigationService.CHANNEL_ID_TURN_RIGHT);
        assertNotNull(rightChannel);
        assertArrayEquals(new long[]{0L, 300L, 100L, 300L, 100L, 300L}, rightChannel.getVibrationPattern());
        assertNull(rightChannel.getSound());

        serviceController.destroy();
    }

    @Test
    public void notificationsUseExpectedChannels() {
        ServiceController<TestService> serviceController = Robolectric.buildService(TestService.class).create();
        TestService service = serviceController.get();
        AppNotificationSettings.setNavigationNotificationsEnabled(service, true);
        NotificationManager notificationManager = service.getSystemService(NotificationManager.class);
        assertNotNull(notificationManager);

        NavigationForegroundController controller = new AndroidNavigationForegroundController(service);
        controller.ensureChannels();

        controller.sendImminentTurnNotification(new VoiceHint(0, 2, 0, 0.0, 0), 50.0, 5.0);
        assertEquals(
                NavigationService.CHANNEL_ID_TURN_LEFT,
                lastPostedNotification(notificationManager).getChannelId()
        );

        controller.sendImminentTurnNotification(new VoiceHint(0, 5, 0, 0.0, 0), 50.0, 5.0);
        assertEquals(
                NavigationService.CHANNEL_ID_TURN_RIGHT,
                lastPostedNotification(notificationManager).getChannelId()
        );

        controller.sendImminentTurnNotification(new VoiceHint(0, 1, 0, 0.0, 0), 50.0, 5.0);
        assertEquals(
                NavigationService.CHANNEL_ID_ALERT,
                lastPostedNotification(notificationManager).getChannelId()
        );

        RouteDeviationPolicy policy = new RouteDeviationPolicy();
        NavigationRerouteNotice rerouteNotice = NavigationRerouteNotice.fromDecision(
                policy.evaluate(40.0, 5.0, null, 90.0)
        );
        controller.sendOffRouteNotification(rerouteNotice);
        assertEquals(
                NavigationService.CHANNEL_ID_ALERT,
                lastPostedNotification(notificationManager).getChannelId()
        );

        controller.sendWrongDirectionNotification(new NavigationWrongDirectionNotice(90.0, 270.0, 180.0));
        assertEquals(
                NavigationService.CHANNEL_ID_ALERT,
                lastPostedNotification(notificationManager).getChannelId()
        );

        serviceController.destroy();
    }

    @Test
    public void disabledNavigationNotificationsSuppressTransientAlerts() {
        ServiceController<TestService> serviceController = Robolectric.buildService(TestService.class).create();
        TestService service = serviceController.get();
        AppNotificationSettings.setNavigationNotificationsEnabled(service, false);
        NotificationManager notificationManager = service.getSystemService(NotificationManager.class);
        assertNotNull(notificationManager);
        notificationManager.cancelAll();

        NavigationForegroundController controller = new AndroidNavigationForegroundController(service);
        controller.ensureChannels();
        controller.sendImminentTurnNotification(new VoiceHint(0, 2, 0, 0.0, 0), 50.0, 5.0);
        controller.sendStationaryOrientationNotification(new StationaryOrientationAdvisor.Decision(45.0));
        controller.sendOffRouteNotification(NavigationRerouteNotice.fromDecision(
                new RouteDeviationPolicy().evaluate(40.0, 5.0, null, 90.0)
        ));
        controller.sendWrongDirectionNotification(new NavigationWrongDirectionNotice(90.0, 270.0, 180.0));

        assertEquals(0, notificationManager.getActiveNotifications().length);
        serviceController.destroy();
    }

    @Test
    public void notificationIconUsesPackageStableWhiteFill() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();

        assertEquals(R.color.white, notificationIconFillColorResId(context));
    }

    private static Notification lastPostedNotification(NotificationManager notificationManager) {
        StatusBarNotification[] notifications = notificationManager.getActiveNotifications();
        assertEquals(1, notifications.length);
        Notification notification = notifications[0].getNotification();
        assertNotNull(notification.getSmallIcon());
        assertEquals(R.drawable.ic_notification, notification.getSmallIcon().getResId());
        return notification;
    }

    private static int notificationIconFillColorResId(Context context) throws Exception {
        XmlResourceParser parser = context.getResources().getXml(R.drawable.ic_notification);
        try {
            int eventType = parser.getEventType();
            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG && "path".equals(parser.getName())) {
                    return parser.getAttributeResourceValue(ANDROID_XML_NAMESPACE, "fillColor", 0);
                }
                eventType = parser.next();
            }
        } finally {
            parser.close();
        }
        return 0;
    }

    public static final class TestService extends Service {
        @Override
        public IBinder onBind(Intent intent) {
            return null;
        }
    }
}
