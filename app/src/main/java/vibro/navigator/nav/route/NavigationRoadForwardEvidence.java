package vibro.navigator.nav.route;

import androidx.annotation.Nullable;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.guidance.NavigationArrivalConfirmation;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;
import vibro.navigator.nav.route.NavigationRouteMatchContinuity.ProgressWindow;
import vibro.navigator.nav.route.NavigationRouteMatchContinuity.SegmentBounds;

/** Uses the selected fix stream to recognize forward travel that the position filter cuts across. */
final class NavigationRoadForwardEvidence {
    private static final double TRAVEL_SLACK_METERS = 5.0;
    private static final double MIN_POSITION_ADVANTAGE_METERS = 3.0;
    private static final double MAX_FILTERED_MATCH_METERS = 12.0;
    private static final double MAX_NATIVE_BEARING_UNCERTAINTY_DEGREES = 25.0;
    private static final long RECENT_TURN_MS = 5_000L;
    private static final double MIN_FORWARD_PROGRESS_METERS = 1.0;
    @Nullable private NavigationLocation previousFix;
    @Nullable private PolylineIndex.Match previousMatch;
    private long turnedAtMs = -1;
    @Nullable private PolylineIndex.Match connectedOutgoing;

    void reset() {
        previousFix = null;
        previousMatch = null;
        turnedAtMs = -1;
        connectedOutgoing = null;
    }

    PolylineIndex.Match resolve(PolylineIndex index, NavigationLocation filtered, @Nullable NavigationLocation raw,
            PolylineIndex.Match road, SegmentBounds bounds, float accuracy) {
        connectedOutgoing = null;
        if (raw == null || !NavigationArrivalConfirmation.hasUsableAccuracy(raw, accuracy)) {
            reset();
            return road;
        }
        var position = new LatLon(raw.getLatitude(), raw.getLongitude());
        var rawRoad = index.findBestMatchInRange(position, road.segmentIndex, road.segmentIndex);
        // A measured chord understates travel around tightly spaced bends. Allow a bounded amount
        // for independent position uncertainty; the candidate still has to fit the selected fix.
        double slack = TRAVEL_SLACK_METERS + Math.min(MIN_POSITION_ADVANTAGE_METERS, raw.getAccuracy() / 2.0);
        var reach = ProgressWindow.between(previousFix, previousMatch, raw, slack,
                NavigationMotionState.MAX_EVIDENCE_AGE_MS, 0.0);
        var forward = reach == null ? rawRoad : followReachableRoad(index, position, bounds, reach);
        var resolved = reach != null && supportsForwardLeg(raw, forward, rawRoad, reach.anchor())
                ? projectFiltered(index, filtered, road, forward, reach.anchor()) : road;
        rememberTurn(raw, reach, forward, resolved);
        remember(raw, forward != null ? forward : rawRoad);
        return resolved;
    }

    boolean supportsForwardThroughTurn(NavigationLocation fix) {
        // Do not excuse a credible native course that contradicts the actual outgoing road.
        return connectedOutgoing != null && (!hasReliableNativeCourse(fix)
                || GeoMath.angularDiffDegrees(fix.getBearing(), connectedOutgoing.segmentBearingDegrees) <= 30.0);
    }

    private void rememberTurn(NavigationLocation raw, @Nullable ProgressWindow reach,
            @Nullable PolylineIndex.Match forward, PolylineIndex.Match resolved) {
        if (reach == null || forward == null) {
            turnedAtMs = -1;
            return;
        }
        var anchor = reach.anchor();
        double progress = forward.alongTrackMeters - anchor.alongTrackMeters;
        if (!(progress >= MIN_FORWARD_PROGRESS_METERS)) {
            return;
        }
        long measuredMs = raw.getElapsedRealtimeOrTimeMs();
        if (crossedABend(anchor, forward)) {
            turnedAtMs = measuredMs;
        }
        if (isRecentTurn(measuredMs) && forward.segmentIndex == resolved.segmentIndex) {
            connectedOutgoing = resolved;
        }
    }

    private boolean isRecentTurn(long measuredMs) {
        return turnedAtMs >= 0 && measuredMs - turnedAtMs <= RECENT_TURN_MS;
    }

    private static boolean crossedABend(PolylineIndex.Match anchor, PolylineIndex.Match forward) {
        return forward.segmentIndex > anchor.segmentIndex && !NavigationRouteBearingAmbiguity.headingMatches(
                forward.segmentBearingDegrees, anchor.segmentBearingDegrees);
    }

    private static PolylineIndex.Match projectFiltered(PolylineIndex index, NavigationLocation filtered,
            PolylineIndex.Match road, PolylineIndex.Match forward, PolylineIndex.Match anchor) {
        double slack = continuesForwardLeg(forward, anchor) ? 2 * MIN_POSITION_ADVANTAGE_METERS
                : MIN_POSITION_ADVANTAGE_METERS;
        var filteredPosition = new LatLon(filtered.getLatitude(), filtered.getLongitude());
        var alternative = index.findBestMatchInRange(filteredPosition, forward.segmentIndex, forward.segmentIndex);
        return alternative != null && alternative.alongTrackMeters > road.alongTrackMeters
                && alternative.distanceToTrackMeters <= Math.min(MAX_FILTERED_MATCH_METERS,
                        road.distanceToTrackMeters + slack) ? alternative : road;
    }

    @Nullable
    private static PolylineIndex.Match followReachableRoad(PolylineIndex index, LatLon position,
            SegmentBounds bounds, ProgressWindow reach) {
        return reach.closestReachableMatch(index, position, bounds, TRAVEL_SLACK_METERS);
    }

    private void remember(NavigationLocation fix, @Nullable PolylineIndex.Match match) {
        if (match == null || match.distanceToTrackMeters > TRAVEL_SLACK_METERS) {
            reset();
        } else {
            previousFix = new NavigationLocation(fix);
            previousMatch = match;
        }
    }

    private static boolean continuesForwardLeg(PolylineIndex.Match forward, PolylineIndex.Match anchor) {
        return forward.segmentIndex == anchor.segmentIndex
                && forward.alongTrackMeters - anchor.alongTrackMeters >= MIN_FORWARD_PROGRESS_METERS;
    }

    private static boolean supportsForwardLeg(NavigationLocation raw, @Nullable PolylineIndex.Match forward,
            @Nullable PolylineIndex.Match rawRoad, PolylineIndex.Match anchor) {
        return forward != null && rawRoad != null && forward.segmentIndex > rawRoad.segmentIndex
                && forward.alongTrackMeters >= anchor.alongTrackMeters - TRAVEL_SLACK_METERS
                && forward.distanceToTrackMeters <= TRAVEL_SLACK_METERS
                && rawRoad.distanceToTrackMeters - forward.distanceToTrackMeters >= MIN_POSITION_ADVANTAGE_METERS / 2.0
                && (!hasReliableNativeCourse(raw)
                        || NavigationRouteBearingAmbiguity.headingMatches(raw.getBearing(), forward.segmentBearingDegrees));
    }

    private static boolean hasReliableNativeCourse(NavigationLocation fix) {
        float uncertainty = fix.getBearingAccuracyDegrees();
        return fix.hasBearing() && fix.hasBearingAccuracy() && uncertainty >= 0f
                && uncertainty <= MAX_NATIVE_BEARING_UNCERTAINTY_DEGREES;
    }
}
