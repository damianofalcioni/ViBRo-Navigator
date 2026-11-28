package vibro.navigator.auto;

import android.text.SpannableStringBuilder;

import androidx.annotation.Nullable;
import androidx.car.app.model.DateTimeWithZone;
import androidx.car.app.navigation.model.MessageInfo;
import androidx.car.app.navigation.model.NavigationTemplate;
import androidx.car.app.navigation.model.RoutingInfo;
import androidx.car.app.navigation.model.Step;
import androidx.car.app.navigation.model.TravelEstimate;

import java.util.TimeZone;

import vibro.navigator.R;
import vibro.navigator.nav.directions.VoiceHintMapper;
import vibro.navigator.nav.format.NavigationMeasurementFormatter;
import vibro.navigator.nav.format.NavigationTextFormatter;
import vibro.navigator.nav.format.NavigationTextResources;
import vibro.navigator.nav.model.NavGuidanceStatus;
import vibro.navigator.nav.model.NavManeuver;
import vibro.navigator.nav.model.NavPauseStatus.LocationAvailability;
import vibro.navigator.nav.model.NavProgressStatus;
import vibro.navigator.nav.model.NavState;
import vibro.navigator.nav.model.NavTravelEstimate;

final class ViBRoCarGuidance {
    private static final String STOP_METRIC_SEPARATOR = "\u2009·\u2009";

    private record StopProgress(String full, String compact) { }

    private ViBRoCarGuidance() { }

    static void apply(NavigationTemplate.Builder builder, NavState state, NavigationTextResources resources,
            long observationTimeMs, ViBRoCarManeuvers.Icons icons) {
        NavGuidanceStatus guidance = state.routeStatus.guidance;
        NavProgressStatus progress = state.routeStatus.progress;
        if (state.pauseStatus.locationAvailability != LocationAvailability.AVAILABLE) {
            builder.setNavigationInfo(messageInfo(guidance, progress.displayStatusBlock(), false));
            return;
        }
        if (state.pauseStatus.paused || hasArrived(progress.travelEstimate)) {
            builder.setNavigationInfo(messageInfo(guidance, progress.detailBlock, false));
            return;
        }

        TravelEstimate estimate = travelEstimate(progress.travelEstimate, resources.isImperialUnitsEnabled(),
                observationTimeMs);
        String detail = detail(progress, estimate, resources);
        StopProgress stop = stopProgress(progress, resources, observationTimeMs);
        String fullDetail = appendDetail(detail, stop.full());
        if (!guidance.maneuvers.isEmpty()) {
            builder.setNavigationInfo(routingInfo(guidance, fullDetail, appendDetail(detail, stop.compact()),
                    resources, icons));
        } else {
            builder.setNavigationInfo(messageInfo(guidance, fullDetail, true));
        }
        if (estimate != null) {
            builder.setDestinationTravelEstimate(estimate);
        }
    }

    private static boolean hasArrived(@Nullable NavTravelEstimate destination) {
        return destination != null && destination.destinationReached;
    }

    private static MessageInfo messageInfo(NavGuidanceStatus guidance, String detail, boolean showFollowing) {
        String title = ViBRoCarManeuvers.cue(guidance.nextLine, guidance.nextUncertain);
        String text = detail;
        if (showFollowing && !guidance.afterNextLine.isEmpty()) {
            text += "\n" + ViBRoCarManeuvers.cue(guidance.afterNextLine, guidance.afterNextUncertain);
        }
        return new MessageInfo.Builder(title).setText(text).build();
    }

    private static RoutingInfo routingInfo(NavGuidanceStatus guidance, String detail, String compactDetail,
            NavigationTextResources resources, ViBRoCarManeuvers.Icons icons) {
        NavManeuver next = guidance.maneuvers.get(0);
        String instruction = ViBRoCarManeuvers.cue(next.instruction, guidance.nextUncertain);
        var cue = new SpannableStringBuilder(instruction);
        ViBRoCarManeuvers.appendDuration(cue, next.timeSeconds, resources);
        var compactCue = new SpannableStringBuilder(cue);
        if (!detail.isEmpty()) {
            cue.append('\n').append(detail);
        }
        if (!compactDetail.isEmpty()) {
            compactCue.append('\n').append(compactDetail);
        }
        RoutingInfo.Builder routing = new RoutingInfo.Builder()
                .setCurrentStep(ViBRoCarManeuvers.step(next, ViBRoCarCueText.withVariants(cue,
                                compactCue, appendDetail(instruction, compactDetail)), icons),
                        ViBRoCarManeuvers.distance(next.distanceMeters, resources.isImperialUnitsEnabled()));
        Step following = ViBRoCarFollowingStep.from(guidance, resources, icons);
        if (following != null) {
            routing.setNextStep(following);
        }
        return routing.build();
    }

    private static String detail(NavProgressStatus progress, @Nullable TravelEstimate estimate,
            NavigationTextResources resources) {
        NavTravelEstimate destination = progress.travelEstimate;
        if (estimate != null || destination == null || !Double.isFinite(destination.distanceMeters)) {
            return progress.detailBlock;
        }
        // The host's TravelEstimate requires an arrival timestamp. Display distance in the
        // guidance card while there is no trustworthy time to supply.
        String distance = resources.getString(R.string.nav_destination_label) + " "
                + NavigationMeasurementFormatter.formatDistance(resources, destination.distanceMeters);
        return appendDetail(progress.detailBlock, distance);
    }

    private static StopProgress stopProgress(NavProgressStatus progress, NavigationTextResources resources,
            long nowMs) {
        var stop = progress.nextStop;
        if (stop == null) { return new StopProgress(progress.stopProgressBlock, progress.stopProgressBlock); }
        Double seconds = stop.timeSeconds();
        String distance = NavigationMeasurementFormatter.formatDistance(resources, stop.distanceMeters());
        String symbol = VoiceHintMapper.INTERMEDIATE_STOP_SYMBOL + " ";
        if (seconds == null || !Double.isFinite(seconds)) {
            return new StopProgress(symbol + distance, symbol + distance);
        }
        String arrival = NavigationTextFormatter.formatEta(nowMs + (long) (seconds * 1000));
        String duration = NavigationTextFormatter.formatTimeSeconds(resources, seconds);
        String compact = symbol + arrival + STOP_METRIC_SEPARATOR + distance;
        return new StopProgress(compact + STOP_METRIC_SEPARATOR + duration, compact);
    }

    private static String appendDetail(String text, String detail) {
        if (detail.isEmpty()) { return text; }
        return text.isEmpty() ? detail : text + "\n" + detail;
    }

    @Nullable
    private static TravelEstimate travelEstimate(@Nullable NavTravelEstimate value, boolean imperial,
            long observationTimeMs) {
        if (value == null || !Double.isFinite(value.timeSeconds) || value.timeSeconds < 0) {
            return null;
        }
        long seconds = (long) Math.ceil(value.timeSeconds);
        return new TravelEstimate.Builder(ViBRoCarManeuvers.distance(value.distanceMeters, imperial),
                DateTimeWithZone.create(observationTimeMs + seconds * 1_000L, TimeZone.getDefault()))
                .setRemainingTimeSeconds(seconds).build();
    }
}
