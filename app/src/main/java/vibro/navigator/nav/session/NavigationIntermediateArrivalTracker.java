package vibro.navigator.nav.session;

import vibro.navigator.nav.location.NavigationLocation;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import vibro.navigator.geo.LatLon;
import vibro.navigator.geo.GeoMath;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.guidance.NavigationArrivalConfirmation;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.NavigationRouteArrivalApproach;
import vibro.navigator.nav.route.NavigationRouteGeometryState;
import vibro.navigator.nav.simulation.NavigationSimulationBarrier;

final class NavigationIntermediateArrivalTracker {
    private static final double TRACK_INDEX_TOLERANCE_METERS = 1.0;

    @NonNull
    private final List<IntermediateDestination> destinations = new ArrayList<>();
    private int nextDestinationIndex;
    private boolean routeApplied;
    private final NavigationArrivalConfirmation arrivalConfirmation = new NavigationArrivalConfirmation();
    private final NavigationRouteArrivalApproach approach = new NavigationRouteArrivalApproach();

    void reset() {
        destinations.clear();
        nextDestinationIndex = 0;
        routeApplied = false;
        resetEvidence();
    }

    void clearArrivalEvidence() {
        arrivalConfirmation.reset();
        approach.interrupt();
    }

    private void resetEvidence() {
        arrivalConfirmation.reset();
        approach.reset();
    }

    void onRouteApplied(
            @NonNull List<LatLon> stops,
            @NonNull GeoJsonRoute route,
            @NonNull PolylineIndex polylineIndex
    ) {
        destinations.clear();
        resetEvidence();
        List<Double> stopDistances = polylineIndex.matchStopDistancesInOrder(stops);
        for (int i = 0; i < stopDistances.size(); i++) {
            double alongTrackMeters = stopDistances.get(i);
            destinations.add(new IntermediateDestination(
                    stops.get(i),
                    trackIndexAtOrAfter(polylineIndex, route.track.size(),
                            alongTrackMeters - TRACK_INDEX_TOLERANCE_METERS),
                    Math.max(0, trackIndexAtOrAfter(polylineIndex, route.track.size(), alongTrackMeters) - 1),
                    alongTrackMeters
            ));
        }
        nextDestinationIndex = 0;
        routeApplied = true;
    }

    @Nullable
    ReachedStop reachedOnRoad(NavigationLocation location, float accuracy, long nowMs, NavigationRouteGeometryState geometry,
            PolylineIndex.Match nearest, PolylineIndex.Match roadMatch, int minimumSegment, @Nullable Double course) {
        if (!hasRemainingDestinations()) {
            return null;
        }
        var stop = destinations.get(nextDestinationIndex);
        var target = new NavigationRouteArrivalApproach.Target(stop.location, stop.simulationBarrier.alongTrackMeters,
                minimumSegment, stop.lastApproachSegmentIndex);
        var match = approach.arrivalMatch(geometry.polylineIndex(), geometry.matchContinuity(), location, nearest,
                roadMatch, accuracy, nowMs, target, course);
        var reached = confirmOnApproach(location, accuracy, nowMs, target, match);
        return reached == null ? null : new ReachedStop(reached, match);
    }

    @Nullable
    Integer reachedAtRoadBoundary(NavigationLocation location, float accuracy, long nowMs, @Nullable PolylineIndex.Match match) {
        if (!hasRemainingDestinations()) {
            return null;
        }
        var stop = destinations.get(nextDestinationIndex);
        var target = new NavigationRouteArrivalApproach.Target(stop.location, stop.simulationBarrier.alongTrackMeters,
                0, Integer.MAX_VALUE);
        return confirmOnApproach(location, accuracy, nowMs, target, match);
    }

    @Nullable
    private Integer confirmOnApproach(NavigationLocation location, float accuracy, long nowMs,
            NavigationRouteArrivalApproach.Target target, @Nullable PolylineIndex.Match match) {
        if (!target.contains(match, accuracy)) {
            arrivalConfirmation.reset();
            return null;
        }
        return reachedDirectTarget(location, accuracy, nowMs);
    }

    @Nullable
    Integer reachedDirectTarget(@NonNull NavigationLocation currentLocation, float accuracyMeters, long nowMs) {
        if (!hasRemainingDestinations()) {
            return null;
        }
        IntermediateDestination destination = destinations.get(nextDestinationIndex);
        return arrivalConfirmation.observe(currentLocation, accuracyMeters, destination.location, nowMs)
                ? consume(destination) : null;
    }

    @Nullable
    NavigationSimulationBarrier nextSimulationBarrier() {
        return hasRemainingDestinations() ? destinations.get(nextDestinationIndex).simulationBarrier : null;
    }

    int completedCount() {
        return nextDestinationIndex;
    }

    boolean hasRemainingDestinations() {
        return nextDestinationIndex < destinations.size();
    }

    int lastEligibleRoadSegment(int finalSegmentIndex) {
        return hasRemainingDestinations()
                ? destinations.get(nextDestinationIndex).lastApproachSegmentIndex : finalSegmentIndex;
    }

    boolean verifyBeelineTarget(NavigationLocation location, float accuracy, LatLon target, long nowMs) {
        return !isCurrentTarget(target) || arrivalConfirmation.observe(location, accuracy,
                destinations.get(nextDestinationIndex).location, nowMs);
    }

    boolean isCurrentTarget(LatLon target) {
        if (nextDestinationIndex >= destinations.size()) {
            return false;
        }
        LatLon stop = destinations.get(nextDestinationIndex).location;
        return GeoMath.distanceMeters(stop.lat, stop.lon, target.lat, target.lon) <= 1;
    }

    @Nullable
    Integer skipCurrentAtTrackIndex(int trackIndex) {
        if (nextDestinationIndex >= destinations.size()) {
            return null;
        }
        IntermediateDestination destination = destinations.get(nextDestinationIndex);
        if (destination.trackIndex != trackIndex) {
            return null;
        }
        return consume(destination);
    }

    private int consume(IntermediateDestination destination) {
        nextDestinationIndex++;
        resetEvidence();
        return destination.trackIndex;
    }

    @NonNull
    List<LatLon> remainingStops(@NonNull List<LatLon> fallbackStops) {
        if (!routeApplied) {
            return new ArrayList<>(fallbackStops);
        }
        List<LatLon> remaining = new ArrayList<>();
        for (int i = nextDestinationIndex; i < destinations.size(); i++) {
            remaining.add(destinations.get(i).location);
        }
        return remaining;
    }

    private static int trackIndexAtOrAfter(
            @NonNull PolylineIndex polylineIndex,
            int trackSize,
            double alongTrackMeters
    ) {
        int lastTrackIndex = Math.max(0, trackSize - 1);
        for (int i = 0; i <= lastTrackIndex; i++) {
            if (polylineIndex.distanceAtPointIndex(i) >= alongTrackMeters) {
                return i;
            }
        }
        return lastTrackIndex;
    }

    record ReachedStop(int trackIndex, PolylineIndex.Match match) { }

    private static final class IntermediateDestination {
        @NonNull
        final LatLon location;
        final int trackIndex;
        final int lastApproachSegmentIndex;
        final NavigationSimulationBarrier simulationBarrier;

        IntermediateDestination(@NonNull LatLon location, int trackIndex, int lastApproachSegmentIndex,
                double alongTrackMeters) {
            this.location = location;
            this.trackIndex = trackIndex;
            this.lastApproachSegmentIndex = lastApproachSegmentIndex;
            simulationBarrier = new NavigationSimulationBarrier(location, alongTrackMeters);
        }
    }
}
