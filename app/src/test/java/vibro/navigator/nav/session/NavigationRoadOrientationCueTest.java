package vibro.navigator.nav.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Locale;

import org.junit.Test;

import vibro.navigator.R;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.compass.CompassOrientationCue;
import vibro.navigator.nav.compass.NavCompassState;
import vibro.navigator.nav.format.TestNavigationTextResources;
import vibro.navigator.nav.guidance.NavigationTurnEvent;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.model.NavState;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.orientation.NavigationHeadingSource;
import vibro.navigator.nav.presentation.NavStateCompassHeadingComposer;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.GeoJsonRouteParser;
import vibro.navigator.nav.route.VoiceHint;

public class NavigationRoadOrientationCueTest extends NavigationSessionRouteStateTestSupport {
    @Test
    public void tentativeDeviationHidesAnnouncedRoadCueWhileKeepingTheActiveRoute() {
        NavigationSessionRouteState state = roadState();
        NavigationLocation approaching = location(0, 0.00082, 2_000L);
        assertFalse(evaluate(state, approaching).turnEvents.isEmpty());
        assertNotNull(compass(state, approaching, false, false, 120).orientationCue);
        GeoJsonRoute originalRoute = state.currentRoute();

        NavigationLocation offRoute = location(0.0003, 0.00082, 3_000L);
        NavigationRouteEvaluation tentative = evaluate(state, offRoute);
        assertTrue(tentative.isRouteDeviationConfirmationPending());
        assertFalse(tentative.shouldRecalculateRoute());
        assertSame(originalRoute, state.currentRoute());
        assertNull(compass(state, offRoute, false, false, 120).orientationCue);
        var text = TestNavigationTextResources.metric();
        var snapshot = NavigationDisplaySnapshot.builder(text)
                .location(offRoute, 5f, false, offRoute.getAccuracy()).timing(NavState.NO_DEADLINE, offRoute.getTime())
                .build();
        var displayed = state.advanceDisplayState(snapshot).routeStatus.guidance;
        var directions = state.directionDetails(snapshot);
        String offRouteText = text.getString(R.string.notification_off_route_title);
        assertEquals(offRouteText, displayed.nextLine);
        assertEquals("", displayed.afterNextLine);
        assertTrue(displayed.maneuvers.isEmpty());
        assertEquals(offRouteText, directions.upcoming().nextLine);
        assertEquals(Collections.singletonList(offRouteText), directions.allLines());
        // Heading-only refreshes must not restore the old maneuver while awaiting a reroute.
        assertNull(compass(state, offRoute, false, false, 200).orientationCue);

        NavigationLocation returned = location(0, 0.00082, 4_000L);
        evaluate(state, returned);
        assertNotNull(compass(state, returned, false, false, 200).orientationCue);
        assertFalse(routedDisplay(state, returned).routeStatus.guidance.maneuvers.isEmpty());
        NavigationLocation passed = location(0, 0.0011, 5_000L);
        evaluate(state, passed);
        assertNull(compass(state, passed, false, false, 200).orientationCue);
    }

    @Test
    public void offRouteDisplaySuppressesStationaryAndRoundTripRoadCues() {
        NavigationSessionRouteState state = roadState();
        NavigationLocation onRoute = location(0, 0.0005, 2_000L);
        evaluate(state, onRoute);
        assertEquals(270f, compass(state, onRoute, true, false, 120)
                .orientationCue.targetHeadingDegrees, 0.01f);
        assertEquals(15f, compass(state, onRoute, true, true, 120)
                .orientationCue.targetHeadingDegrees, 0.01f);

        NavigationLocation offRoute = location(0.0003, 0.0005, 3_000L);
        evaluate(state, offRoute);
        assertNull(compass(state, offRoute, true, false, 120).orientationCue);
        assertNull(compass(state, offRoute, true, true, 200).orientationCue);
    }

    @Test
    public void roadCueUsesTrustedSmoothedCorridorRatherThanOneCoarseDisplayFix() {
        NavigationSessionRouteState state = roadState();
        NavigationLocation approaching = location(0, 0.00082, 2_000L);
        evaluate(state, approaching);
        assertNotNull(compass(state, approaching, false, false, 120).orientationCue);

        NavigationLocation withinCorridor = location(0.0001, 0.00082, 3_000L);
        assertNotNull(compass(state, withinCorridor, false, false, 120).orientationCue);
        NavigationLocation outsideCorridor = location(0.00013, 0.00082, 3_000L, 50f);
        assertNull(compass(state, outsideCorridor, false, false, 120).orientationCue);
        assertTrue(routedDisplay(state, outsideCorridor).routeStatus.guidance.maneuvers.isEmpty());
    }

    @Test
    public void shortRoundaboutCueFollowsApproachAndStaysVisibleInsideUntilExit() {
        NavigationSessionRouteState state = roundaboutState(80, 13, true);
        NavigationLocation approaching = location(0, 0.00082, 2_000L);
        assertFalse(evaluate(state, approaching).turnEvents.isEmpty());
        assertCueBearing(90f, state, approaching, false);

        NavigationLocation inside = location(-0.00002, 0.001, 3_000L);
        assertEquals(1_000L, evaluate(state, inside).getSuggestedUpdateIntervalMs());
        assertCueBearing(172.9f, state, inside, false);

        NavigationLocation nearExit = location(-0.00008, 0.00107, 4_000L);
        assertEquals(1_000L, evaluate(state, nearExit).getSuggestedUpdateIntervalMs());
        assertCueBearing(9.9f, state, nearExit, false);

        NavigationLocation afterExit = location(-0.000045, 0.00108, 5_000L);
        assertEquals(1_000L, evaluate(state, afterExit).getSuggestedUpdateIntervalMs());
        assertNull(compass(state, afterExit, false, false, 90).orientationCue);
        assertEquals(1_000L, evaluate(state, location(0.00002, 0.00108, 6_000L)).getSuggestedUpdateIntervalMs());
        assertEquals(3_000L, evaluate(state, location(0.00016, 0.00108, 7_000L)).getSuggestedUpdateIntervalMs());
    }

    @Test
    public void shortRightExitUsesTheMatchedHeadingForTheVisibleTurnArc() {
        NavigationSessionRouteState state = routeState(rightExitRoundaboutRoute());
        evaluate(state, location(0, 0.00082, 2_000L));

        NavigationLocation approaching = location(0, 0.000955, 5_000L);
        evaluate(state, approaching);
        NavCompassState approachCompass = routedDisplay(state, approaching).routeStatus.compassState;
        assertEquals(90f, approachCompass.displayMode.headingDegrees, 0.1f);
        assertTrue(approachCompass.orientationCue.targetHeadingDegrees > approachCompass.displayMode.headingDegrees);

        NavigationLocation inside = location(-0.00000285, 0.00100854, 6_000L);
        evaluate(state, inside);
        NavState display = routedDisplay(state, inside);
        NavCompassState insideCompass = display.routeStatus.compassState;
        assertEquals(108.4f, insideCompass.displayMode.headingDegrees, 0.1f);
        assertTrue(insideCompass.orientationCue.targetHeadingDegrees > insideCompass.displayMode.headingDegrees);

        NavState locationHeading = NavStateCompassHeadingComposer.withHeading(
                display, 106.0, 7f, NavigationHeadingSource.LOCATION);
        assertEquals(106f, locationHeading.routeStatus.compassState.displayMode.headingDegrees, 0.1f);
        NavState routeHeading = NavStateCompassHeadingComposer.withHeading(
                locationHeading, state.currentDisplayBearingDegrees(inside), 0f, NavigationHeadingSource.ROUTE);
        assertEquals(insideCompass.displayMode.headingDegrees,
                routeHeading.routeStatus.compassState.displayMode.headingDegrees, 0.1f);

        NavigationLocation afterExit = location(-0.0002, 0.001081, 9_000L);
        evaluate(state, afterExit);
        NavCompassState exitCompass = routedDisplay(state, afterExit).routeStatus.compassState;
        assertNull(exitCompass.orientationCue);
        assertEquals(state.currentDisplayBearingDegrees(afterExit).floatValue(),
                exitCompass.displayMode.headingDegrees, 0.1f);
    }

    @Test
    public void shortRoundaboutAlertFollowsTheCurvedApproachBeyondTwentyMeters() {
        var source = rightExitRoundaboutRoute();
        var track = new ArrayList<>(source.track);
        track.addAll(1, Arrays.asList(new LatLon(0.00012, 0.00065), new LatLon(0.00012, 0.00080)));
        VoiceHint exit = source.voiceHints.get(0).afterTrackPointInsertion(1).afterTrackPointInsertion(2);
        var state = routeState(new GeoJsonRoute(track, Collections.singletonList(exit), 24, source.trackLengthMeters));
        var approaching = location(0.00012, 0.00075, 5_000L);
        var evaluation = evaluate(state, approaching);
        assertTrue(evaluation.turnEvents.stream().anyMatch(event -> event.type == NavigationTurnEvent.Type.IMMINENT
                && event.hint == exit && event.timeSeconds <= 5.0));

        var display = routedDisplay(state, approaching);
        var compass = display.routeStatus.compassState;
        float routeHeading = state.currentDisplayBearingDegrees(approaching).floatValue();
        assertTrue(routeHeading > 105f);
        assertNotNull(compass.orientationCue);
        assertEquals(routeHeading, compass.displayMode.headingDegrees, 0.1f);
        assertEquals(routeHeading, compass.orientationCue.targetHeadingDegrees, 0.1f);

        var locationHeading = NavStateCompassHeadingComposer.withHeading(
                display, 90.0, 7f, NavigationHeadingSource.LOCATION).routeStatus.compassState;
        assertEquals(90f, locationHeading.displayMode.headingDegrees, 0.1f);
        assertEquals(routeHeading, locationHeading.orientationCue.targetHeadingDegrees, 0.1f);

        var stopped = state.advanceDisplayState(NavigationDisplaySnapshot.builder(TestNavigationTextResources.metric())
                .location(approaching, 0f, true, approaching.getAccuracy())
                .heading((double) routeHeading, 0f, NavigationHeadingSource.ROUTE)
                .timing(NavState.NO_DEADLINE, approaching.getTime())
                .build());
        var heldHeading = NavStateCompassHeadingComposer.withHeading(
                stopped, (double) routeHeading, 0f, NavigationHeadingSource.ROUTE);
        var stoppedCompass = heldHeading.routeStatus.compassState;
        assertEquals(routeHeading, stoppedCompass.displayMode.headingDegrees, 0.1f);
        assertEquals(routeHeading, stoppedCompass.orientationCue.targetHeadingDegrees, 0.1f);

        var liveCompass = NavStateCompassHeadingComposer.withHeading(
                heldHeading, 120.0, 5f, NavigationHeadingSource.COMPASS).routeStatus.compassState;
        assertEquals(120f, liveCompass.displayMode.headingDegrees, 0.1f);
        assertEquals(90f, liveCompass.orientationCue.targetHeadingDegrees, 0.1f);
    }

    @Test
    public void distantRoundTripRoundaboutCueAlignsWithDisplayHeading() {
        var source = rightExitRoundaboutRoute();
        var track = new ArrayList<>(source.track);
        track.addAll(1, Arrays.asList(new LatLon(0, 0.00038), new LatLon(0.000027, 0.00040),
                new LatLon(0.000027, 0.00044), new LatLon(0, 0.00046)));
        VoiceHint exit = source.voiceHints.get(0);
        for (int i = 1; i <= 4; i++) {
            exit = exit.afterTrackPointInsertion(i);
        }
        var state = routeState(new GeoJsonRoute(track, Collections.singletonList(exit),
                source.totalTimeSeconds, source.trackLengthMeters));
        var approaching = location(0.0000135, 0.00039, 5_000L);
        Double routeHeading = state.currentDisplayBearingDegrees(approaching);
        var display = state.advanceDisplayState(NavigationDisplaySnapshot.builder(TestNavigationTextResources.metric())
                .location(approaching, 5f, false, approaching.getAccuracy())
                .heading(routeHeading, 0f, NavigationHeadingSource.ROUTE)
                .timing(NavState.NO_DEADLINE, approaching.getTime())
                .build(), true);
        var compass = NavStateCompassHeadingComposer.withHeading(display, routeHeading, 0f, NavigationHeadingSource.ROUTE)
                .routeStatus.compassState;

        assertNotNull(compass.orientationCue);
        assertNull(compass.orientationCue.routeReferenceHeadingDegrees);
        assertEquals(routeHeading.floatValue(), compass.displayMode.headingDegrees, 0.1f);
        assertEquals(routeHeading.floatValue(), compass.orientationCue.targetHeadingDegrees, 0.1f);
    }

    @Test
    public void shortRoundaboutStartsFastPollingBeforeAThreeSecondFixCanSkipIt() {
        NavigationSessionRouteState state = roundaboutState(60, 13, true);
        NavigationLocation fartherAway = location(0, 0.00045, 2_000L);
        assertTrue(evaluate(state, fartherAway).getSuggestedUpdateIntervalMs() > 1_000L);

        NavigationLocation approaching = location(0, 0.00082, 8_000L);
        assertEquals(1_000L, evaluate(state, approaching).getSuggestedUpdateIntervalMs());
        NavigationLocation justBeforeEntry = location(0, 0.000985, 11_000L);
        assertEquals(1_000L, evaluate(state, justBeforeEntry).getSuggestedUpdateIntervalMs());

        NavigationLocation inside = location(-0.00004, 0.001, 12_000L);
        assertEquals(1_000L, evaluate(state, inside).getSuggestedUpdateIntervalMs());
        assertCueBearing(112.9f, state, inside, false);
    }

    @Test
    public void fastPollingStartsBeforeTheTurnImmediatelyPrecedingAShortRoundabout() {
        NavigationSessionRouteState state = routeState(closelySpacedRoundaboutRoute());
        var result = evaluate(state, location(0, 0.00080, 2_000L));
        assertEquals(1_000L, result.getSuggestedUpdateIntervalMs());
        assertTrue(result.turnEvents.stream().anyMatch(event -> event.hint.indexInTrack == 1));

        result = evaluate(state, location(0, 0.00090, 4_000L));
        assertTrue(result.turnEvents.stream().anyMatch(event ->
                event.type == NavigationTurnEvent.Type.IMMINENT && event.hint.isRoundabout()));
        NavigationLocation approaching = location(0, 0.000955, 5_000L);
        evaluate(state, approaching);
        var approach = routedDisplay(state, approaching).routeStatus.compassState;
        assertEquals(90f, approach.displayMode.headingDegrees, 0.1f);
        assertTrue(approach.orientationCue.targetHeadingDegrees < 80f);
    }

    @Test
    public void roundaboutCueYieldsToAnnouncedRoadTurnBeforeTheExit() {
        GeoJsonRoute source = roundaboutRoute(160, 13, true);
        var track = new ArrayList<>(source.track);
        track.set(4, new LatLon(-0.00006, 0.00116));
        track.add(new LatLon(-0.00006, 0.0002));
        GeoJsonRoute route = new GeoJsonRoute(track,
                Arrays.asList(source.voiceHints.get(0), new VoiceHint(4, 2, 0, 100, -90)), 54, 270);
        NavigationSessionRouteState state = routeState(route);
        evaluate(state, location(0, 0.00082, 2_000L));

        NavigationLocation inside = location(-0.00016, 0.00110, 8_000L);
        NavigationRouteEvaluation evaluation = evaluate(state, inside);
        assertTrue(evaluation.turnEvents.stream().anyMatch(event ->
                event.type == NavigationTurnEvent.Type.IMMINENT && event.hint.indexInTrack == 4));
        assertCueBearing(308.6f, state, inside, false);

        NavigationLocation afterExit = location(-0.00014, 0.00116, 10_000L);
        evaluate(state, afterExit);
        assertCueBearing(308.6f, state, afterExit, false);
    }

    @Test
    public void roundTripPreviewsAnUpcomingRoadTurnInsideAShortRoundaboutInSingleInstructionMode() {
        GeoJsonRoute source = roundaboutRoute(160, 13, true);
        var track = new ArrayList<>(source.track);
        track.set(4, new LatLon(0.00010, 0.00116));
        track.add(new LatLon(0.00010, 0.0002));
        GeoJsonRoute route = new GeoJsonRoute(track,
                Arrays.asList(source.voiceHints.get(0), new VoiceHint(4, 2, 0, 100, -90)), 54, 270);
        NavigationSessionRouteState state = routeState(route);
        state.setSingleInstructionMode(true);
        evaluate(state, location(0, 0.00082, 2_000L));

        NavigationLocation inside = location(-0.00016, 0.00110, 8_000L);
        NavigationRouteEvaluation evaluation = evaluate(state, inside);
        assertTrue(evaluation.turnEvents.stream().anyMatch(event ->
                event.type == NavigationTurnEvent.Type.IMMINENT && event.hint.indexInTrack == 4
                        && event.timeSeconds > 5.0 && event.timeSeconds <= 10.0));
        assertCueBearing(270f, state, inside, true);
    }

    @Test
    public void fixDriftInsideTheRoundaboutKeepsTheStationaryOrientationCue() {
        NavigationSessionRouteState state = roundaboutState(80, 13, true);
        evaluate(state, location(0, 0.00082, 2_000L));
        NavigationLocation driftInside = location(-0.00002, 0.001, 5_000L, 8f);
        state.evaluateLocation(driftInside, 0f, true, 8f, null, 5_000L, 0L);

        assertEquals(270f, compass(state, driftInside, true, false, 90)
                .orientationCue.targetHeadingDegrees, 0.01f);
    }

    @Test
    public void longerRoundaboutPreviewsTheGeometryOfTheVerifiedExit() {
        NavigationSessionRouteState state = roundaboutState(800, 14, true);
        NavigationLocation approaching = location(0, 0.00082, 2_000L);
        assertEquals(1_000L, evaluate(state, approaching).getSuggestedUpdateIntervalMs());
        assertCueBearing(0f, state, approaching, false);
        assertFalse(routedDisplay(state, approaching).routeStatus.compassState.orientationCue.showTurnArc);

        // The last fix before entry can still be beyond the speed-scaled lookahead.
        NavigationLocation atEntry = location(0, 0.00089, 3_000L);
        evaluate(state, atEntry);
        NavCompassState entryCompass = routedDisplay(state, atEntry).routeStatus.compassState;
        assertTrue(entryCompass.orientationCue.showTurnArc);
        assertTrue(entryCompass.orientationCue.targetHeadingDegrees > entryCompass.displayMode.headingDegrees);

        NavigationLocation inside = location(-0.00015, 0.001, 4_000L);
        assertEquals(1_000L, evaluate(state, inside).getSuggestedUpdateIntervalMs());
        assertNull(compass(state, inside, false, false, 90).orientationCue);
    }

    @Test
    public void followUpCueUsesTheRoadBetweenCloseCorners() {
        var track = Arrays.asList(new LatLon(0, 0), new LatLon(0.001, 0),
                new LatLon(0.001, 0.00009), new LatLon(0.00055, 0.00087));
        var route = new GeoJsonRoute(track,
                Arrays.asList(new VoiceHint(1, 5, 0, 10, 90), new VoiceHint(2, 6, 0, 100, 30)), 34, 221);
        var state = routeState(route);
        evaluate(state, location(0.00094, 0, 2_000L));
        NavigationLocation between = location(0.001, 0.00005, 3_000L);
        evaluate(state, between);

        NavCompassState compass = routedDisplay(state, between).routeStatus.compassState;
        assertNotNull(compass.orientationCue);
        assertEquals(90f, compass.displayMode.headingDegrees, 0.1f);
        assertEquals(120f, compass.orientationCue.targetHeadingDegrees, 0.1f);

        float exitBearing = compass.orientationCue.targetHeadingDegrees;
        var display = state.advanceDisplayState(NavigationDisplaySnapshot.builder(TestNavigationTextResources.metric())
                .location(between, 0f, true, between.getAccuracy())
                .heading(exitBearing - 1.0, 5f, NavigationHeadingSource.COMPASS)
                .timing(NavState.NO_DEADLINE, between.getTime())
                .build());
        for (double heading : new double[]{exitBearing - 1.0, exitBearing, exitBearing + 1.0,
                exitBearing + 3.0, exitBearing + 4.0, exitBearing + 20.0, exitBearing - 1.0}) {
            display = NavStateCompassHeadingComposer.withHeading(display, heading, 5f, NavigationHeadingSource.COMPASS);
            var cue = display.routeStatus.compassState.orientationCue;
            assertEquals(exitBearing, cue.targetHeadingDegrees, .01f);
            assertEquals(heading < exitBearing, cue.showTurnArc);
        }
    }

    @Test
    public void roundTripPreviewFollowsTheApproachWhenTheRoundaboutExitIsUnknown() {
        NavigationSessionRouteState state = roundaboutState(80, 14, false);
        NavigationLocation approaching = location(0, 0.0005, 2_000L);
        assertCueBearing(90f, state, approaching, true);

        NavigationLocation inside = location(-0.00002, 0.001, 4_000L);
        assertNull(compass(state, inside, false, true, 90).orientationCue);
    }

    private static void assertCueBearing(float expected, NavigationSessionRouteState state,
            NavigationLocation location, boolean showNextManeuverCue) {
        CompassOrientationCue cue = compass(state, location, false, showNextManeuverCue, 90).orientationCue;
        assertNotNull(cue);
        assertEquals(expected, cue.targetHeadingDegrees, 0.1f);
    }

    private static NavigationSessionRouteState roundaboutState(int offset, int command, boolean tagged) {
        return routeState(roundaboutRoute(offset, command, tagged));
    }

    private static GeoJsonRoute roundaboutRoute(int offset, int command, boolean tagged) {
        int exitLongitude = 1000 + offset;
        double south = -offset / 1_000_000.0;
        double east = exitLongitude / 1_000_000.0;
        String roundaboutTag = tagged ? "highway=primary junction=roundabout" : "highway=primary";
        String json = String.format(Locale.ROOT, """
                {"features":[{"properties":{
                  "track-length":"400",
                  "total-time":"80",
                  "voicehints":[[1,%d,2,100,-88]],
                  "messages":[
                    ["Longitude","Latitude","WayTags"],
                    ["1000","0","highway=primary"],
                    ["1000","%d","%s"],
                    ["%d","%d","%s"],
                    ["%d","2000","highway=primary"]
                  ]
                },"geometry":{"type":"LineString","coordinates":[
                  [0,0],[0.001,0],[0.001,%f],[%f,%f],[%f,0.002]
                ]}}]}
                """, command, -offset, roundaboutTag, exitLongitude, -offset, roundaboutTag, exitLongitude,
                south, east, south, east);
        return GeoJsonRouteParser.parse(json);
    }

    private static GeoJsonRoute rightExitRoundaboutRoute() {
        return GeoJsonRouteParser.parse("""
                {"features":[{"properties":{
                  "track-length":"176",
                  "total-time":"35",
                  "voicehints":[[1,13,1,65,-88]],
                  "messages":[
                    ["Longitude","Latitude","WayTags"],
                    ["1000","0","highway=primary"],
                    ["1081","-99","highway=primary junction=roundabout"],
                    ["1081","-540","highway=primary"]
                  ]
                },"geometry":{"type":"LineString","coordinates":[
                  [0,0],[0.001,0],[0.001027,-0.000009],[0.001054,-0.0000315],
                  [0.001072,-0.000063],[0.001081,-0.000099],[0.001081,-0.000540]
                ]}}]}
                """);
    }

    static GeoJsonRoute closelySpacedRoundaboutRoute() {
        return GeoJsonRouteParser.parse("""
                {"features":[{"properties":{
                  "track-length":"225",
                  "total-time":"45",
                  "voicehints":[[1,6,0,15,20],[2,14,-1,125,30]],
                  "messages":[
                    ["Longitude","Latitude","WayTags"],
                    ["1000","0","highway=residential"],
                    ["1100","35","highway=residential junction=roundabout"],
                    ["1100","900","highway=residential"]
                  ]
                },"geometry":{"type":"LineString","coordinates":[
                  [0,0],[0.00086,0],[0.001,0],[0.001043,0.000035],[0.0011,0.000035],[0.0011,0.0009]
                ]}}]}
                """);
    }

    private static NavigationSessionRouteState roadState() {
        GeoJsonRoute route = new GeoJsonRoute(Arrays.asList(new LatLon(0, 0),
                new LatLon(0, 0.001), new LatLon(0, 0.002)),
                Collections.singletonList(new VoiceHint(1, 2, 0, 0, -75)), 30, 222);
        return routeState(route);
    }

    static NavigationSessionRouteState routeState(GeoJsonRoute route) {
        NavigationSessionRouteState state = new NavigationSessionRouteState();
        NavigationRequest request = new NavigationRequest(TREKKING_PROFILE, DESTINATION,
                route.track.get(route.track.size() - 1), Collections.emptyList());
        state.applyRouteResult(TestNavigationTextResources.metric(), snapshot(request), route,
                location(0, 0, 1_000L), 5f, 500L);
        return state;
    }

    static NavigationRouteEvaluation evaluate(NavigationSessionRouteState state,
            NavigationLocation location) {
        return state.evaluateLocation(location, 5f, false, 5f, null, location.getTime(), 0L);
    }

    private static NavState routedDisplay(NavigationSessionRouteState state, NavigationLocation location) {
        Double routeHeading = state.currentDisplayBearingDegrees(location);
        NavState display = state.advanceDisplayState(NavigationDisplaySnapshot.builder(TestNavigationTextResources.metric())
                .location(location, 5f, false, location.getAccuracy())
                .heading(routeHeading, 0f, NavigationHeadingSource.ROUTE)
                .timing(NavState.NO_DEADLINE, location.getTime())
                .build());
        return NavStateCompassHeadingComposer.withHeading(display, routeHeading, 0f, NavigationHeadingSource.ROUTE);
    }

    private static NavCompassState compass(NavigationSessionRouteState state, NavigationLocation location,
            boolean stationary, boolean showNextManeuverCue, double heading) {
        NavState display = state.advanceDisplayState(
                NavigationDisplaySnapshot.builder(TestNavigationTextResources.metric())
                        .location(location, 5f, stationary, location.getAccuracy())
                        .heading(heading, 5f)
                        .orientationCue(stationary ? new CompassOrientationCue(270f) : null)
                        .timing(NavState.NO_DEADLINE, location.getTime())
                        .build(), showNextManeuverCue);
        assertNotNull(display.routeStatus.compassState);
        return display.routeStatus.compassState;
    }
}
