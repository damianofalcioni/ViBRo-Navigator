package vibro.navigator.nav.orientation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.foreground.NavigationForegroundController;
import vibro.navigator.nav.foreground.NavigationNotificationText;
import vibro.navigator.nav.guidance.NavigationRerouteNotice;
import vibro.navigator.nav.guidance.NavigationWrongDirectionNotice;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationLocationProviders;
import vibro.navigator.nav.format.TestNavigationTextResources;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.model.NavigationRoutingMode;
import vibro.navigator.nav.route.VoiceHint;
import vibro.navigator.nav.session.NavigationSession;
import vibro.navigator.nav.session.NavigationSessionResourceAdapter;
import vibro.navigator.nav.time.ElapsedRealtimeClock;

public class NavigationOrientationControllerTest {

    private static final long START_MS = 1_000L;
    private static final long AFTER_DWELL_MS = 7_500L;

    @Test
    public void shouldDispatchCompassUiRequiresActiveRouteVisibleUiAndInteractiveScreen() {
        assertTrue(NavigationOrientationController.shouldDispatchCompassUi(true, true, true));
        assertFalse(NavigationOrientationController.shouldDispatchCompassUi(false, true, true));
        assertFalse(NavigationOrientationController.shouldDispatchCompassUi(true, false, true));
        assertFalse(NavigationOrientationController.shouldDispatchCompassUi(true, true, false));
    }

    @Test
    public void shouldEvaluateStationaryOrientationRequiresActiveRouteAndNoReroute() {
        assertTrue(NavigationOrientationController.shouldEvaluateStationaryOrientation(true, false));
        assertFalse(NavigationOrientationController.shouldEvaluateStationaryOrientation(false, false));
        assertFalse(NavigationOrientationController.shouldEvaluateStationaryOrientation(true, true));
    }

    @Test
    public void headingSampleUpdateSendsStationaryOrientationAfterLocationEvaluationWaitedForSensor() {
        MutableClock clock = new MutableClock(START_MS);
        FakeHeadingMonitor headingMonitor = new FakeHeadingMonitor();
        RecordingForegroundController foregroundController = new RecordingForegroundController();
        NavigationOrientationController controller = new NavigationOrientationController(
                callback -> headingMonitor.attach(callback),
                () -> 0,
                clock,
                Runnable::run,
                new PassiveCompassUiState()
        );
        NavigationSession session = straightLineSession();
        clock.nowMs = START_MS + 1_000L;
        controller.start();

        controller.maybeSendStationaryOrientationNotification(session, foregroundController);
        clock.nowMs = AFTER_DWELL_MS;
        headingMonitor.emit(sample(270.0, AFTER_DWELL_MS));

        assertEquals(1, foregroundController.decisions.size());
        assertEquals(180.0, foregroundController.decisions.get(0).absoluteTurnDegrees(), 0.001);
    }

    @Test
    public void freshCompassCannotAnnounceOrRetainOrientationFromAnExpiredStop() {
        MutableClock clock = new MutableClock(START_MS + 1_000);
        FakeHeadingMonitor monitor = new FakeHeadingMonitor();
        RecordingForegroundController foreground = new RecordingForegroundController();
        NavigationOrientationController controller = new NavigationOrientationController(
                callback -> monitor.attach(callback), () -> 0, clock, Runnable::run, new PassiveCompassUiState());
        controller.start();
        controller.maybeSendStationaryOrientationNotification(straightLineSession(), foreground);
        clock.nowMs = 12_001;
        monitor.emit(sample(270, clock.nowMs));
        assertTrue(foreground.decisions.isEmpty());
        assertNull(controller.activeOrientationCue());
    }

    @Test
    public void stopExpiryClearsAnOrientationCueAlreadyShown() {
        MutableClock clock = new MutableClock(START_MS + 1_000);
        FakeHeadingMonitor monitor = new FakeHeadingMonitor();
        RecordingForegroundController foreground = new RecordingForegroundController();
        NavigationOrientationController controller = new NavigationOrientationController(
                callback -> monitor.attach(callback), () -> 0, clock, Runnable::run, new PassiveCompassUiState());
        controller.start();
        controller.maybeSendStationaryOrientationNotification(straightLineSession(), foreground);
        clock.nowMs = AFTER_DWELL_MS;
        monitor.emit(sample(270, clock.nowMs));
        assertEquals(1, foreground.decisions.size());
        clock.nowMs = 12_001;
        monitor.emit(sample(270, clock.nowMs));
        assertEquals(1, foreground.decisions.size());
        assertNull(controller.activeOrientationCue());
    }

    @NonNull
    private static NavigationSession straightLineSession() {
        NavigationSession session = new NavigationSession();
        session.loadRequest(new NavigationRequest(
                NavigationRoutingMode.STRAIGHT_LINE,
                null,
                "Destination",
                new LatLon(0.0, 0.001),
                Collections.emptyList()
        ));
        assertTrue(NavigationSessionResourceAdapter.start(
                session,
                TestNavigationTextResources.metric(),
                START_MS
        ));
        NavigationSessionResourceAdapter.onRawLocationChanged(
                session,
                TestNavigationTextResources.metric(),
                location(START_MS),
                START_MS
        );
        NavigationSessionResourceAdapter.onRawLocationChanged(
                session,
                TestNavigationTextResources.metric(),
                location(START_MS + 1_000L),
                START_MS + 1_000L
        );
        return session;
    }

    @NonNull
    private static NavigationLocation location(long timeMs) {
        NavigationLocation location = new NavigationLocation(NavigationLocationProviders.GPS_PROVIDER);
        location.setLatitude(0.0);
        location.setLongitude(0.0);
        location.setTime(timeMs);
        location.setAccuracy(5f);
        location.setSpeed(0f);
        return location;
    }

    @NonNull
    private static GeomagneticOrientationMonitor.Sample sample(double headingDegrees, long elapsedRealtimeMs) {
        return new GeomagneticOrientationMonitor.Sample(
                headingDegrees,
                0.0,
                0.0,
                HeadingAccuracyStatus.HIGH,
                3.0,
                elapsedRealtimeMs
        );
    }

    private static final class MutableClock implements ElapsedRealtimeClock {
        private long nowMs;

        MutableClock(long nowMs) {
            this.nowMs = nowMs;
        }

        @Override
        public long elapsedRealtimeMs() {
            return nowMs;
        }
    }

    private static final class FakeHeadingMonitor implements NavigationHeadingMonitor {
        @Nullable
        private GeomagneticOrientationMonitor.Callback callback;
        @Nullable
        private GeomagneticOrientationMonitor.Sample latestSample;

        @NonNull
        FakeHeadingMonitor attach(@NonNull GeomagneticOrientationMonitor.Callback callback) {
            this.callback = callback;
            return this;
        }

        @Override
        public boolean start() {
            return true;
        }

        @Override
        public void stop() {
        }

        @Nullable
        @Override
        public GeomagneticOrientationMonitor.Sample getLatestSample() {
            return latestSample;
        }

        void emit(@NonNull GeomagneticOrientationMonitor.Sample sample) {
            latestSample = sample;
            if (callback != null) {
                callback.onSampleUpdated(sample);
            }
        }
    }

    private static final class PassiveCompassUiState implements NavigationOrientationController.CompassUiState {
        @Override
        public boolean shouldDispatchCompassUi() {
            return false;
        }

        @Override
        public boolean hasStateListeners() {
            return false;
        }

        @Override
        public void requestStateRefresh() {
        }
    }

    private static final class RecordingForegroundController implements NavigationForegroundController {
        private final List<StationaryOrientationAdvisor.Decision> decisions = new ArrayList<>();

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
            return false;
        }

        @Override
        public void sendImminentTurnNotification(
                @NonNull VoiceHint hint,
                double distanceMeters,
                double timeSeconds
        ) {
        }

        @Override
        public void sendStationaryOrientationNotification(
                @NonNull StationaryOrientationAdvisor.Decision decision
        ) {
            decisions.add(decision);
        }

        @Override
        public void sendOffRouteNotification(@NonNull NavigationRerouteNotice rerouteNotice) {
        }

        @Override
        public void sendWrongDirectionNotification(@NonNull NavigationWrongDirectionNotice wrongDirectionNotice) {
        }
    }

}
