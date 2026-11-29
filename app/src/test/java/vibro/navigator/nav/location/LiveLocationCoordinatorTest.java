package vibro.navigator.nav.location;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class LiveLocationCoordinatorTest {

    private static final long NOW_MS = 100_000L;
    private static final String GPS_PROVIDER = "gps";
    private static final String NETWORK_PROVIDER = "network";

    @Test
    public void logExampleAcceptsFreshNetworkImprovementBelowOldFifteenMeterMargin() {
        LiveLocationCoordinator coordinator = new LiveLocationCoordinator();
        NavigationLocation gps = location(GPS_PROVIDER, 1L, NOW_MS - 2_547L, 37.56744f, 48.2, 16.37);
        coordinator.remember(gps);
        coordinator.markDispatched(gps, NOW_MS - 2_547L);
        coordinator.remember(location(NETWORK_PROVIDER, 2L, NOW_MS - 99L, 23.95f, 48.2, 16.37));
        LiveLocationCoordinator.Selection selection = coordinator.selectBestLiveSelection(NOW_MS);
        assertNotNull(selection);
        assertEquals(NETWORK_PROVIDER, selection.location.getProvider());
        assertTrue(coordinator.shouldDispatch(selection, NOW_MS, 3_000L));
    }

    @Test
    public void olderNetworkWithSmallerRadiusDoesNotReplaceFreshGps() {
        LiveLocationCoordinator coordinator = new LiveLocationCoordinator();
        coordinator.remember(newFix(GPS_PROVIDER, 197L, 61.346672f, 48.2, 16.37));
        coordinator.remember(newFix(NETWORK_PROVIDER, 14_486L, 21.264f, 48.2, 16.37));
        assertEquals(GPS_PROVIDER, coordinator.selectBestLiveFix(NOW_MS).provider);
    }

    @Test
    public void marginalAccuracyDifferenceRetainsGps() {
        LiveLocationCoordinator coordinator = new LiveLocationCoordinator();
        coordinator.remember(newFix(GPS_PROVIDER, 800L, 24f, 48.2, 16.37));
        coordinator.remember(newFix(NETWORK_PROVIDER, 100L, 20f, 48.2, 16.37));
        assertEquals(GPS_PROVIDER, coordinator.selectBestLiveFix(NOW_MS).provider);
    }

    @Test
    public void selectBestLiveLocation_prefersMoreAccurateGpsWhenFresh() {
        LiveLocationCoordinator coordinator = new LiveLocationCoordinator();
        coordinator.remember(newFix(NETWORK_PROVIDER, 500L, 35f, 48.20d, 16.37d));
        coordinator.remember(newFix(GPS_PROVIDER, 700L, 5f, 48.21d, 16.38d));

        NavigationLocationFix selected = coordinator.selectBestLiveFix(NOW_MS);

        assertNotNull(selected);
        assertEquals(GPS_PROVIDER, selected.provider);
        assertEquals(48.21d, selected.lat, 0.0);
        assertEquals(16.38d, selected.lon, 0.0);
    }

    @Test
    public void selectBestLiveLocation_prefersMuchFresherNetworkFix() {
        LiveLocationCoordinator coordinator = new LiveLocationCoordinator();
        coordinator.remember(newFix(GPS_PROVIDER, 12_000L, 8f, 48.20d, 16.37d));
        coordinator.remember(newFix(NETWORK_PROVIDER, 1_000L, 12f, 48.25d, 16.40d));

        NavigationLocationFix selected = coordinator.selectBestLiveFix(NOW_MS);

        assertNotNull(selected);
        assertEquals(NETWORK_PROVIDER, selected.provider);
        assertEquals(48.25d, selected.lat, 0.0);
        assertEquals(16.40d, selected.lon, 0.0);
    }

    @Test
    public void shouldDispatch_rejectsSameFixButAcceptsAccuracyImprovement() {
        LiveLocationCoordinator coordinator = new LiveLocationCoordinator();
        NavigationLocationFix initial =
                newFix(GPS_PROVIDER, 500L, 30f, 48.20d, 16.37d);
        coordinator.markDispatched(initial);

        assertFalse(coordinator.shouldDispatch(initial));

        NavigationLocationFix improved =
                newFix(GPS_PROVIDER, 500L, 10f, 48.20d, 16.37d);

        assertTrue(coordinator.shouldDispatch(improved));
    }

    @Test
    public void onlyAValidRecentCopyOfTheAcceptedMeasurementConfirmsDelivery() {
        LiveLocationCoordinator coordinator = new LiveLocationCoordinator();
        NavigationLocation accepted = location(NETWORK_PROVIDER, 1L, NOW_MS, 30f, 48.2, 16.37);
        coordinator.markDispatched(accepted, NOW_MS);

        assertTrue(coordinator.matchesRecentDispatchedLocation(new NavigationLocation(accepted), NOW_MS + 1_000L));
        assertFalse(coordinator.matchesRecentDispatchedLocation(accepted, NOW_MS - 1L));
        assertFalse(coordinator.matchesRecentDispatchedLocation(accepted, NOW_MS + 16_000L));
        assertFalse(coordinator.matchesRecentDispatchedLocation(
                location(NETWORK_PROVIDER, 1L, NOW_MS, 30f, 48.21, 16.37), NOW_MS));
        assertFalse(coordinator.matchesRecentDispatchedLocation(
                location(GPS_PROVIDER, 1L, NOW_MS, 30f, 48.2, 16.37), NOW_MS));
    }

    @Test
    public void shouldDispatch_rejectsEarlyCrossProviderFixInsideRequestedInterval() {
        LiveLocationCoordinator coordinator = new LiveLocationCoordinator();
        NavigationLocation gps = location(GPS_PROVIDER, 1_000_000L, 100_000L, 5f, 48.20d, 16.37d);
        coordinator.markDispatched(gps, 100_000L);
        NavigationLocation fused = location(
                LiveLocationCoordinator.FUSED_PROVIDER,
                1_008_000L,
                108_000L,
                5f,
                48.21d,
                16.38d
        );

        assertFalse(coordinator.shouldDispatch(fused, 108_000L, 60_000L));
        assertTrue(coordinator.shouldDispatch(fused, 160_000L, 60_000L));
    }

    @Test
    public void shouldDispatch_acceptsMateriallyBetterCrossProviderFixInsideRequestedInterval() {
        LiveLocationCoordinator coordinator = new LiveLocationCoordinator();
        NavigationLocation fused = location(
                LiveLocationCoordinator.FUSED_PROVIDER,
                1_000_000L,
                100_000L,
                40f,
                48.20d,
                16.37d
        );
        coordinator.markDispatched(fused, 100_000L);
        NavigationLocation gps = location(GPS_PROVIDER, 1_001_000L, 101_000L, 5f, 48.20d, 16.37d);

        assertTrue(coordinator.shouldDispatch(gps, 101_000L, 60_000L));
    }

    @Test
    public void selectBestLiveLocation_acceptsFusedFixWhenItIsOnlyFreshCandidate() {
        LiveLocationCoordinator coordinator = new LiveLocationCoordinator();
        coordinator.remember(newFix(LiveLocationCoordinator.FUSED_PROVIDER, 500L, 8f, 48.30d, 16.41d));

        NavigationLocationFix selected = coordinator.selectBestLiveFix(NOW_MS);

        assertNotNull(selected);
        assertEquals(LiveLocationCoordinator.FUSED_PROVIDER, selected.provider);
        assertEquals(48.30d, selected.lat, 0.0);
        assertEquals(16.41d, selected.lon, 0.0);
    }

    @Test
    public void selectBestLiveLocation_usesElapsedRealtimeWhenAvailable() {
        LiveLocationCoordinator coordinator = new LiveLocationCoordinator();
        coordinator.remember(location(GPS_PROVIDER, 1_000_000L, NOW_MS - 20_000L, 5f, 48.20d, 16.37d));
        coordinator.remember(location(NETWORK_PROVIDER, 900_000L, NOW_MS - 1_000L, 12f, 48.25d, 16.40d));

        NavigationLocation selected = coordinator.selectBestLiveLocation(NOW_MS);

        assertNotNull(selected);
        assertEquals(NETWORK_PROVIDER, selected.getProvider());
        assertEquals(48.25d, selected.getLatitude(), 0.0);
        assertEquals(16.40d, selected.getLongitude(), 0.0);
    }

    @Test
    public void rejectsOlderFixEvenWhenMoreAccurateAndWithinOldTolerance() {
        LiveLocationCoordinator coordinator = new LiveLocationCoordinator();
        NavigationLocationFix initial = newFix(GPS_PROVIDER, 500, 25, 48.2, 16.37);
        coordinator.markDispatched(initial);
        assertFalse(coordinator.shouldDispatch(newFix(GPS_PROVIDER, 501, 5, 48.2, 16.37)));
    }

    @Test
    public void rejectsSameTimeDifferentCoordinatesWithoutAccuracyImprovement() {
        LiveLocationCoordinator coordinator = new LiveLocationCoordinator();
        coordinator.markDispatched(newFix(GPS_PROVIDER, 500, 5, 48.2, 16.37));
        assertFalse(coordinator.shouldDispatch(newFix(GPS_PROVIDER, 500, 5, 48.21, 16.38)));
    }

    @Test
    public void invalidOrOlderProviderFixCannotReplaceValidCachedFix() {
        LiveLocationCoordinator coordinator = new LiveLocationCoordinator();
        NavigationLocationFix initial = newFix(GPS_PROVIDER, 500, 5, 48.2, 16.37);
        coordinator.remember(initial);
        coordinator.remember(newFix(GPS_PROVIDER, 501, 1, 48.3, 16.4));
        coordinator.remember(newFix(GPS_PROVIDER, 100, Float.NaN, 48.3, 16.4));
        coordinator.remember(newFix(GPS_PROVIDER, 100, 1, Double.NaN, 16.4));
        assertEquals(initial, coordinator.selectBestLiveFix(NOW_MS));
    }

    @Test
    public void invalidFirstCandidateIsRejectedByIntervalDispatch() {
        LiveLocationCoordinator coordinator = new LiveLocationCoordinator();
        NavigationLocation invalid = location(GPS_PROVIDER, 1000, 1000, Float.NaN, 48.2, 16.37);
        assertFalse(coordinator.shouldDispatch(invalid, 1000, 60000));
    }

    private static NavigationLocationFix newFix(
            String provider,
            long ageMs,
            float accuracyMeters,
            double lat,
            double lon
    ) {
        return new NavigationLocationFix(provider, NOW_MS - ageMs, accuracyMeters, lat, lon);
    }

    private static NavigationLocation location(
            String provider,
            long wallTimeMs,
            long elapsedRealtimeMs,
            float accuracyMeters,
            double lat,
            double lon
    ) {
        NavigationLocation location = new NavigationLocation(provider);
        location.setTime(wallTimeMs, elapsedRealtimeMs);
        location.setAccuracy(accuracyMeters);
        location.setLatitude(lat);
        location.setLongitude(lon);
        return location;
    }
}
