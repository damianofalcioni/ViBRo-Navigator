package vibro.navigator.nav.presentation;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.R;
import vibro.navigator.nav.compass.NavCompassGpsStatusLineFactory;
import vibro.navigator.nav.format.NavigationMeasurementFormatter;
import vibro.navigator.nav.format.NavigationTextResources;
import vibro.navigator.nav.location.NavigationGpsTelemetryFormatter;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.model.NavGpsStatus;
import vibro.navigator.nav.model.NavGuidanceStatus;
import vibro.navigator.nav.model.NavGpsTelemetry;
import vibro.navigator.nav.model.NavPauseStatus;
import vibro.navigator.nav.model.NavRouteStatus;
import vibro.navigator.nav.model.NavState;
import vibro.navigator.nav.model.NavManeuver;
import vibro.navigator.nav.model.NavProgressStatus;
import vibro.navigator.nav.model.NavStopEstimate;

public final class NavStateResourceComposer {
    private NavStateResourceComposer() {
    }

    @NonNull
    static NavState withTravelEstimate(@NonNull NavState state, @NonNull NavStateBuildInput input,
            @Nullable NavStopEstimate nextStop) {
        NavProgressStatus progress = state.routeStatus.progress;
        return new NavState(state.routeStatus.withProgress(new NavProgressStatus(progress.destinationLine,
                progress.stopProgressBlock, progress.detailBlock, NavTravelEstimateFactory.from(input), nextStop)),
                state.gpsStatus, state.pauseStatus, state.tripStatus);
    }

    @NonNull
    public static NavState withDirectGuidance(@NonNull NavState state, @NonNull String line,
            @NonNull NavManeuver approach) {
        return new NavState(state.routeStatus.withGuidance(state.routeStatus.guidance.withDirectGuidance(line, approach)),
                state.gpsStatus, state.pauseStatus, state.tripStatus);
    }

    @NonNull
    public static NavState waiting(@NonNull NavigationTextResources textResources) {
        String noRoute = textResources.getString(R.string.nav_no_route);
        NavGpsTelemetry gpsTelemetry = defaultGpsTelemetry(textResources);
        return NavStateComposer.create(
                noRoute,
                "",
                "",
                "",
                gpsTelemetry.compactLine,
                NavState.NO_DEADLINE,
                noRoute,
                null,
                false,
                gpsTelemetry
        );
    }

    @NonNull
    public static NavState waitingForLocation(@NonNull NavigationTextResources textResources) {
        return waitingForLocation(textResources, NavState.NO_DEADLINE);
    }

    @NonNull
    public static NavState waitingForLocation(
            @NonNull NavigationTextResources textResources,
            long nextEvaluationDeadlineElapsedMs
    ) {
        NavGpsTelemetry gpsTelemetry = defaultGpsTelemetry(textResources);
        return NavStateComposer.create(
                textResources.getString(R.string.nav_waiting_for_location_title),
                "",
                "",
                "",
                gpsTelemetry.compactLine,
                nextEvaluationDeadlineElapsedMs,
                textResources.getString(R.string.nav_waiting_for_location_body),
                null,
                false,
                gpsTelemetry
        );
    }

    @NonNull
    public static NavState calculatingRoute(@NonNull NavigationTextResources textResources) {
        return calculatingRoute(textResources, NavState.NO_DEADLINE);
    }

    @NonNull
    public static NavState calculatingRoute(
            @NonNull NavigationTextResources textResources,
            long nextEvaluationDeadlineElapsedMs
    ) {
        NavGpsTelemetry gpsTelemetry = defaultGpsTelemetry(textResources);
        return NavStateComposer.create(
                textResources.getString(R.string.nav_calculating_route_title),
                "",
                "",
                "",
                gpsTelemetry.compactLine,
                nextEvaluationDeadlineElapsedMs,
                textResources.getString(R.string.nav_calculating_route_body),
                null,
                false,
                gpsTelemetry
        );
    }

    @NonNull
    public static NavState routeUnavailable(@NonNull NavigationTextResources textResources, @NonNull String detail) {
        return routeUnavailable(textResources, detail, NavState.NO_DEADLINE);
    }

    @NonNull
    public static NavState routeUnavailable(
            @NonNull NavigationTextResources textResources,
            @NonNull String detail,
            long nextEvaluationDeadlineElapsedMs
    ) {
        NavGpsTelemetry gpsTelemetry = defaultGpsTelemetry(textResources);
        return NavStateComposer.create(
                textResources.getString(R.string.nav_route_unavailable_title),
                "",
                "",
                "",
                gpsTelemetry.compactLine,
                nextEvaluationDeadlineElapsedMs,
                textResources.getString(R.string.format_nav_route_unavailable_body, detail),
                null,
                false,
                gpsTelemetry
        );
    }

    @NonNull
    public static NavState withPauseState(
            @NonNull NavigationTextResources textResources,
            @NonNull NavState base,
            boolean paused
    ) {
        String detail = base.routeStatus.progress.detailBlock;
        if (paused) {
            String pauseNotice = textResources.getString(R.string.nav_paused_notice);
            detail = detail.isEmpty() ? pauseNotice : pauseNotice + "\n" + detail;
        }
        return new NavState(
                base.routeStatus.withProgress(base.routeStatus.progress.withDetailBlock(detail)),
                base.gpsStatus,
                new NavPauseStatus(paused),
                base.tripStatus
        );
    }

    @NonNull
    public static NavState withLocationStatus(@NonNull NavigationTextResources resources, @NonNull NavState base,
            @NonNull NavPauseStatus.LocationAvailability availability) {
        if (availability == NavPauseStatus.LocationAvailability.AVAILABLE) {
            return base;
        }
        boolean disabled = availability == NavPauseStatus.LocationAvailability.DISABLED;
        boolean paused = base.pauseStatus.paused;
        String title = resources.getString(disabled ? R.string.nav_paused_location_off
                : paused ? R.string.nav_paused_waiting_for_location : R.string.nav_waiting_for_location_title);
        var currentRoute = base.routeStatus;
        var compass = currentRoute.compassState;
        var route = new NavRouteStatus(new NavGuidanceStatus(title, ""),
                locationStatusProgress(resources, currentRoute.progress, paused, disabled),
                compass == null || compass.orientationCue == null ? compass : compass.withoutOrientationCue(),
                currentRoute.speedLimit, currentRoute.blockedRoadActionAvailable);
        var telemetry = NavigationGpsTelemetryFormatter.withoutLiveSpeed(resources, base.gpsStatus.telemetry);
        var gps = new NavGpsStatus(telemetry.compactLine, base.gpsStatus.nextEvaluationDeadlineElapsedMs, telemetry);
        return new NavState(route, gps, new NavPauseStatus(paused, availability), base.tripStatus);
    }

    private static NavProgressStatus locationStatusProgress(NavigationTextResources resources,
            NavProgressStatus progress, boolean paused, boolean disabled) {
        String detail = paused ? "" : progress.detailBlock;
        if (disabled) {
            detail = resources.getString(R.string.nav_turn_on_location_to_resume);
        }
        var destination = progress.travelEstimate;
        String destinationLine = destination == null ? "" : distanceLine(resources,
                resources.getString(R.string.nav_destination_label), destination.distanceMeters);
        var stop = progress.nextStop;
        String stopLine = stop == null ? "" : distanceLine(resources, stop.label(), stop.distanceMeters());
        return new NavProgressStatus(destinationLine, stopLine, detail);
    }

    private static String distanceLine(NavigationTextResources resources, String label, double distanceMeters) {
        return Double.isFinite(distanceMeters)
                ? label + " " + NavigationMeasurementFormatter.formatDistance(resources, distanceMeters) : label;
    }

    @NonNull
    public static String buildGpsStatusLine(
            float speedMps,
            @Nullable NavigationLocation currentLocation,
            float accuracyMeters,
            @Nullable Integer fixedSatelliteCount,
            @Nullable Integer acquiredFixCount,
            @NonNull NavigationTextResources textResources
    ) {
        return NavCompassGpsStatusLineFactory.build(
                speedMps,
                currentLocation,
                accuracyMeters,
                fixedSatelliteCount,
                acquiredFixCount,
                textResources
        );
    }

    @NonNull
    public static NavGpsStatus buildGpsStatus(
            float speedMps,
            @Nullable NavigationLocation currentLocation,
            float accuracyMeters,
            @Nullable Integer fixedSatelliteCount,
            @Nullable Integer acquiredFixCount,
            long nextEvaluationDeadlineElapsedMs,
            @NonNull NavigationTextResources textResources
    ) {
        NavGpsTelemetry telemetry = NavigationGpsTelemetryFormatter.format(
                textResources,
                speedMps,
                currentLocation,
                accuracyMeters,
                fixedSatelliteCount,
                acquiredFixCount
        );
        return new NavGpsStatus(telemetry.compactLine, nextEvaluationDeadlineElapsedMs, telemetry);
    }

    @NonNull
    private static NavGpsTelemetry defaultGpsTelemetry(@NonNull NavigationTextResources textResources) {
        return NavigationGpsTelemetryFormatter.format(textResources, Float.NaN, null, Float.NaN, null, null);
    }
}
