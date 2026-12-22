package vibro.navigator.nav.guidance;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.GeoJsonRouteParser;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.VoiceHint;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

public class NavigationTurnStateTest {

    @Test
    public void closeTurnsAnnounceBothWithoutReplacingTheFirstCueBeforeItsTurn() {
        var route = new GeoJsonRoute(
                Arrays.asList(new LatLon(0.0, 0.0), new LatLon(0.0, 0.001),
                        new LatLon(0.0, 0.00107), new LatLon(0.0, 0.003)),
                Arrays.asList(new VoiceHint(1, 5, 0, 8.0, 90), new VoiceHint(2, 2, 0, 200.0, -90)),
                68.0, 333.0);
        var index = new PolylineIndex(route.track);
        var state = new NavigationTurnState();
        double first = index.distanceAtPointIndex(1);
        state.onRouteApplied(route, index, Collections.emptyList(), null, 5f, 4f);

        var approach = state.evaluate(route, index, first - 20, 0, 5f, 1_000L, 0L);
        assertEquals(1_000L, approach.suggestedUpdateIntervalMs);
        assertEquals(route.voiceHints.get(0), approach.turnEvents.get(0).hint);

        var followUp = state.evaluate(route, index, first - 5, 0, 5f, 4_000L, 0L);
        assertEquals(1, followUp.turnEvents.size());
        assertEquals(route.voiceHints.get(1), followUp.turnEvents.get(0).hint);
        assertEquals(NavigationTurnEvent.Delivery.PREVIEW, followUp.turnEvents.get(0).delivery);
        assertEquals(route.voiceHints.get(0), followUp.turnEvents.get(0).preview.first());
        assertEquals(route.voiceHints.get(0), state.maneuverCueHint(false, index, first - 5));

        var between = state.evaluate(route, index, first + 4, 1, 5f, 6_000L, 0L);
        assertEquals(1_000L, between.suggestedUpdateIntervalMs);
        assertEquals(2, between.turnEvents.size());
        assertEquals(route.voiceHints.get(0), between.turnEvents.get(0).hint);
        assertEquals(NavigationTurnEvent.Type.PASSED, between.turnEvents.get(0).type);
        assertEquals(route.voiceHints.get(1), between.turnEvents.get(1).hint);
        assertEquals(NavigationTurnEvent.Delivery.ALERT_AFTER_PREVIEW, between.turnEvents.get(1).delivery);
        assertEquals(route.voiceHints.get(1), state.maneuverCueHint(false, index, first + 4));

        var passed = state.evaluate(route, index, first + 10, 2, 5f, 7_000L, 0L);
        assertEquals(1, passed.turnEvents.size());
        assertEquals(route.voiceHints.get(1), passed.turnEvents.get(0).hint);
        assertEquals(NavigationTurnEvent.Type.PASSED, passed.turnEvents.get(0).type);
        assertEquals(3_000L, passed.suggestedUpdateIntervalMs);
    }

    @Test
    public void aRoundaboutPreviewPreservesItsOwnVibrationAndCanPreviewTheTurnAtItsExit() {
        var route = GeoJsonRouteParser.parse("""
                {"features":[{"properties":{
                  "track-length":"237","total-time":"47",
                  "voicehints":[[1,6,0,9,20],[2,13,1,20,45],[5,5,0,107,90]],
                  "messages":[
                    ["Longitude","Latitude","WayTags"],
                    ["1000","0","highway=residential"],
                    ["1120","-40","highway=residential junction=roundabout"],
                    ["1170","-1000","highway=residential"]
                  ]
                },"geometry":{"type":"LineString","coordinates":[
                  [0,0],[0.00092,0],[0.001,0],[0.00106,-0.00004],[0.00112,-0.00004],
                  [0.00117,-0.00004],[0.00117,-0.001]
                ]}}]}
                """);
        var index = new PolylineIndex(route.track);
        var state = new NavigationTurnState();
        state.onRouteApplied(route, index, Collections.emptyList(), null, 3f, 4f);
        double beforeRoundabout = index.distanceAtPointIndex(1) - 5.5;
        var first = state.evaluate(route, index, beforeRoundabout, 0, 3f, 1_000L, 0L, true);
        var roundabout = route.voiceHints.get(1);
        assertTrue(first.turnEvents.stream().anyMatch(event ->
                event.delivery == NavigationTurnEvent.Delivery.PREVIEW && event.hint == roundabout));

        double justBeforeEntry = index.distanceAtPointIndex(2) - 5;
        var second = state.evaluate(route, index, justBeforeEntry, 1, 3f, 4_000L, 0L, true);
        var followUp = route.voiceHints.get(2);
        assertTrue(second.turnEvents.stream().anyMatch(event -> event.delivery == NavigationTurnEvent.Delivery.PREVIEW
                && event.preview.first() == roundabout && event.preview.firstAlertDue() && event.hint == followUp));

        double beforeTurn = index.distanceAtPointIndex(5) - 3;
        var third = state.evaluate(route, index, beforeTurn, 4, 3f, 7_000L, 0L, true);
        assertTrue(third.turnEvents.stream().anyMatch(event ->
                event.delivery == NavigationTurnEvent.Delivery.ALERT_AFTER_PREVIEW && event.hint == followUp));
    }

    @Test
    public void pauseRevokesTheSuppressionFromASameDirectionPreviewInSingleInstructionMode() {
        verifySameDirectionFollowUpAfterWait(1_000L, true);
    }

    @Test
    public void singleInstructionFollowUpUsesTheLifetimeOfTheCombinedNotification() {
        verifySameDirectionFollowUpAfterWait(4_999L, false);
        verifySameDirectionFollowUpAfterWait(5_000L, false);
        verifySameDirectionFollowUpAfterWait(30_000L, false);
    }

    private static void verifySameDirectionFollowUpAfterWait(long waitMs, boolean pauseGuidance) {
        var first = new VoiceHint(1, 2, 0, 13, -60);
        var second = new VoiceHint(2, 2, 0, 100, -60);
        var route = new GeoJsonRoute(
                Arrays.asList(location(0.0, 0.0), location(0.0, .001), location(.00012, .001),
                        location(.00012, 0.0)), Arrays.asList(first, second), 48, 240);
        var index = new PolylineIndex(route.track);
        var state = new NavigationTurnState();
        double turn = index.distanceAtPointIndex(1);
        state.onRouteApplied(route, index, Collections.emptyList(), null, 5f, 4f);
        state.evaluate(route, index, turn - 20, 0, 5f, 1_000L, 0L, true);
        var preview = state.evaluate(route, index, turn - 5, 0, 5f, 4_000L, 0L, true);
        assertEquals(NavigationTurnEvent.Delivery.PREVIEW, preview.turnEvents.get(0).delivery);

        if (pauseGuidance) {
            state.onGuidancePaused();
        }
        var resumed = state.evaluate(route, index, turn + 3, 1, 5f, 4_000L + waitMs, 0L, true);
        assertEquals(second, resumed.turnEvents.get(1).hint);
        assertEquals(pauseGuidance || waitMs >= 5_000L
                        ? NavigationTurnEvent.Delivery.STANDARD : NavigationTurnEvent.Delivery.SPEECH_AFTER_PREVIEW,
                resumed.turnEvents.get(1).delivery);
    }

    @Test
    public void ordinaryTurnVerifiesWhenFixUncertaintyCouldHideItsClosestAlert() {
        var hint = new VoiceHint(1, 2, 0, 100, -90);
        var route = new GeoJsonRoute(Arrays.asList(location(0, 0), location(0, .001), location(.001, .001)),
                Collections.singletonList(hint), 110, 222);
        var index = new PolylineIndex(route.track);
        double turn = index.distanceAtPointIndex(1);
        var fix = new NavigationLocation("gps");
        fix.setTime(1_000L, 1_000L);
        fix.setAccuracy(3f);

        for (double distance : new double[]{10, 11, 12}) {
            var state = new NavigationTurnState();
            state.onRouteApplied(route, index, Collections.emptyList(), null, 1.8f, 3f);
            state.recordLocation(fix, 3f, false, true, 1_000L);
            var approach = state.evaluate(route, index, turn - distance, 0, 1.8f, 1_000L, 0L);
            assertEquals(1_000L, approach.suggestedUpdateIntervalMs);
            assertTrue(approach.turnEvents.get(0).preparatory);
            var closer = state.evaluate(route, index, turn - distance + 3.6, 0, 1.8f, 3_000L, 0L);
            assertEquals(hint, closer.turnEvents.get(0).hint);
            assertFalse(closer.turnEvents.get(0).preparatory);
        }
    }

    @Test
    public void verificationContinuesUntilSlightOvershootBecomesConfirmedPassage() {
        var state = new NavigationTurnState();
        var route = routeWithTwoTurnHints();
        var index = new PolylineIndex(route.track);
        double turn = index.distanceAtPointIndex(1);
        var fix = new NavigationLocation("gps");
        fix.setTime(1_000L, 1_000L);
        state.onRouteApplied(route, index, Collections.emptyList(), null, 1.8f, 3f);
        state.recordLocation(fix, 3f, false, true, 1_000L);

        assertEquals(1_000L, state.evaluate(route, index, turn - 11, 0, 1.8f, 1_000L, 0L)
                .suggestedUpdateIntervalMs);
        var inconclusive = state.evaluate(route, index, turn + 1, 1, 1.8f, 2_000L, 0L);
        assertTrue(inconclusive.turnEvents.isEmpty());
        assertEquals(1_000L, inconclusive.suggestedUpdateIntervalMs);

        var passed = state.evaluate(route, index, turn + 6, 1, 1.8f, 3_000L, 0L);
        assertEquals(NavigationTurnEvent.Type.PASSED, passed.turnEvents.get(0).type);
        assertEquals(3_000L, passed.suggestedUpdateIntervalMs);
    }

    @Test
    public void rapidFixesProtectTheNextAlertWhenTheTurnsAreTooFarApartForAPreview() {
        var first = new VoiceHint(1, 2, 0, 20, -90);
        var second = new VoiceHint(2, 5, 0, 100, 90);
        var route = new GeoJsonRoute(Arrays.asList(location(0, 0), location(0, .001), location(.00018, .001),
                location(.00018, .002)), Arrays.asList(first, second), 48, 242);
        var index = new PolylineIndex(route.track);
        var state = new NavigationTurnState();
        var turn = index.distanceAtPointIndex(1);
        state.onRouteApplied(route, index, Collections.emptyList(), null, 5f, 4f);

        var approach = state.evaluate(route, index, turn - 20, 0, 5f, 1_000L, 0L, true);
        assertEquals(first, approach.turnEvents.get(0).hint);
        assertEquals(1_000L, approach.suggestedUpdateIntervalMs);
        var beforeTurn = state.evaluate(route, index, turn - 4, 0, 5f, 4_000L, 0L, true);
        assertTrue(beforeTurn.turnEvents.isEmpty());
        assertEquals(1_000L, beforeTurn.suggestedUpdateIntervalMs);

        var between = state.evaluate(route, index, turn + 6, 1, 5f, 6_000L, 0L, true);
        assertEquals(second, between.turnEvents.get(1).hint);
        assertEquals(NavigationTurnEvent.Delivery.STANDARD, between.turnEvents.get(1).delivery);
        assertEquals(1_000L, between.suggestedUpdateIntervalMs);
    }

    @Test
    public void isolatedTurnAlertsOnTheCurrentFixIfTheNextOneCouldBeTooClose() {
        var turnHint = new VoiceHint(2, 2, 0, 100, -90);
        var route = new GeoJsonRoute(
                Arrays.asList(location(0, 0), location(0, .001), location(0, .00109), location(.00191, .00109)),
                Collections.singletonList(turnHint), 111, 333);
        var index = new PolylineIndex(route.track);
        var state = new NavigationTurnState();
        double turn = index.distanceAtPointIndex(2);
        state.onRouteApplied(route, index, Collections.emptyList(), null, 7f, 3f);

        var approach = state.evaluate(route, index, turn - 25, 0, 7f, 1_000L, 0L);
        assertEquals(1, approach.turnEvents.size());
        var alert = approach.turnEvents.get(0);
        assertEquals(turnHint, alert.hint);
        assertTrue(alert.timeSeconds > 5.0);
        assertEquals(turnHint, state.maneuverCueHint(false, index, turn - 25));
        assertEquals(3_000L, approach.suggestedUpdateIntervalMs);
        assertTrue(state.evaluate(route, index, turn - 18, 0, 7f, 2_000L, 0L).turnEvents.isEmpty());
    }

    @Test
    public void aFixCanAlertForBothTurnsBeforeTheNextFixPassesThem() {
        var firstTurn = new VoiceHint(1, 5, 0, 8, 90);
        var secondTurn = new VoiceHint(2, 5, 0, 200, 90);
        var route = new GeoJsonRoute(
                Arrays.asList(new LatLon(0, 0), new LatLon(0, .001), new LatLon(-.00007, .001),
                        new LatLon(-.00007, -.001)), Arrays.asList(firstTurn, secondTurn), 68, 333);
        var index = new PolylineIndex(route.track);
        var state = new NavigationTurnState();
        state.onRouteApplied(route, index, Collections.emptyList(), null, 6f, 4f);
        double approach = index.distanceAtPointIndex(1) - 6;

        var alert = state.evaluate(route, index, approach, 0, 6f, 1_000L, 0L).turnEvents;
        assertEquals(1, alert.size());
        var pair = alert.get(0).preview;
        assertEquals(firstTurn, pair.first());
        assertEquals(secondTurn, pair.followUp());
        assertTrue(pair.firstAlertDue());
        assertEquals(firstTurn, state.maneuverCueHint(false, index, approach));

        var passed = state.evaluate(route, index, index.distanceAtPointIndex(2) + 6, 2, 6f, 3_000L, 0L).turnEvents;
        assertEquals(2, passed.size());
        assertTrue(passed.stream().allMatch(event -> event.type == NavigationTurnEvent.Type.PASSED));
    }

    @Test
    public void brakingKeepsFastFixesAndYieldExpiryKeepsFollowUpAlertEligible() {
        var route = new GeoJsonRoute(
                Arrays.asList(new LatLon(0.0, 0.0), new LatLon(0.0, 0.001),
                        new LatLon(0.0, 0.00114), new LatLon(0.0, 0.003)),
                Arrays.asList(new VoiceHint(1, 5, 0, 16.0, 90), new VoiceHint(2, 2, 0, 200.0, -90)),
                68.0, 333.0);
        var index = new PolylineIndex(route.track);
        var state = new NavigationTurnState();
        double first = index.distanceAtPointIndex(1);
        state.onRouteApplied(route, index, Collections.emptyList(), null, 6f, 4f);

        assertEquals(1_000L, state.evaluate(route, index, first - 22, 0, 6f, 1_000L, 0L)
                .suggestedUpdateIntervalMs);
        var preview = state.evaluate(route, index, first - 6, 0, 6f, 4_000L, 0L);
        assertEquals(NavigationTurnEvent.Delivery.PREVIEW, preview.turnEvents.get(0).delivery);
        var braking = state.evaluate(route, index, first - 1, 0, 4f, 5_000L, 0L);
        assertEquals(1_000L, braking.suggestedUpdateIntervalMs);

        double second = index.distanceAtPointIndex(2);
        var resumed = state.evaluate(route, index, second - 3, 1, 4f, 25_000L, 0L);
        assertEquals(1_000L, resumed.suggestedUpdateIntervalMs);
        assertEquals(2, resumed.turnEvents.size());
        var alert = resumed.turnEvents.get(1);
        assertEquals(NavigationTurnEvent.Type.IMMINENT, alert.type);
        assertEquals(NavigationTurnEvent.Delivery.STANDARD, alert.delivery);
        assertEquals(route.voiceHints.get(1), alert.hint);
    }

    @Test
    public void nearbyTurnAfterClosePairKeepsFastFixesUntilItsClosestAlert() {
        var route = new GeoJsonRoute(
                Arrays.asList(new LatLon(0, 0), new LatLon(0, .001), new LatLon(0, .00109),
                        new LatLon(0, .00145), new LatLon(.001, .00145)),
                Arrays.asList(new VoiceHint(1, 5, 0, 10, 90), new VoiceHint(2, 2, 0, 40, -90),
                        new VoiceHint(3, 5, 0, 110, 90)), 45, 271);
        var index = new PolylineIndex(route.track);
        var state = new NavigationTurnState();
        double first = index.distanceAtPointIndex(1);
        double second = index.distanceAtPointIndex(2);
        state.onRouteApplied(route, index, Collections.emptyList(), null, 6f, 4f);
        state.evaluate(route, index, first - 20, 0, 6f, 1_000L, 0L);
        state.evaluate(route, index, first - 5, 0, 6f, 3_000L, 0L);
        state.evaluate(route, index, first + 2, 1, 6f, 4_000L, 0L);

        var afterPair = state.evaluate(route, index, second + 3, 2, 6f, 6_000L, 0L);
        assertEquals(1_000L, afterPair.suggestedUpdateIntervalMs);
        assertTrue(afterPair.turnEvents.get(1).preparatory);

        var closest = state.evaluate(route, index, second + 15, 2, 6f, 8_000L, 0L);
        assertEquals(3_000L, closest.suggestedUpdateIntervalMs);
        assertEquals(route.voiceHints.get(2), closest.turnEvents.get(0).hint);
        assertEquals(route.voiceHints.get(2), state.maneuverCueHint(false, index, second + 15));
    }

    @Test
    public void onRouteApplied_buildsInitialTurnEventAndAdvanceMarksTurnPassed() {
        NavigationTurnState state = new NavigationTurnState();
        GeoJsonRoute route = routeWithHint();
        PolylineIndex polylineIndex = new PolylineIndex(route.track);

        state.reset();
        assertEquals(
                NavigationTurnEvent.Type.INITIAL,
                state.onRouteApplied(
                        route,
                        polylineIndex,
                        Collections.emptyList(),
                        location(0.0, 0.0),
                        5f,
                        5f
                ).get(0).type
        );

        NavigationTurnState.Progress progress = state.evaluate(
                route,
                polylineIndex,
                120.0,
                0,
                5f,
                1_000L,
                0L
        );

        assertEquals(1, progress.turnEvents.size());
        assertEquals(NavigationTurnEvent.Type.PASSED, progress.turnEvents.get(0).type);
        assertTrue(progress.suggestedUpdateIntervalMs >= NavigationUpdateIntervals.MIN_UPDATE_INTERVAL_MS);
    }

    @Test
    public void singleInstructionModeEmitsTenSecondAlertAfterRouteApplied() {
        NavigationTurnState state = new NavigationTurnState();
        GeoJsonRoute route = routeWithHint();
        PolylineIndex polylineIndex = new PolylineIndex(route.track);

        state.onRouteApplied(
                route,
                polylineIndex,
                Collections.emptyList(),
                location(0.0, 0.0),
                5f,
                5f
        );

        NavigationTurnState.Progress progress = state.evaluate(
                route,
                polylineIndex,
                polylineIndex.totalLengthMeters() - 50.0,
                0,
                5f,
                1_000L,
                0L,
                true
        );

        assertEquals(1, progress.turnEvents.size());
        assertEquals(NavigationTurnEvent.Type.IMMINENT, progress.turnEvents.get(0).type);
        assertEquals(10.0, progress.turnEvents.get(0).timeSeconds, 0.01);
    }

    @Test
    public void evaluateWaitsForConfirmedIntermediateArrivalBeforeLaterTurn() {
        NavigationTurnState state = new NavigationTurnState();
        GeoJsonRoute route = new GeoJsonRoute(
                Arrays.asList(
                        new LatLon(0.0, 0.0),
                        new LatLon(0.0, 0.001),
                        new LatLon(0.0, 0.002),
                        new LatLon(0.0, 0.003),
                        new LatLon(0.0, 0.004)
                ),
                Arrays.asList(
                        new VoiceHint(1, 5, 0, 0.0, 0),
                        new VoiceHint(3, 5, 0, 0.0, 0)
                ),
                100.0,
                444.0
        );
        PolylineIndex polylineIndex = new PolylineIndex(route.track);

        state.onRouteApplied(
                route,
                polylineIndex,
                Collections.singletonList(new LatLon(0.0, 0.002)),
                location(0.0, 0.0),
                20f,
                5f
        );

        NavigationTurnState.Progress progress = state.evaluate(
                route,
                polylineIndex,
                120.0,
                1,
                20f,
                1_000L,
                0L
        );

        assertEquals(NavigationTurnEvent.Type.PASSED, progress.turnEvents.get(0).type);
        assertTrue(progress.turnEvents.stream().noneMatch(event -> event.hint.command == 101));

        state.onIntermediateDestinationReached(2);
        NavigationTurnState.Progress afterReached = state.evaluate(
                route,
                polylineIndex,
                polylineIndex.distanceAtPointIndex(2),
                2,
                20f,
                2_000L,
                0L
        );

        for (NavigationTurnEvent event : afterReached.turnEvents) {
            assertTrue(event.hint.command != 101);
        }
    }

    @Test
    public void evaluate_schedulesSyntheticDestinationArrivalByEtaWhenNoRouteHintsRemain() {
        NavigationTurnState state = new NavigationTurnState();
        GeoJsonRoute route = new GeoJsonRoute(
                Arrays.asList(
                        new LatLon(0.0, 0.0),
                        new LatLon(0.0, 0.001)
                ),
                Collections.emptyList(),
                60.0,
                111.0
        );
        PolylineIndex polylineIndex = new PolylineIndex(route.track);
        state.onRouteApplied(route, polylineIndex, Collections.emptyList(), location(0.0, 0.0), 0f, 5f);

        NavigationTurnState.Progress progress = state.evaluate(
                route,
                polylineIndex,
                0.0,
                0,
                0f,
                5_000L,
                0L
        );

        assertTrue(progress.turnEvents.isEmpty());
        assertEquals(12_000L, progress.suggestedUpdateIntervalMs);
    }

    @Test
    public void evaluate_rampsUpdateIntervalUpWhenStartupWarmupEnds() {
        NavigationTurnState state = new NavigationTurnState();
        GeoJsonRoute route = routeWithDistantHint();
        PolylineIndex polylineIndex = new PolylineIndex(route.track);
        state.onRouteApplied(route, polylineIndex, Collections.emptyList(), location(0.0, 0.0), 1f, 5f);

        NavigationTurnState.Progress duringWarmup = state.evaluate(
                route,
                polylineIndex,
                0.0,
                0,
                1f,
                1_000L,
                10_000L
        );
        NavigationTurnState.Progress firstAfterWarmup = state.evaluate(
                route,
                polylineIndex,
                0.0,
                0,
                1f,
                10_001L,
                10_000L
        );
        NavigationTurnState.Progress firstRampStep = state.evaluate(
                route,
                polylineIndex,
                0.0,
                0,
                1f,
                13_001L,
                10_000L
        );

        assertEquals(3_000L, duringWarmup.suggestedUpdateIntervalMs);
        assertEquals(3_000L, firstAfterWarmup.suggestedUpdateIntervalMs);
        assertEquals(5_000L, firstRampStep.suggestedUpdateIntervalMs);
    }

    @Test
    public void evaluate_rampsUpdateIntervalUpAfterPassedTurn() {
        NavigationTurnState state = new NavigationTurnState();
        GeoJsonRoute route = routeWithTwoTurnHints();
        PolylineIndex polylineIndex = new PolylineIndex(route.track);
        state.onRouteApplied(route, polylineIndex, Collections.emptyList(), location(0.0, 0.0), 5f, 5f);

        double afterFirstTurnMeters = polylineIndex.distanceAtPointIndex(1) + 6.0;
        NavigationTurnState.Progress passedTurn = state.evaluate(
                route,
                polylineIndex,
                afterFirstTurnMeters,
                1,
                0f,
                1_000L,
                0L
        );
        NavigationTurnState.Progress earlyAfterPassedTurn = state.evaluate(
                route,
                polylineIndex,
                afterFirstTurnMeters,
                1,
                0f,
                3_999L,
                0L
        );
        NavigationTurnState.Progress firstRampStep = state.evaluate(
                route,
                polylineIndex,
                afterFirstTurnMeters,
                1,
                0f,
                4_000L,
                0L
        );
        NavigationTurnState.Progress earlyAfterFirstRampStep = state.evaluate(
                route,
                polylineIndex,
                afterFirstTurnMeters,
                1,
                0f,
                8_999L,
                0L
        );
        NavigationTurnState.Progress secondRampStep = state.evaluate(
                route,
                polylineIndex,
                afterFirstTurnMeters,
                1,
                0f,
                9_000L,
                0L
        );

        assertEquals(1, passedTurn.turnEvents.size());
        assertEquals(NavigationTurnEvent.Type.PASSED, passedTurn.turnEvents.get(0).type);
        assertEquals(3_000L, passedTurn.suggestedUpdateIntervalMs);
        assertTrue(earlyAfterPassedTurn.turnEvents.isEmpty());
        assertEquals(3_000L, earlyAfterPassedTurn.suggestedUpdateIntervalMs);
        assertTrue(firstRampStep.turnEvents.isEmpty());
        assertEquals(5_000L, firstRampStep.suggestedUpdateIntervalMs);
        assertTrue(earlyAfterFirstRampStep.turnEvents.isEmpty());
        assertEquals(5_000L, earlyAfterFirstRampStep.suggestedUpdateIntervalMs);
        assertEquals(8_000L, secondRampStep.suggestedUpdateIntervalMs);
    }

    @Test
    public void evaluate_rampsUpdateIntervalUpAfterRetiredTurnWithoutAnotherTurnAlert() {
        NavigationTurnState state = new NavigationTurnState();
        GeoJsonRoute route = routeWithTwoTurnHints();
        PolylineIndex polylineIndex = new PolylineIndex(route.track);
        state.onRouteApplied(route, polylineIndex, Collections.emptyList(), location(0.0, 0.0), 1f, 5f);

        double firstTurnMeters = polylineIndex.distanceAtPointIndex(1);
        NavigationTurnState.Progress imminentTurn = state.evaluate(
                route,
                polylineIndex,
                firstTurnMeters - 3.0,
                0,
                1f,
                1_000L,
                0L
        );
        NavigationTurnState.Progress retiredTurn = state.evaluate(
                route,
                polylineIndex,
                firstTurnMeters + 1.0,
                1,
                0f,
                4_000L,
                0L
        );
        NavigationTurnState.Progress firstRampStep = state.evaluate(
                route,
                polylineIndex,
                firstTurnMeters + 1.0,
                1,
                0f,
                7_000L,
                0L
        );

        assertEquals(1, imminentTurn.turnEvents.size());
        assertEquals(NavigationTurnEvent.Type.IMMINENT, imminentTurn.turnEvents.get(0).type);
        assertEquals(1, retiredTurn.turnEvents.size());
        assertEquals(NavigationTurnEvent.Type.PASSED, retiredTurn.turnEvents.get(0).type);
        assertEquals(3_000L, retiredTurn.suggestedUpdateIntervalMs);
        assertEquals(5_000L, firstRampStep.suggestedUpdateIntervalMs);
    }

    @Test
    public void evaluate_activatesTurnManeuverCueForFiveSecondSignal() {
        NavigationTurnState state = new NavigationTurnState();
        GeoJsonRoute route = new GeoJsonRoute(
                Arrays.asList(
                        new LatLon(0.0, 0.0),
                        new LatLon(0.0, 0.001)
                ),
                Collections.singletonList(new VoiceHint(1, 5, 0, 0.0, 90)),
                0.0,
                111.0
        );
        PolylineIndex polylineIndex = new PolylineIndex(route.track);
        state.onRouteApplied(route, polylineIndex, Collections.emptyList(), location(0.0, 0.0), 2f, 5f);

        NavigationTurnState.Progress progress = state.evaluate(
                route,
                polylineIndex,
                polylineIndex.totalLengthMeters() - 6.0,
                0,
                2f,
                1_000L,
                0L
        );

        assertEquals(1, progress.turnEvents.size());
        assertEquals(NavigationTurnEvent.Type.IMMINENT, progress.turnEvents.get(0).type);
        VoiceHint cueHint = state.maneuverCueHint(false, polylineIndex, polylineIndex.totalLengthMeters() - 6.0);
        assertEquals(90, cueHint.angleDegrees);
        assertEquals(1, cueHint.indexInTrack);
    }

    private static GeoJsonRoute routeWithDistantHint() {
        return new GeoJsonRoute(
                Arrays.asList(new LatLon(0.0, 0.0), new LatLon(0.0, 0.01)),
                Collections.singletonList(new VoiceHint(1, 2, 0, 0.0, 0)),
                600.0,
                1_110.0
        );
    }

    private static GeoJsonRoute routeWithHint() {
        return new GeoJsonRoute(
                Arrays.asList(new LatLon(0.0, 0.0), new LatLon(0.0, 0.001)),
                Collections.singletonList(new VoiceHint(1, 2, 0, 0.0, 0)),
                60.0,
                111.0
        );
    }

    private static GeoJsonRoute routeWithTwoTurnHints() {
        return new GeoJsonRoute(
                Arrays.asList(
                        new LatLon(0.0, 0.0),
                        new LatLon(0.0, 0.001),
                        new LatLon(0.0, 0.002),
                        new LatLon(0.0, 0.003),
                        new LatLon(0.0, 0.004)
                ),
                Arrays.asList(
                        new VoiceHint(1, 2, 0, 0.0, 0),
                        new VoiceHint(4, 5, 0, 0.0, 0)
                ),
                400.0,
                444.0
        );
    }

    private static LatLon location(double lat, double lon) {
        return new LatLon(lat, lon);
    }
}
