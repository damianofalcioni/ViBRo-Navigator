package vibro.navigator.nav.session;


import vibro.navigator.nav.location.LiveLocationCoordinator;
import vibro.navigator.nav.location.NavigationLocationController;
import vibro.navigator.nav.location.NavigationLocationMotionModel;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationLocationProviders;
import vibro.navigator.nav.location.NavigationMotionState;
import vibro.navigator.nav.startup.NavigationStartupLocationSelector;
import vibro.navigator.nav.startup.NavigationStartupLocationSeed;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.nav.kalman.LatLonKalmanFilter;

public final class NavigationSessionLocationState {


    private final LatLonKalmanFilter kalman = new LatLonKalmanFilter();
    private final LiveLocationCoordinator liveLocationCoordinator = new LiveLocationCoordinator();
    private final NavigationLocationMotionModel motionModel = new NavigationLocationMotionModel();
    private final NavigationLocationReacquisitionTracker reacquisitionTracker =
            new NavigationLocationReacquisitionTracker();
    private final NavigationGpsBearingTrustPolicy bearingTrustPolicy = new NavigationGpsBearingTrustPolicy();
    private final NavigationLocationDiagnostics diagnostics = new NavigationLocationDiagnostics();

    private int locationUpdateCount;
    private int motionRevision;
    private final NavigationLocationDebugLogger debugLogger = new NavigationLocationDebugLogger();
    private String activeProviders;
    private boolean providerRecoveryPending;

    public void reset() {
        diagnostics.reset();
        kalman.reset();
        motionModel.reset();
        motionRevision++;
        locationUpdateCount = 0;
        debugLogger.reset();
        activeProviders = null;
        providerRecoveryPending = false;
        reacquisitionTracker.reset();
        liveLocationCoordinator.reset();
    }

    void prepareProviderRecovery() {
        liveLocationCoordinator.reset();
        providerRecoveryPending = true;
        reacquisitionTracker.beginTurnRecovery();
    }

    public void onProviderDisabled(@NonNull String provider) {
        liveLocationCoordinator.clearProvider(provider);
    }

    @Nullable
    public NavigationLocation getLastFilteredLocation() {
        return motionModel.getLastFilteredLocation();
    }

    @NonNull
    public Update onRawLocationChanged(@NonNull NavigationLocation rawLocation, long nowMs) {
        return onRawLocationChanged(rawLocation, nowMs, true);
    }

    @NonNull
    public Update onRawLocationChanged(
            @NonNull NavigationLocation rawLocation,
            long nowMs,
            boolean allowStartupFilterReset
    ) {
        return onRawLocationChanged(
                rawLocation,
                nowMs,
                allowStartupFilterReset,
                NavigationLocationController.DEFAULT_UPDATE_INTERVAL_MS
        );
    }

    @NonNull
    public Update onRawLocationChanged(
            @NonNull NavigationLocation rawLocation,
            long nowMs,
            boolean allowStartupFilterReset,
            long expectedUpdateIntervalMs
    ) {
        return onSelectedLocation(rawLocation, selectRawLocation(rawLocation, nowMs), nowMs,
                allowStartupFilterReset, expectedUpdateIntervalMs);
    }

    @NonNull
    public Update onStartupLocationSeed(@NonNull NavigationLocation seed, long nowMs, long expectedUpdateIntervalMs) {
        return onSelectedLocation(seed, NavigationStartupLocationSeed.select(seed, nowMs, locationUpdateCount,
                activeProviders, liveLocationCoordinator), nowMs, true, expectedUpdateIntervalMs);
    }

    @NonNull
    private Update onSelectedLocation(NavigationLocation rawLocation, @Nullable LiveLocationCoordinator.Selection selection,
            long nowMs, boolean allowStartupFilterReset, long expectedUpdateIntervalMs) {
        debugLogger.incoming(rawLocation, nowMs, expectedUpdateIntervalMs, reacquisitionTracker.gapMs(nowMs));
        diagnostics.incoming(rawLocation.getProvider(), nowMs);
        if (selection == null) {
            diagnostics.dropped(false);
            NavigationLocationDebugLogger.droppedNoRecentCandidate(rawLocation, activeProviders);
            return Update.dropped();
        }
        NavigationLocation selected = selection.location;
        String rejectionReason = liveLocationCoordinator.dispatchRejectionReason(selection, nowMs, expectedUpdateIntervalMs);
        if (rejectionReason != null) {
            boolean corrected = kalman.correctDelayedNetworkPosition(rawLocation, nowMs);
            diagnostics.dropped(corrected);
            NavigationLocationDebugLogger.dropped(rawLocation, selected, nowMs, rejectionReason, corrected);
            return Update.dropped(liveLocationCoordinator.matchesRecentDispatchedLocation(rawLocation, nowMs));
        }
        boolean reacquiringAfterLongGap = reacquisitionTracker.isReacquiring(nowMs, expectedUpdateIntervalMs);
        boolean startsNewSegment = providerRecoveryPending || reacquiringAfterLongGap;
        if (startsNewSegment) {
            resetMotionFilter();
            NavigationLocationDebugLogger.reacquiring(selected, reacquisitionTracker.gapMs(nowMs), providerRecoveryPending);
        } else if (NavigationStartupLocationSelector.shouldResetFilter(
                motionModel.getLastFilteredLocation(), selected, nowMs, allowStartupFilterReset)) {
            resetMotionFilter();
            NavigationLocationDebugLogger.resettingStartupFilter(selected);
        }
        NavigationLocation filtered = kalman.update(selected);
        if (filtered == null) {
            diagnostics.dropped(false);
            NavigationLocationDebugLogger.kalmanDropped(selected, kalman.getLastRejectionReason());
            return Update.dropped();
        }

        liveLocationCoordinator.markDispatched(selection, nowMs);
        motionModel.recordLocation(selected, filtered);
        locationUpdateCount++;
        diagnostics.accepted(selected.getProvider());
        reacquisitionTracker.recordAccepted(nowMs);
        boolean verifyRoutePosition = reacquiringAfterLongGap || (providerRecoveryPending
                && !NavigationStartupLocationSelector.isUsableForRouteStart(filtered, nowMs));
        boolean recoveryTurnTiming = reacquisitionTracker.canUseTurnRecovery(filtered, nowMs, reacquiringAfterLongGap);
        providerRecoveryPending = false;
        NavigationLocationDebugLogger.accepted(locationUpdateCount, selected, filtered,
                motionModel.isLikelyStationary(), motionModel.speedMps(filtered), motionModel.needsDepartureChecks());
        debugLogger.motion(motionModel.motionState(), motionModel.motionReason(), nowMs);
        return Update.accepted(selected, filtered, verifyRoutePosition, startsNewSegment, recoveryTurnTiming, motionModel);
    }

    private void resetMotionFilter() {
        kalman.reset();
        motionModel.reset();
        motionRevision++;
    }

    private LiveLocationCoordinator.Selection selectRawLocation(NavigationLocation location, long nowMs) {
        if (!NavigationLocationProviders.isActive(activeProviders, location.getProvider())) {
            return null;
        }
        liveLocationCoordinator.remember(location);
        return liveLocationCoordinator.selectBestLiveSelection(nowMs);
    }

    public boolean isLikelyStationary() {
        return motionModel.isLikelyStationary();
    }

    public boolean isLikelyStationary(long nowMs) {
        return motionModel.motionState(nowMs) == NavigationMotionState.STATIONARY;
    }

    boolean needsDepartureChecks() {
        return motionModel.needsDepartureChecks();
    }

    public boolean isMotionKnown(long nowMs) {
        return motionModel.motionState(nowMs).isKnown();
    }

    public NavigationMotionState motionState(long nowMs) {
        return motionModel.motionState(nowMs);
    }

    public void setActiveProviders(@NonNull String providers) {
        activeProviders = providers;
        NavigationLocationProviders.clearInactiveCandidates(providers, liveLocationCoordinator);
    }

    int motionRevision() {
        return motionRevision;
    }

    public float speedMps(@NonNull NavigationLocation location) {
        return motionModel.speedMps(location);
    }

    public float displaySpeedMps(@NonNull NavigationLocation location) {
        return motionModel.displaySpeedMps(location);
    }

    @Nullable
    public HeadingEstimate preferredLocationHeading(@NonNull NavigationLocation location, boolean likelyStationary) {
        if (likelyStationary) {
            return null;
        }
        Double gpsBearingDegrees = bearingTrustPolicy.trustedDisplayBearingDegrees(location, speedMps(location));
        if (gpsBearingDegrees != null) {
            return new HeadingEstimate(gpsBearingDegrees, bearingTrustPolicy.currentBearingAccuracyDegrees(location));
        }
        NavigationLocationMotionModel.Course course = motionModel.displayMovementCourse(location);
        return course == null || course.accuracyDegrees > 25f
                ? null
                : new HeadingEstimate(course.headingDegrees, course.accuracyDegrees);
    }

    @Nullable
    HeadingEstimate routeDisagreementHeading(@NonNull NavigationLocation location) {
        HeadingEstimate preferred = preferredLocationHeading(location, false);
        if (preferred != null && preferred.headingAccuracyDegrees != null) {
            return preferred;
        }
        Double bearing = bearingTrustPolicy.displayDisagreementBearingDegrees(location, speedMps(location));
        return bearing == null ? null
                : new HeadingEstimate(bearing, bearingTrustPolicy.currentBearingAccuracyDegrees(location));
    }

    @Nullable
    public Double trustedActualBearingDegreesForReroute(@NonNull NavigationLocation location) {
        Double gpsBearingDegrees = bearingTrustPolicy.trustedBearingDegrees(location, speedMps(location));
        if (gpsBearingDegrees != null) {
            return gpsBearingDegrees;
        }
        return motionModel.movementBearingDegrees(location);
    }

    public float accuracyMeters(@NonNull NavigationLocation location) {
        return location.hasAccuracy() ? location.getAccuracy() : Float.MAX_VALUE;
    }

    public static final class Update {
        private final boolean dropped;
        private final boolean acceptedDuplicate;
        private final boolean verifyRoutePosition;
        private final boolean startsNewSegment;
        private final boolean recoveryTurnTiming;
        private final float corroboratedPositionSpeedMps;
        @Nullable
        private final NavigationLocation filteredLocation;
        @Nullable private final NavigationLocation selectedLocation;

        private Update(boolean dropped, boolean acceptedDuplicate, boolean verifyRoutePosition, boolean startsNewSegment,
                boolean recoveryTurnTiming, @Nullable NavigationLocation selectedLocation,
                @Nullable NavigationLocation filteredLocation, float corroboratedPositionSpeedMps) {
            this.dropped = dropped;
            this.acceptedDuplicate = acceptedDuplicate;
            this.verifyRoutePosition = verifyRoutePosition;
            this.startsNewSegment = startsNewSegment;
            this.recoveryTurnTiming = recoveryTurnTiming;
            this.filteredLocation = filteredLocation;
            this.selectedLocation = selectedLocation;
            this.corroboratedPositionSpeedMps = corroboratedPositionSpeedMps;
        }

        @NonNull
        public static Update dropped() {
            return dropped(false);
        }

        @NonNull
        private static Update dropped(boolean acceptedDuplicate) {
            return new Update(true, acceptedDuplicate, false, false, false, null, null, Float.NaN);
        }

        @NonNull
        private static Update accepted(NavigationLocation selectedLocation, NavigationLocation filteredLocation,
                boolean verifyRoutePosition, boolean startsNewSegment, boolean recoveryTurnTiming,
                NavigationLocationMotionModel motionModel) {
            float positionSpeedMps = filteredLocation.hasSpeed() ? Float.NaN
                    : motionModel.corroboratedPositionSpeedMps(filteredLocation);
            return new Update(false, false, verifyRoutePosition, startsNewSegment, recoveryTurnTiming,
                    selectedLocation, filteredLocation, positionSpeedMps);
        }

        @Nullable NavigationLocation freshSelectedLocation(long nowMs) {
            return selectedLocation != null && NavigationMotionState.isFresh(selectedLocation.getElapsedRealtimeOrTimeMs(), nowMs)
                    ? selectedLocation : null;
        }

        float corroboratedPositionSpeedMps() { return corroboratedPositionSpeedMps; }

        boolean startsNewSegment() {
            return startsNewSegment;
        }

        public boolean isDropped() {
            return dropped;
        }

        boolean isAcceptedDuplicate() {
            return acceptedDuplicate;
        }

        boolean shouldVerifyRoutePosition() {
            return verifyRoutePosition;
        }

        boolean shouldUseRecoveryTurnTiming() {
            return recoveryTurnTiming;
        }

        @NonNull
        public NavigationLocation getFilteredLocation() {
            if (filteredLocation == null) {
                throw new IllegalStateException("Filtered NavigationLocation is unavailable for a dropped update");
            }
            return filteredLocation;
        }
    }

    public static final class HeadingEstimate {
        final double headingDegrees;
        @Nullable
        final Float headingAccuracyDegrees;

        private HeadingEstimate(double headingDegrees, @Nullable Float headingAccuracyDegrees) {
            this.headingDegrees = headingDegrees;
            this.headingAccuracyDegrees = headingAccuracyDegrees;
        }
    }

}
