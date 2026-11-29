package vibro.navigator.nav.session;

import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.nav.format.NavigationTextResources;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.routing.NavigationRouteRequestSnapshot;

final class NavigationRouteResultInput {
    @NonNull
    public final NavigationTextResources textResources;
    @NonNull
    public final NavigationRouteRequestSnapshot snapshot;
    @NonNull
    public final GeoJsonRoute route;
    @Nullable
    public final NavigationLocation lastFiltered;
    public final float speedMps;
    public final boolean likelyStationary;
    public final long beganAt;
    public final long appliedAtElapsedMs;
    public final boolean singleInstructionMode;
    public final boolean paused;

    NavigationRouteResultInput(
            @NonNull NavigationTextResources textResources,
            @NonNull NavigationRouteRequestSnapshot snapshot,
            @NonNull GeoJsonRoute route,
            @Nullable NavigationLocation lastFiltered,
            float speedMps,
            boolean likelyStationary,
            long beganAt,
            long appliedAtElapsedMs,
            boolean singleInstructionMode,
            boolean paused
    ) {
        this.textResources = textResources;
        this.snapshot = snapshot;
        this.route = route;
        this.lastFiltered = lastFiltered;
        this.speedMps = speedMps;
        this.likelyStationary = likelyStationary;
        this.beganAt = beganAt;
        this.appliedAtElapsedMs = appliedAtElapsedMs;
        this.singleInstructionMode = singleInstructionMode;
        this.paused = paused;
    }

    boolean hasFreshLocation() {
        return lastFiltered != null && NavigationMotionState.isFresh(
                lastFiltered.getElapsedRealtimeOrTimeMs(), appliedAtElapsedMs);
    }
}
