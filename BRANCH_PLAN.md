# Location-off navigation pause

Branch `codex/pause-when-location-off` starts from `main`. The user approved pausing an active trip when Android Location is switched off, keeping the route visible, and showing a one-time toast plus a persistent status. Resume while Location is off repeats the toast. Automatically paused trips continue after an eligible post-enable fix. Manually paused trips require Resume. Ordinary signal loss shows a waiting state and keeps acquisition active.

The Android master switch is observed in `AndroidLocationModeMonitor` across the service lifetime. `NavigationServicePause` coordinates manual and automatic pause, and `NavigationServiceLocationPause` tracks automatic pause ownership and the eligibility window. Recovery reuses the session filter and existing stalled-fix check. Phone and Android Auto share the status and binder guard. App-local simulation remains independent of physical Location during the preview.

The user asked to shut down the emulator and use automated tests only. The emulator was stopped, ADB showed no connected devices, and the live toggle smoke test was not completed. No device testing remains authorized.

## Regression fixes

The user asked to fix all six review findings. Recovery now uses a post-enable timestamp gate and the normal live fix pipeline, which already assesses freshness and validity. Arrival keeps the completed trip outside automatic pause. The Android provider adapter exposes a ten-minute coarse-only cadence floor for stall detection. The waiting status retains route diagnostics and next-stop distances without live ETAs on the phone and in the car. Location-off and waiting snapshots clear live speed and retain historical fix details. Focused tests cover the changed service and presentation paths.

The final tree passed PMD, lint and unsigned release assembly for both flavors. The full debug JVM suites passed with no failures or skips (2,328 F-Droid tests and 2,468 Google Play tests). No Gradle commands are running. The Gradle deprecation notice remains.

```powershell
.\gradlew.bat complexityCheck --offline --max-workers 3
.\gradlew.bat lintFdroidDebug lintGplayDebug assembleFdroidRelease assembleGplayRelease testFdroidDebugUnitTest testGplayDebugUnitTest --continue --offline --max-workers 3
```

## Verification before regression fixes

- Both full debug JVM suites passed before the final behavior-preserving PMD refactor. F-Droid ran 2,323 tests and Google Play ran 2,462, with zero failures. The combined run reported only the PMD findings that prompted the final refactor.
- The final tree passed PMD, lint for both debug flavors, and focused JVM tests. F-Droid ran 39 focused tests and Google Play ran 117, with zero failures. The Gradle plugin still emits its `Configuration.setVisible` deprecation.
- All three new strings are present once in each of the 18 supported locales. `git diff --check` passed.

To reproduce the final verification in PowerShell:

```powershell
$locationPauseFilters = @('--tests','*LocationModeNavigationTest','--tests','*NavigationServiceLocationPauseTest','--tests','*NavigationServiceLocationRecoveryTest','--tests','*LocationProviderHandoverTest','--tests','*NavigationSessionLocationStateTest')
.\gradlew.bat complexityCheck lintFdroidDebug lintGplayDebug testFdroidDebugUnitTest @locationPauseFilters testGplayDebugUnitTest @locationPauseFilters --tests '*ViBRoCar*Test' --continue --warning-mode all
```

The recorded run also used a temporary Gradle init script setting `maxParallelForks = 2` for test tasks and `--max-workers 3`. These affect scheduling only. No Gradle commands are running. The maintained requirements are in `SPECIFICATION.md` section 4.5.5. Remove this plan on the working branch before any separately approved merge.

## Additional review fixes

The user requested fixes for all three additional findings. Keep the normal retry deadline until a live fix establishes the Android coarse network stream. Generate the first turn of a route applied during pause from fresh on-route evidence after resume. Preserve a known location stall through manual pause and resume until a new fix is accepted. Verification remains automated only.

Implemented in `NavigationLocationAcquisition`, `NavigationServiceLocationRecovery`, and the route result and turn evaluation path. Added focused coverage in `NavigationServiceLocationRecoveryTest`, `AndroidLocationModeNavigationTest`, and `NavigationReadyRouteNotificationTest`.

The first combined run passed PMD. Lint flagged APIs unavailable on Android 6 in the deferred turn handling. Replaced them with a loop and canceled the superseded run before repeating validation.

The final combined run passed PMD, lint, unsigned release assembly, and the full debug JVM suites for both flavors. F-Droid ran 2,333 tests and Google Play ran 2,473, with zero failures or skips. No Gradle tasks are running.

```powershell
.\gradlew.bat complexityCheck lintFdroidDebug lintGplayDebug assembleFdroidRelease assembleGplayRelease testFdroidDebugUnitTest testGplayDebugUnitTest --continue --offline --max-workers 4
```

The recorded run also used a temporary Gradle init script setting `maxParallelForks = 2` for test tasks. This affected scheduling only.

## Follow-up branch review

The user requested a review against `main` for additional meaningful regressions in normal navigation flows, excluding rare edge cases. One additional issue was reproduced. When a route is applied during an automatic Location pause and the first accepted fix after re-enabling Location is already within the normal alert window, `NavigationRouteEvaluator` can post the deferred initial turn before the progress planner is allowed to emit the due alert. The next eligible fix posts an approaching alert for the same maneuver. A temporary JVM test measured `INITIAL` at 11.1 m and 10.0 s remaining, then `IMMINENT` for the same hint one second later at 10.5 m and 9.4 s remaining. The temporary test was removed after reproducing the issue. No production changes were made.

If a fix is requested, preserve the early route announcement when a maneuver is farther away and give the first due approaching alert precedence during reacquisition. Cover both cases at the session boundary. Keep verification automated only.

After removing the temporary test, a fresh run passed all 2,333 F-Droid and 2,473 Google Play JVM tests with zero failures or skips. No Gradle tasks are running.

```powershell
.\gradlew.bat testFdroidDebugUnitTest testGplayDebugUnitTest --continue --offline --max-workers 4
```

## Second follow-up review

The user asked for other meaningful regressions against `main`. A temporary JVM reproduction confirmed two more issues on an already-loaded route. Neither requires a route result to arrive during the pause.

- The compass keeps its red turn cue when Location is switched off. The first valid fix after Location returns can place the user past that turn while the app still shows the marker and “Turn left” at 0 m. The same post-turn fix on an uninterrupted trip clears the cue and advances the instruction. The Location status composer preserves the compass as-is, and the first recovery evaluation suppresses retirement of the passed maneuver.
- A brief Location pause can drop the final five-second alert entirely. The uninterrupted control emitted it with 3.7 seconds remaining. Recovery on the same fix emitted no alert and accepted the next fix three seconds later beyond the turn, emitting only `PASSED`. Provider recovery marks even a short gap as a long reacquisition, which withholds the normal turn planner from the first fix.

After removing the temporary reproduction, all 17 focused F-Droid and 29 focused Google Play tests passed with no failures or skips. Verification was automated only. No Gradle tasks are running.

```powershell
.\gradlew.bat testFdroidDebugUnitTest --tests '*NavigationRoadOrientationCueTest' --tests '*NavigationReadyRouteNotificationTest' --tests '*AndroidLocationModeNavigationTest' testGplayDebugUnitTest --tests '*NavigationRoadOrientationCueTest' --tests '*NavigationReadyRouteNotificationTest' --tests '*AndroidLocationModeNavigationTest' --tests '*ViBRoCarGuidanceGplayTest' --continue --offline --max-workers 4
```

## Third follow-up review

The user asked for another review of meaningful regressions against `main`. A temporary Robolectric test reproduced an approximate-location recovery regression in both flavors with the Android network provider. Manually pause navigation, allow Android to obtain an updated cached network fix while paused, then resume with no callbacks from the ongoing subscription. The one-shot `getCurrentLocation()` result is accepted through the live callback. Acquisition treats it as the subscription's first accepted fix and schedules recovery after 615 seconds. The app still reports Location as available at the 40-second check. The previous code used the normal 30-second stall window for this request cadence. Keep cached and one-shot fixes usable for guidance and require an actual subscription fix before extending its stall window.

The temporary probe was removed. A clean focused run passed 24 tests in each flavor with no failures or skips. Verification was automated. No Gradle tasks are running.

```powershell
.\gradlew.bat testFdroidDebugUnitTest --tests '*AndroidLocationModeNavigationTest' --tests '*NavigationServiceLocationRecoveryTest' testGplayDebugUnitTest --tests '*AndroidLocationModeNavigationTest' --tests '*NavigationServiceLocationRecoveryTest' --continue --offline --max-workers 4
```

## Fourth follow-up review

Reviewed route continuity, stop and destination arrival, ordinary BRouter road handoffs, and Android Auto state and ownership against `main`. No additional meaningful regressions were confirmed. The previous findings remain open. The targeted automated run passed 36 F-Droid and 58 Google Play tests without failures or skips. No Gradle tasks are running.

```powershell
$reviewFilters = @('--tests','*AndroidLocationModeNavigationTest','--tests','*NavigationArrival*Test','--tests','*NavigationRoundTripArrival*Test','--tests','*RouteStartDivergenceIntegrationTest','--tests','*NativeBeelineRecoveryIntegrationTest')
.\gradlew.bat testFdroidDebugUnitTest @reviewFilters testGplayDebugUnitTest @reviewFilters --tests '*ViBRoCarHostNavigationTest' --tests '*ViBRoCarGuidanceGplayTest' --continue --offline --max-workers 4
```

## Remaining review fixes

The user asked to fix all four open findings. Provider restoration now re-anchors the filter and trip segment separately from the route-position check. A brief restart can process a precise on-route fix through the usual turn planner. Actual long gaps and coarse recovery fixes still require verification. Deferred initial alerts wait for trusted progress and give a due approaching alert priority. The phone and car hide the compass direction cue while Location is unavailable. The Android and Google location adapters deliver one-shot results separately from subscription fixes, so a seed can update guidance without extending the stall deadline.

Six new tests cover the four reproductions and a longer-gap control. The final run passed PMD, debug lint, unsigned release assembly, and both full debug JVM suites. F-Droid ran 2,339 tests and Google Play ran 2,479, with zero failures or skips. Verification was automated only. No Gradle tasks are running. The existing Gradle deprecation notice remains. Local output is in `.codex-temp/location-recovery-final-checks.log`.

```powershell
.\gradlew.bat complexityCheck lintFdroidDebug lintGplayDebug assembleFdroidRelease assembleGplayRelease testFdroidDebugUnitTest testGplayDebugUnitTest --continue --offline --max-workers 4
```

The recorded run also used an ignored temporary Gradle init script at `.codex-temp/location-recovery-forks.gradle` with `maxParallelForks = 2` for test tasks.

## Review after the recovery fixes

The user asked for additional meaningful regressions against `main` in normal use. A temporary Robolectric test reproduced a false stall in both flavors when using Android approximate location. After manual resume, a one-shot callback updates guidance. When the active network subscription delivers the same valid measurement, guidance deduplication drops it before the service can use it as evidence of subscription delivery. The app shows “Waiting for location” at the 40-second check and hides the current guidance, even though the stream has delivered a fix and Android limits the coarse-only cadence to ten minutes. `main` can retry the stream after 30 seconds but continues showing guidance. A fix should let the subscription confirm a matching recent accepted seed without processing it twice or granting a longer deadline to a seed alone. A separate test confirmed that a replacement trip starts with fresh stall state.

Both temporary probes were removed. The final targeted run passed 36 F-Droid and 48 Google Play tests with zero failures or skips. Verification was automated only. No Gradle tasks are running. Local output is in `.codex-temp/location-follow-up-review-coarse.log` and `.codex-temp/location-follow-up-review-checks.log`.

```powershell
$reviewFilters = @('--tests','*AndroidLocationModeNavigationTest','--tests','*NavigationServiceLocationRecoveryTest','--tests','*NavigationReadyRouteNotificationTest','--tests','*NavigationProviderRecoveryGuidanceTest')
.\gradlew.bat testFdroidDebugUnitTest @reviewFilters testGplayDebugUnitTest @reviewFilters --tests '*ViBRoCarGuidanceGplayTest' --continue --offline --max-workers 4
```

## Route-start handoff review

The user asked again for additional meaningful regressions against `main` in normal use. A temporary route-state JVM test reproduced a missed first turn when BRouter finishes calculating during a pause and the user joins the road from the route-start beeline after resuming. The handoff calls `buildInitialTurnEventIfNeeded`, which skips a deferred turn, and returns before the regular evaluator can resolve it. The control emitted an initial alert with 11.1 meters left at the handoff. The paused case emitted no alert there and only `PASSED` three seconds later, which produces no notification. The main branch initializes the handoff without the deferral flag. Preserve alert precedence while evaluating the first trusted road fix at this handoff.

Both flavors reproduced the issue. The probe was removed and the targeted run passed 27 tests per flavor without failures or skips. Verification was automated only and no Gradle tasks are running. Local output is in `.codex-temp/location-approach-review-probe.log` and `.codex-temp/location-approach-review-checks.log`.

```powershell
$handoffFilters = @('--tests','*NavigationRouteStartApproachStateTest','--tests','*RouteStartDivergenceIntegrationTest','--tests','*NavigationReadyRouteNotificationTest','--tests','*NavigationProviderRecoveryGuidanceTest','--tests','*NativeBeelineRecoveryIntegrationTest')
.\gradlew.bat testFdroidDebugUnitTest @handoffFilters testGplayDebugUnitTest @handoffFilters --offline --continue --max-workers 4
```

## Background and trip continuity review

Reviewed background recovery, notification lifecycle, trip motion and GPX continuity, and simulation against `main` for further regressions in ordinary use. No additional meaningful regressions were confirmed. The previously reported approximate-location false stall and route-start turn alert remain open.

The targeted run passed 62 F-Droid and 78 Google Play tests without failures or skips. Verification was automated only. No Gradle tasks are running. Local output is in `.codex-temp/location-background-review-checks.log`.

```powershell
$backgroundReviewFilters = @('--tests','*AndroidLocationModeNavigationTest','--tests','*NavigationServiceLocationRecoveryTest','--tests','*NavigationServiceUiVisibilityTest','--tests','*NavigationForeground*Test','--tests','*NavigationTripMotionExpiryTest','--tests','*NavigationStationarySleepTripStatsTest','--tests','*NavigationSessionGpxExportTest','--tests','*NavigationServiceSimulationTest')
.\gradlew.bat testFdroidDebugUnitTest @backgroundReviewFilters testGplayDebugUnitTest @backgroundReviewFilters --tests '*ViBRoCarHostNavigationTest' --tests '*AndroidCarNavigationNotificationsGplayTest' --tests '*AndroidAutoGuidanceNotificationsTest' --offline --continue --max-workers 4
```

## Fixes for the two remaining findings

The user asked to fix both open findings. A duplicate subscription callback can now confirm the cadence of the active Android network subscription if the system delivers the exact recent measurement already accepted for guidance. The duplicate leaves the filter, route, trip statistics and receipt time of the last accepted fix intact. When a route applied during pause first joins the road, the existing progress planner now chooses any due alert before the initial turn fallback. Outgoing beeline selection and the normal handoff interval still apply.

Five focused regression tests cover both fixes. The final run passed PMD, debug lint, unsigned release assembly, and the complete debug JVM suites with no failures or skips. F-Droid ran 2,344 tests and Google Play ran 2,484. Verification was automated only. No Gradle tasks are running. Local output is in `.codex-temp/location-follow-up-fixes-final.log`.

```powershell
.\gradlew.bat complexityCheck lintFdroidDebug lintGplayDebug assembleFdroidRelease assembleGplayRelease testFdroidDebugUnitTest testGplayDebugUnitTest --continue --offline --max-workers 4
```

The recorded run also used the ignored `.codex-temp/location-recovery-forks.gradle` init script with `maxParallelForks = 2` for test tasks.

## Native beeline handoff review

The user requested another review against `main` for meaningful regressions in ordinary navigation. A temporary JVM test reproduced a duplicate turn alert in both flavors. When a route with an initial BRouter beeline is applied during pause, joining the road can announce an imminent turn without resolving the deferred initial announcement. The first road fix emitted an imminent alert at 20.0 m and 4.4 s remaining. One second later the next road fix emitted an initial alert for the same turn at 15.6 m and 2.6 s remaining. The unpaused control emitted only the imminent alert. The native beeline completion path returns the normal planner's events without resolving the deferred initial alert. A fix should consume the deferral when a turn is announced at the handoff, while holding road guidance for any following active beeline.

The probe was removed. The focused run passed 59 F-Droid and 81 Google Play JVM tests with zero failures or skips. Verification was automated. Gradle finished. Local output is in `.codex-temp/location-native-handoff-review-probe.log` and `.codex-temp/location-native-handoff-review-checks.log`.

```powershell
$reviewFilters = @('--tests','*AndroidLocationModeNavigationTest','--tests','*NavigationServiceLocationRecoveryTest','--tests','*NavigationReadyRouteNotificationTest','--tests','*NavigationProviderRecoveryGuidanceTest','--tests','*NavigationRouteStartApproachStateTest','--tests','*NavigationRouteBeelineStateTest','--tests','*NativeBeelineRecoveryIntegrationTest')
.\gradlew.bat testFdroidDebugUnitTest @reviewFilters testGplayDebugUnitTest @reviewFilters --tests '*ViBRoCarGuidanceGplayTest' --tests '*ViBRoCarHostNavigationTest' --offline --continue --max-workers 4
```

## Final turn alert timing after Location recovery

The user requested further review of meaningful regressions in ordinary navigation. A temporary JVM test reproduced a missed final turn alert in both flavors on an already-loaded cycling route. The preparatory alert had already played. The uninterrupted control used measured forward progress to announce the final turn at 21.1 m and 2.8 s remaining. After a brief Location pause, the first accurate recovery fix was accepted and the turn planner ran, but the live ETA history had been reinitialized. The route model overestimated the time to the turn. The next fix at the normal three-second interval was past the turn and the trip continued without a final alert. A control rerun with a 12 km/h route estimate and 27 km/h reported speed reproduced the same result.

The earlier short-gap fix allows the planner to run on the first precise recovery fix. This finding concerns the time estimate available to that planner. Keep the route verification and trip-segment rules while restoring a timely alert when reliable fresh speed and on-route position support it.

The reproduction ran through both debug Gradle test tasks after online dependency resolution. Its assertion failed only on the recovery case. The temporary test was removed. All 65 existing focused JVM tests per flavor passed when run directly with JUnit against the Gradle-compiled classes. The classes were `NavigationProviderRecoveryGuidanceTest`, `NavigationRouteEtaHistoryTest`, `TurnEventPlannerTest`, `NavigationReadyRouteNotificationTest`, and `NavigationServiceLocationRecoveryTest`. Verification was automated. Gradle finished. Reproduction output is in `.codex-temp/location-recovery-timing-review-online.log`.

## Session reopen and route status review

Reviewed reopening an existing trip from the phone and Android Auto, the foreground notification lifecycle, route-error presentation during ordinary signal loss, and navigation startup against `main`. No additional meaningful regressions were confirmed. The native beeline duplicate alert and the missed final alert after Location recovery remain open.

The focused Gradle run passed 48 F-Droid and 72 Google Play JVM tests with zero failures or skips. Verification was automated. Gradle finished. Local output is in `.codex-temp/location-reopen-review-checks.log`.

```powershell
$reviewFilters = @('--tests','*AndroidLocationModeNavigationTest','--tests','*NavigationServiceUiVisibilityTest','--tests','*NavigationForegroundCoordinatorTest','--tests','*NavigationStartupCoordinatorTest','--tests','*NavigationSessionRouteStateDisplayTest')
.\gradlew.bat testFdroidDebugUnitTest @reviewFilters testGplayDebugUnitTest @reviewFilters --tests '*ViBRoCarGuidanceGplayTest' --tests '*ViBRoCarScreenLifecycleTest' --tests '*ViBRoCarHostNavigationTest' --offline --continue --max-workers 4
```

## Fixes for the two remaining turn alerts

The user asked to fix both open findings. The implementation uses a fresh, confident speed reading for turn timing on the first precise road fix after brief Location recovery. Motion confirmation, trip segments and long-gap route verification retain their existing evidence rules. When completing a BRouter beeline onto the road, the current maneuver alert resolves the deferred route announcement. Following beelines keep road alerts on hold.

Verification was automated. The full run passed PMD, debug lint, unsigned release assembly, and both debug JVM suites. F-Droid ran 2,347 tests and Google Play ran 2,487, with zero failures or skips. Gradle finished and reported the existing deprecation notice. Local output is in `.codex-temp/location-turn-fixes-final.log`.

```powershell
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle complexityCheck lintFdroidDebug lintGplayDebug assembleFdroidRelease assembleGplayRelease testFdroidDebugUnitTest testGplayDebugUnitTest --continue --max-workers 4
```

The ignored init script sets `maxParallelForks = 2` for test tasks.

## Turn timing when the recovery fix lacks speed confidence

The user requested another review against `main` for meaningful regressions in normal navigation. Two temporary JVM probes reproduced the same remaining problem in both flavors. A brief Location pause clears the route ETA history. When the first accurate on-route fix supplies position only or reports speed without its uncertainty, guidance falls back to the route model. The uninterrupted controls posted the final alert with 4.4 seconds remaining for position-only fused fixes at running pace and 2.8 seconds remaining for a cycling fix with speed but without speed uncertainty. In the corresponding recovery runs, the first fix resumed guidance and the next fix was beyond the turn without a final alert.

If a fix is requested, preserve the trip segmentation and long-gap verification, and keep a suitably bounded source of turn-timing evidence through a brief interruption. Cover both optional speed-field combinations through the accepted-fix path. No production code was changed. The temporary test changes were removed, with a copy in the ignored `.codex-temp/location-position-only-alert-probe.patch`. Both probes were verified using JUnit against the Gradle-compiled F-Droid and Google Play classes. To repeat them, apply the patch locally, run both debug unit test tasks with `--tests '*NavigationProviderRecoveryGuidanceTest.reviewProbe*'` for each task, then reverse the patch. Verification is automated only.

After the probes were removed, 65 focused F-Droid and 77 focused Google Play JVM tests passed with no failures or skips. Gradle finished. Local output is in `.codex-temp/location-position-only-alert-review-checks.log`.

```powershell
$reviewFilters = @('--tests','*AndroidLocationModeNavigationTest','--tests','*NavigationProviderRecoveryGuidanceTest','--tests','*NavigationRouteEtaHistoryTest','--tests','*NavigationRouteStartApproachStateTest','--tests','*NavigationRouteBeelineStateTest','--tests','*NavigationServiceLocationRecoveryTest')
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle testFdroidDebugUnitTest @reviewFilters testGplayDebugUnitTest @reviewFilters --tests '*ViBRoCarGuidanceGplayTest' --continue --offline --max-workers 4
```

## Turn alert while riding away after Location recovery

The user requested further review of meaningful regressions. A temporary JVM probe reproduced an incorrect final turn alert in each flavor when a cyclist turned around near an upcoming junction during a brief Location interruption. The first recovery fix arrived six seconds after the last accepted fix. It put the rider 31.7 m from the turn, farther away than the previous fix. It reported 7 m/s, 18 m horizontal uncertainty and a westbound bearing with 3-degree uncertainty on an eastbound route. Recovery announced the turn as imminent with 4.5 seconds remaining. The uninterrupted control stayed quiet on the same fix.

The recovery speed override treats the reported ground speed as forward progress. The normal deviation policy ignores bearing for positions above 15 m uncertainty, while the recovery override can run up to the 25 m route-start accuracy threshold. If a fix is requested, keep the short-gap timing benefit for riders moving toward the turn and withhold the override when credible course evidence contradicts forward motion. This finding is separate from missed alerts on fixes without speed confidence.

No production code was changed. The probe source is in the ignored `.codex-temp/location-reverse-review/NavigationProviderRecoveryGuidanceTest.java` and ran via JUnit against both flavors' Gradle-compiled classes. To repeat with Gradle, temporarily copy it over its matching test source and run both debug unit test tasks with `--tests '*NavigationProviderRecoveryGuidanceTest.reviewProbeRecoveryDoesNotAnnounceTurnBehindTheRider'` for each task. The unchanged branch passed 60 focused F-Droid tests and 84 Google Play tests with no failures or skips. Verification was automated only. Gradle finished. Local output is in `.codex-temp/location-additional-branch-review.log`.

```powershell
$extraReviewFilters = @('--tests','*AndroidLocationModeNavigationTest','--tests','*NavigationServiceLocationRecoveryTest','--tests','*NavigationLocationControllerProviderModeTest','--tests','*NavigationForeground*Test','--tests','*NavigationSpeechForegroundControllerTest','--tests','*StraightLineQualityRecoveryTest','--tests','*NavigationSessionGpxExportTest','--tests','*NavigationTripMotionExpiryTest')
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle testFdroidDebugUnitTest @extraReviewFilters testGplayDebugUnitTest @extraReviewFilters --tests '*ViBRoCarHostNavigationTest' --tests '*ViBRoCarGuidanceGplayTest' --tests '*AndroidCarNavigationNotificationsGplayTest' --continue --offline --max-workers 4
```

## First precise GPS fix after a coarse network fix

The user requested further review of meaningful regressions. A temporary JVM probe reproduced a missed final alert in both flavors when the Android network provider delivered a coarse fix before GPS during a brief Location restart. The 80 m network fix resumed the trip. The first precise GPS fix arrived one second later with reliable speed, was accepted, and emitted no final alert. The next fix was already beyond the turn. The uninterrupted control received the same callbacks and alerted at 2.8 seconds. Recovery directly to the same precise GPS fix alerted at 3.0 seconds.

The coarse fix correctly defers route-position guidance but also clears the provider recovery flag. That ends eligibility for the short-gap turn-timing override before the first precise GPS fix. If a fix is requested, separate trip resumption and segmentation from the bounded timing recovery window. Preserve the approximate-only resume behavior and the normal direction and long-gap checks.

The probe source is in the ignored `.codex-temp/location-network-first-review/NavigationProviderRecoveryGuidanceTest.java`. It ran via JUnit against the Gradle-compiled F-Droid and Google Play classes. To repeat with Gradle, temporarily copy it over its matching test source, run both debug unit test tasks with `--tests '*NavigationProviderRecoveryGuidanceTest.reviewProbeFirstPreciseFixAfterNetworkRecoveryCanIssueFinalAlert'` for each task, and restore the existing source. No production code was changed. The focused run passed 55 F-Droid and 65 Google Play tests with no failures or skips. Verification was automated only. Gradle finished. Local output is in `.codex-temp/location-network-first-review-checks.log`.

```powershell
$handoverReviewFilters = @('--tests','*LocationProviderHandoverTest','--tests','*AndroidLocationProviderAccessTest','--tests','*AndroidLocationModeNavigationTest','--tests','*NavigationProviderRecoveryGuidanceTest','--tests','*NavigationReadyRouteNotificationTest','--tests','*NavigationArrivalLifecycleTest','--tests','*NavigationBeelineArrivalOrderingTest','--tests','*NavigationRouteBeelineStateTest','--tests','*NavigationServiceSimulationTest')
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle testFdroidDebugUnitTest @handoverReviewFilters testGplayDebugUnitTest @handoverReviewFilters --tests '*ViBRoCarHostNavigationTest' --continue --offline --max-workers 4
```

## Arrival and trip recording review

The user requested further review of meaningful regressions. Checked intermediate and final arrival, round-trip completion, GPX export and trip motion accounting. No additional meaningful regressions were confirmed. The three recent turn alert findings remain open.

Two temporary JVM probes verified that automatic Location recovery preserves a confirmed intermediate stop without repeating its alert, and that switching off Location during stationary sleep preserves sleep time up to cancellation without adding time or distance during the outage. Both probes passed in both flavors. Their source is in the ignored `.codex-temp/location-continuity-review` directory. The focused run passed 56 F-Droid and 66 Google Play tests without failures or skips. Verification was automated only. Gradle finished. Local output is in `.codex-temp/location-arrival-trip-review.log`.

```powershell
$continuityReviewFilters = @('--tests','*AndroidLocationModeNavigationTest','--tests','*NavigationArrival*Test','--tests','*NavigationRoundTripArrival*Test','--tests','*NavigationBeelineArrivalOrderingTest','--tests','*NavigationStationarySleepTripStatsTest','--tests','*NavigationTripMotionExpiryTest','--tests','*NavigationSessionGpxExportTest','--tests','*NavigationRouteGpxFixDiagnosticsTest','--tests','*NavigationStopGpxAutoSaveTest')
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle testFdroidDebugUnitTest @continuityReviewFilters testGplayDebugUnitTest @continuityReviewFilters --tests '*ViBRoCarHostNavigationTest' --continue --offline --max-workers 4
```

## Fixes for all three recovery turn alerts

The user asked to fix all three open findings. `NavigationLocationReacquisitionTracker` keeps a separate turn timing window until the first fresh precise fix or 15 seconds after receipt of the last accepted pre-interruption fix. A coarse network fix can resume and re-anchor the trip while GPS is acquiring. `NavigationRouteEtaHistory` preserves one recent confirmed moving road sample across the automatic pause for `NavigationTurnRecoveryTiming`. The sample can corroborate plausible same-provider forward progress when the recovery fix has position only or reports speed without its uncertainty. A trusted opposing bearing or displacement beyond combined position error holds the turn planner on that recovery fix. Route and session replacement clear the preserved sample. Live ETA history, trip accounting, arrived stops, and long-gap route validation use their normal evidence rules.

Five new test cases cover the reproduced inputs and rejection of stale, cross-provider, stationary or insufficient positional evidence. The first focused run exposed filtered position lag in the position-only case and PMD limits. The bounded positional estimate now accounts for the anchor's uncertainty, and the timing policy and recovery deadline have focused owners. The final automated run passed PMD, lint for both debug flavors, and 135 F-Droid plus 157 Google Play tests with no failures or skips. Gradle finished and reported its existing deprecation notice. Local output is in `.codex-temp/location-turn-recovery-all-fixes-final.log`.

```powershell
$turnFixFinalFilters = @('--tests','*NavigationProviderRecoveryGuidanceTest','--tests','*NavigationRouteEtaHistoryTest','--tests','*TurnEventPlannerTest','--tests','*NavigationReadyRouteNotificationTest','--tests','*AndroidLocationModeNavigationTest','--tests','*NavigationServiceLocationRecoveryTest','--tests','*LocationProviderHandoverTest','--tests','*NavigationRouteStartApproachStateTest','--tests','*NavigationRouteBeelineStateTest','--tests','*NavigationBeelineHeadingHandoffTest','--tests','*RouteStartDivergenceIntegrationTest','--tests','*NavigationArrivalLifecycleTest','--tests','*NavigationStationarySleepTripStatsTest','--tests','*NavigationTripMotionExpiryTest')
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle complexityCheck lintFdroidDebug lintGplayDebug testFdroidDebugUnitTest @turnFixFinalFilters testGplayDebugUnitTest @turnFixFinalFilters --tests '*ViBRoCarGuidanceGplayTest' --tests '*ViBRoCarHostNavigationTest' --continue --offline --max-workers 4
```

## Passed turn after Location recovery

The user requested further review of meaningful regressions in ordinary navigation. A temporary JVM probe reproduced a stale maneuver in both flavors. The first accepted fix after Location returned arrived five seconds after the previous fix and placed the rider 23 m past a right-angle junction with 18 m horizontal accuracy. Its course still pointed along the incoming road. The uninterrupted control cleared the turn on that fix. The recovery path showed “Turn left” at 0 m because `NavigationRouteEvaluator` uses the opposing-course check to gate both approaching alerts and advancement past a maneuver. If a fix is requested, let credible forward route progress retire a passed turn while retaining the check against announcing a new turn when riding away.

The temporary test was removed from the source tree. Its source and results are in the ignored `.codex-temp/location-junction-review` directory. To reproduce it, copy `AdditionalLocationReviewProbeTest.java` to `app/src/test/java/vibro/navigator/nav/session/`, run both debug JVM test tasks with `--tests '*AdditionalLocationReviewProbeTest.passingASharpTurnDuringRecoveryClearsItsCueOnTheFirstFix'` for each task, then remove the copied source. Both full debug JVM suites passed with zero failures or skips after removing the probe. F-Droid ran 2,352 tests and Google Play ran 2,492. Verification was automated only. Gradle finished and reported its existing deprecation notice. Local output is in `.codex-temp/location-junction-review-checks.log`.

```powershell
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle testFdroidDebugUnitTest testGplayDebugUnitTest --continue --offline --max-workers 4
```


## Final turn alert after an early recovery fix

The user requested further review of meaningful regressions in ordinary navigation. Two temporary JVM probes reproduced a missed final alert in both flavors after a brief Location interruption. In the first, the 20 m network fix resumed the trip without a speed reading. A GPS fix one second later reported reliable speed. In the second, the first GPS fix had 3 m horizontal accuracy and reported speed without its uncertainty. A GPS fix three seconds later reported reliable speed. The uninterrupted controls announced the turn with 2.8 and 2.2 seconds left respectively. Both recovery trips passed the turn without the final alert. Recovery directly to the later GPS fix emitted the alert in both examples.

The recovery window is consumed when the first fresh fix meets the route-start position accuracy threshold, before checking if the normal route ETA has enough motion evidence. A subsequent fix can therefore fall back to the slower route model even when it reports reliable speed within the window. If fixed, preserve the bounded timing support until the ordinary route ETA can take over, applying the existing checks for contradictory travel direction.

The temporary tests were removed. The source and XML results are in the ignored `.codex-temp/location-followup-first-precise-review` directory. To reproduce, copy `FollowupLocationRecoveryProbeTest.java` to `app/src/test/java/vibro/navigator/nav/session/` and run each debug JVM task with both `--tests '*FollowupLocationRecoveryProbeTest.secondGpsFixCanTimeATurnWhenTheFirstFixCouldNot'` and `--tests '*FollowupLocationRecoveryProbeTest.preciseButSpeedlessNetworkFixDoesNotConsumeRecoveryTiming'`. Remove the copied source before running the existing suites. The targeted run passed 104 F-Droid and 126 Google Play tests with no failures or skips. Verification was automated only. Gradle finished. Local output is in `.codex-temp/location-followup-first-precise-review-checks.log`.

```powershell
$reviewFilters = @('--tests','*NavigationProviderRecoveryGuidanceTest','--tests','*NavigationRouteEtaHistoryTest','--tests','*TurnEventPlannerTest','--tests','*NavigationReadyRouteNotificationTest','--tests','*AndroidLocationModeNavigationTest','--tests','*NavigationServiceLocationRecoveryTest','--tests','*LocationProviderHandoverTest','--tests','*NavigationRouteStartApproachStateTest','--tests','*NavigationRouteBeelineStateTest')
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle testFdroidDebugUnitTest @reviewFilters testGplayDebugUnitTest @reviewFilters --tests '*ViBRoCarGuidanceGplayTest' --tests '*ViBRoCarHostNavigationTest' --continue --offline --max-workers 4
```


## Normal navigation follow-up review

The user requested further checks for meaningful regressions against `main`. Reviewed manual and automatic pause ownership, acquisition after Location returns, ordinary signal loss, foreground notifications and speech, wrong-route recalculation, and road guidance handoffs from a beeline. Also checked Android Auto guidance and app-local simulation. No additional meaningful regressions were confirmed. The passed-turn and early-fix turn timing findings remain open.

The targeted JVM run passed 80 F-Droid and 104 Google Play tests with no failures or skips. Verification was automated only. Gradle finished. Local output is in `.codex-temp/location-normal-flow-review-checks.log`.

```powershell
$reviewFilters = @('--tests','*AndroidLocationModeNavigationTest','--tests','*NavigationServiceLocationRecoveryTest','--tests','*NavigationServiceUiVisibilityTest','--tests','*NavigationForeground*Test','--tests','*NavigationSpeechForegroundControllerTest','--tests','*NavigationSpeculativeRouteReuseTest','--tests','*NavigationSessionRouteStateDeviationTest','--tests','*NavigationRouteDeviationHandlerTest','--tests','*RouteStartDivergenceIntegrationTest','--tests','*NativeBeelineRecoveryIntegrationTest','--tests','*NavigationServiceSimulationTest','--tests','*NavigationStationarySleepTripStatsTest')
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle testFdroidDebugUnitTest @reviewFilters testGplayDebugUnitTest @reviewFilters --tests '*ViBRoCarGuidanceGplayTest' --tests '*ViBRoCarHostNavigationTest' --tests '*AndroidCarNavigationNotificationsGplayTest' --continue --offline --max-workers 4
```


## Fixes for passed-turn and early-fix recovery

The user requested fixes for both open regressions with automated verification. Stable forward progress beyond the combined uncertainty of same-provider fixes can retire a passed maneuver when the recovery bearing disagrees. The planner holds approaching and deferred initial alerts on that fix and preserves their pending flags. The recovery timing window remains tied to the last accepted pre-interruption fix. Ordinary along-route speed closes the fallback, so a later loss of motion confidence cannot revive it. Recovery speed stays separate from live ETA history and trip accounting.

All three reproduced cases failed on the previous production code. The final focused run covered the first turn after a junction, the missed alert with both provider sequences, the original deadline, and the handoff back to ordinary timing. The full automated run passed PMD, debug lint, unsigned release assembly, and both debug JVM suites with zero failures or skips. F-Droid ran 2,356 tests and Google Play ran 2,496. Gradle finished and reported its existing deprecation notice. Local output is in `.codex-temp/location-final-two-verification.log`.

```powershell
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle complexityCheck lintFdroidDebug lintGplayDebug assembleFdroidRelease assembleGplayRelease testFdroidDebugUnitTest testGplayDebugUnitTest --continue --offline --max-workers 4
```

## Review of precise GPS recovery after a turn

The user requested further review against `main` for meaningful regressions in normal navigation. A temporary JVM probe reproduced one remaining passed-turn regression in both flavors. After a brief Location interruption, the first GPS fix arrived five seconds after the last accepted fix. It placed the rider 23 m past a right-angle junction, reported 5 m horizontal accuracy, and still carried the incoming bearing. The recovery path showed “Turn left” at 0 m. The uninterrupted control cleared the turn on that fix.

At this accuracy the normal deviation handler treats the old bearing as a mismatch. Automatic pause has cleared the regular direction history, so the handler holds progress before the turn recovery code can use the preserved same-provider anchor. The existing 18 m recovery test exercises the later recovery check because the deviation handler ignores bearing at that accuracy. If a fix is requested, allow corroborated forward passage through the initial bearing hold while preserving the gate on new alerts and the existing deviation and arrival checks.

The temporary test was removed from the source tree. Its source, XML results, and Gradle logs are in the ignored `.codex-temp/location-precise-junction-review` directory. To reproduce, copy `PreciseJunctionReviewProbeTest.java` to `app/src/test/java/vibro/navigator/nav/session/`, run both debug JVM test tasks with `--tests '*PreciseJunctionReviewProbeTest.passingASharpTurnDuringRecoveryClearsItsCueOnTheFirstFix'` for each task, and remove the copied source. The targeted check below passed 126 F-Droid and 148 Google Play tests with no failures or skips. Verification was automated only. Gradle finished and reported its existing deprecation notice.

```powershell
$reviewFilters = @('--tests','*AndroidLocationModeNavigationTest','--tests','*NavigationProviderRecoveryGuidanceTest','--tests','*NavigationRouteEtaHistoryTest','--tests','*TurnEventPlannerTest','--tests','*NavigationRouteDeviationHandlerTest','--tests','*NavigationReadyRouteNotificationTest','--tests','*NavigationServiceLocationRecoveryTest','--tests','*LocationProviderHandoverTest','--tests','*NavigationRouteStartApproachStateTest','--tests','*NavigationRouteBeelineStateTest','--tests','*NavigationArrivalLifecycleTest','--tests','*NavigationServiceSimulationTest','--tests','*NavigationStationarySleepTripStatsTest')
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle testFdroidDebugUnitTest @reviewFilters testGplayDebugUnitTest @reviewFilters --tests '*ViBRoCarGuidanceGplayTest' --tests '*ViBRoCarHostNavigationTest' --continue --offline --max-workers 4
```

## Review of final turn timing after a beeline

The user asked for other meaningful regressions against `main`. A temporary session-level JVM probe reproduced a missed final turn alert in each flavor on an already-loaded BRouter route. A runner followed a beeline to the road using position-only fixes. The first turn was 12.2 m into the road. The uninterrupted control announced the final turn with 3.8 seconds remaining. After a four-second gap between accepted fixes that included a Location pause, the equivalent handoff issued only the preparatory alert with a 15-second estimate. The next fix five seconds later was past the turn and did not produce the final alert.

The recovery fix resets the motion filter, so the first position-only fix has no displacement-based speed. Beeline completion returns before the routed recovery timing path and the road ETA history has no anchor from the beeline. If a fix is requested, retain enough fresh, same-provider movement evidence for the handoff's turn timing while keeping it separate from live road ETA and trip accounting. Preserve arrival confirmation and the gates on guidance while a beeline remains active. The precise-GPS passed-turn finding above remains open.

The temporary probe was removed. Its source, XML results, and logs are in the ignored `.codex-temp/location-beeline-timing-review` directory. To reproduce, copy `BeelineTimingReviewProbeTest.java` to `app/src/test/java/vibro/navigator/nav/session/`, run both debug JVM test tasks with `--tests '*BeelineTimingReviewProbeTest.roadHandoffAfterRecoveryCanAlertForTheFirstTurn'` for each task, and remove the copied source. The targeted check below passed 137 F-Droid and 159 Google Play tests with no failures or skips. Verification was automated only. Gradle finished and reported its existing deprecation notice.

```powershell
$reviewFilters = @('--tests','*AndroidLocationModeNavigationTest','--tests','*NavigationServiceLocationRecoveryTest','--tests','*NavigationProviderRecoveryGuidanceTest','--tests','*NavigationRouteEtaHistoryTest','--tests','*TurnEventPlannerTest','--tests','*NavigationReadyRouteNotificationTest','--tests','*NavigationRouteStartApproachStateTest','--tests','*NavigationRouteBeelineStateTest','--tests','*NativeBeelineRecoveryIntegrationTest','--tests','*RouteStartDivergenceIntegrationTest','--tests','*NavigationBeelineHeadingHandoffTest','--tests','*NavigationBeelineArrivalOrderingTest','--tests','*NavigationArrivalLifecycleTest','--tests','*StraightLineQualityRecoveryTest','--tests','*NavigationSessionGpxExportTest','--tests','*NavigationStationarySleepTripStatsTest')
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle testFdroidDebugUnitTest @reviewFilters testGplayDebugUnitTest @reviewFilters --tests '*ViBRoCarGuidanceGplayTest' --tests '*ViBRoCarHostNavigationTest' --continue --offline --max-workers 4
```

## Trip continuity and signal-loss follow-up

The user asked for other meaningful regressions in normal navigation. Reviewed against `main` how the service recovers from ordinary signal loss, restores a paused trip, retains reached and skipped stops, preserves GPX and trip motion accounting, and publishes state to the phone and Android Auto. No additional meaningful regressions were confirmed. The precise-GPS passed-turn and beeline final-alert findings remain open.

The full debug JVM suites passed. F-Droid ran 2,356 tests and Google Play ran 2,496, with no failures or skips. Verification was automated only. Gradle finished. Local output is in `.codex-temp/location-continuity-followup-review.log`.

```powershell
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle testFdroidDebugUnitTest testGplayDebugUnitTest --continue --offline --max-workers 4
```

## Fixes for precise GPS passage and beeline timing

The user asked to fix both remaining findings, using automated verification. The deviation check now identifies a hold caused by conflicting bearing without confirmed direction. During brief recovery, a fresh corridor match and credible same-provider forward progress can retire a passed turn during that hold. The planner still holds alerts for upcoming turns until their evidence is usable.

The beeline timing path records recent approach movement for the active target and preserves its last supported sample through pause. A fresh same-provider fix must close the remaining distance beyond combined position uncertainty at a plausible rate to use the estimate for the first road-turn alert. The estimate belongs to turn planning. The normal arrival, motion, trip and live ETA rules apply, and a completed or skipped beeline cannot provide timing to a later target.

Both reported cases failed before the production edits. The focused run passed 101 tests per flavor, including both reproductions and the cross-provider control. The final automated run passed PMD, debug lint, unsigned release assembly and both full debug JVM suites. F-Droid ran 2,359 tests and Google Play ran 2,499, with no failures or skips. Gradle finished. No device testing was performed. Local output is in `.codex-temp/location-two-handoffs-final.log`.

```powershell
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle complexityCheck lintFdroidDebug lintGplayDebug assembleFdroidRelease assembleGplayRelease testFdroidDebugUnitTest testGplayDebugUnitTest --continue --offline --max-workers 4
```

## Review of position-only recovery at cycling pace

The user requested further review against `main` for meaningful regressions in normal navigation. A temporary session-level JVM probe reproduced a missed final turn alert in each flavor on an already-loaded cycling route. The rider accelerated from about 9 to 15 km/h before a junction while receiving 3 m fused fixes with no speed field. The first accepted fix after a brief Location pause was four seconds after the last accepted fix. The uninterrupted control announced the final turn with 4.5 seconds and 21.8 m remaining. The recovery path resumed without an alert and the next fix, five seconds later, emitted only `PASSED`.

`NavigationTurnRecoveryTiming` limits position-only estimates to 3 m/s, including when recent same-provider route progress supports a plausible cycling speed. At 18.8 m remaining this cap cannot produce a five-second alert. If a fix is requested, preserve bounded pre-pause motion evidence for this case and keep it separate from live ETA and trip accounting.

The temporary test was removed from the source tree. Its patch and XML results are in the ignored `.codex-temp/location-position-only-cycling-review` directory. To reproduce, apply `position-only-cycling-probe.patch` locally and run `testFdroidDebugUnitTest --tests '*NavigationProviderRecoveryGuidanceTest.reviewProbePositionOnlyFusedCyclingTurnAfterBriefPause'` and `testGplayDebugUnitTest` with the same filter. Reverse the patch after the reproduction. Verification was automated only.

The focused checks cover pause and resume, location acquisition, road and beeline handoffs, turn scheduling, arrival, simulation, stationary sleep, and Android Auto. No other meaningful regressions were confirmed. After removing the probe, 123 F-Droid tests and 145 Google Play tests passed with no failures or skips. The full rerun was canceled in favor of the focused checks. No Gradle tasks are running. Local output is in `.codex-temp/location-position-only-cycling-review-focused.log`.

```powershell
$reviewFilters = @('--tests','*AndroidLocationModeNavigationTest','--tests','*NavigationServiceLocationRecoveryTest','--tests','*NavigationProviderRecoveryGuidanceTest','--tests','*NavigationRouteEtaHistoryTest','--tests','*TurnEventPlannerTest','--tests','*NavigationReadyRouteNotificationTest','--tests','*NavigationRouteStartApproachStateTest','--tests','*NavigationRouteBeelineStateTest','--tests','*NativeBeelineRecoveryIntegrationTest','--tests','*NavigationArrivalLifecycleTest','--tests','*NavigationServiceSimulationTest','--tests','*NavigationStationarySleepTripStatsTest')
.\gradlew.bat testFdroidDebugUnitTest @reviewFilters testGplayDebugUnitTest @reviewFilters --tests '*ViBRoCarGuidanceGplayTest' --tests '*ViBRoCarHostNavigationTest' --continue --offline --max-workers 4
```

## Review of consecutive junctions after Location recovery

The user requested further review against `main` for meaningful regressions in normal navigation. A temporary session-level JVM probe reproduced a missed second turn alert in each flavor on an already-loaded cycling route with two junctions 42 m apart. The first accepted fix after a brief Location pause was five seconds after the last accepted fix. It had 5 m horizontal accuracy and put the rider 24 m past the first turn and 18 m before the second. It reported reliable speed and still carried the incoming bearing. The uninterrupted control retired the first turn and announced the second with 2.6 seconds left. The recovery path retired the first turn but withheld the second alert. The next accepted fix was past the second turn and emitted only `PASSED`.

`NavigationRouteEvaluator` uses preserved forward progress to allow passage during a bearing hold, but requires the regular deviation check to accept the sample before allowing alerts. That check no longer has the pre-pause direction history. If a fix is requested, distinguish an incoming bearing that lags a turn supported by credible on-route progress from evidence that the rider is moving away. The previously reported position-only cycling alert remains open.

The temporary test was removed from the source tree. Its patch, XML results, and output are in the ignored `.codex-temp/location-consecutive-junctions-review` directory. To reproduce, apply `consecutive-junctions-probe.patch` locally and run `testFdroidDebugUnitTest --tests '*NavigationProviderRecoveryGuidanceTest.reviewProbeRecoveredRiderGetsTheNextTurnAtConsecutiveJunctions'` and `testGplayDebugUnitTest` with the same filter. Reverse the patch after the reproduction. Verification was automated only.

After removing the probe, 119 focused F-Droid tests and 143 focused Google Play tests passed with no failures or skips. Reviewed location acquisition and stall recovery, guidance and turn timing, foreground speech and notifications, and Android Auto state and lifecycle. No other meaningful regressions were confirmed. No Gradle tasks are running. Local output is in `.codex-temp/location-consecutive-junctions-review-focused.log`.

```powershell
$reviewFilters = @('--tests','*NavigationProviderRecoveryGuidanceTest','--tests','*NavigationRouteDeviationHandlerTest','--tests','*TurnEventPlannerTest','--tests','*NavigationRouteEtaHistoryTest','--tests','*NavigationReadyRouteNotificationTest','--tests','*AndroidLocationModeNavigationTest','--tests','*LocationProviderHandoverTest','--tests','*NavigationServiceLocationRecoveryTest','--tests','*NavigationServiceUiVisibilityTest','--tests','*NavigationForeground*Test','--tests','*NavigationSpeechForegroundControllerTest','--tests','*NavigationGpsStatusResourcesRobolectricTest')
.\gradlew.bat testFdroidDebugUnitTest @reviewFilters testGplayDebugUnitTest @reviewFilters --tests '*ViBRoCarGuidanceGplayTest' --tests '*ViBRoCarHostNavigationTest' --tests '*ViBRoCarScreenLifecycleTest' --continue --offline --max-workers 4
```

## Follow-up review of signal loss, route continuity, and display

Reviewed routine physical-location loss and recovery, use of approximate fixes, stationary sleep, trip and GPX continuity, route notices, arrivals, and phone and Android Auto guidance against `main`. No additional meaningful regressions were confirmed. The two turn-alert findings above remain open. No production changes were made.

The focused automated run passed 92 F-Droid tests and 123 Google Play tests with no failures or skips. No Gradle tasks are running. Local output is in `.codex-temp/location-continuity-display-additional-review.log`.

```powershell
$reviewFilters = @('--tests','*AndroidLocationModeNavigationTest','--tests','*AndroidLocationProviderAccessTest','--tests','*AndroidCurrentLocationSeederTest','--tests','*NavigationLocationControllerProviderModeTest','--tests','*NavigationServiceLocationRecoveryTest','--tests','*NavigationStationarySleepTripStatsTest','--tests','*NavigationTripMotionExpiryTest','--tests','*NavigationSessionGpxExportTest','--tests','*NavigationSessionRouteStateDisplayTest','--tests','*StraightLineQualityRecoveryTest','--tests','*NavigationBeelineArrivalOrderingTest','--tests','*NavigationArrivalLifecycleTest','--tests','*NavigationSpeculativeRouteReuseTest','--tests','*NavigationCompassRouteStartApproachRendererTest')
.\gradlew.bat testFdroidDebugUnitTest @reviewFilters testGplayDebugUnitTest @reviewFilters --tests '*ViBRoCarGuidanceGplayTest' --tests '*ViBRoCarHostNavigationTest' --tests '*AndroidAutoGuidanceNotificationsTest' --tests '*GplayFusedLocationClientTest' --continue --offline --max-workers 4
```

## Fixes for position-only cycling alerts and consecutive junctions

The user asked to fix both open findings. `NavigationRouteEtaHistory` retains the last confirmed on-route speed and segment bearing for short Location interruptions. `NavigationTurnRecoveryTiming` uses the confirmed speed to bound position-only recovery timing and requires same-provider forward progress beyond both fixes' position uncertainty. A due next turn may be announced during a bearing hold when the bearing matches the road segment just traversed and the observed forward progress is plausible. This exception is limited to the turn planner. Arrival, rerouting, live ETA history, trip accounting, and beeline timing retain their existing evidence rules.

Both reproduced trips now have permanent JVM tests. Controls cover a position jump, conflicting course, the uninterrupted trips, and separation from ordinary live ETA. PMD passed and the focused run passed 136 F-Droid and 148 Google Play tests with no failures or skips. The first compilation identified an ETA cadence test caller that needed the updated route-match argument. The focused run passed after updating it. Local focused output is in `.codex-temp/location-turn-recovery-both-fixes-focused.log`.

Full automated verification passed PMD, debug lint, unsigned release assembly, and both JVM suites. F-Droid ran 2,362 tests and Google Play ran 2,502, with no failures or skips. No Gradle tasks are running. Local output is in `.codex-temp/location-turn-recovery-both-fixes-final.log`. The ignored init script limits each unit test task to two parallel forks. Verification was automated only.

```powershell
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle complexityCheck lintFdroidDebug lintGplayDebug assembleFdroidRelease assembleGplayRelease testFdroidDebugUnitTest testGplayDebugUnitTest --continue --offline --max-workers 4
```

## Review of the recovery window and beeline display

The user requested further review against `main` for meaningful regressions in ordinary navigation. Two temporary JVM probes reproduced issues in both flavors.

- A cyclist receives precise position-only fixes from the same provider. With 11 seconds between the last accepted pre-pause fix and the first recovery fix, navigation resumes and emits no final turn alert. The next fix is beyond the turn and emits only `PASSED`. The uninterrupted control announces the turn with 3.7 seconds remaining. Recovery after nine seconds announces it with 2.7 seconds remaining. The 15-second recovery window outlasts the 10-second freshness check on the preserved progress sample. Any fix should preserve the freshness requirement on current observations and keep the preserved sample out of live ETA and trip accounting.
- While following a beeline, the disabled and waiting views clear the orientation arc and retain the separate beeline projection. The shared compass renderer uses that projection to keep drawing a red dotted direction line and target marker from the last fix on the phone and Android Auto. A fix should preserve the route geometry and beeline target in the session while suppressing stale directional overlays in the unavailable views.

The temporary probes were removed from the source tree. Their patch and XML results are in the ignored `.codex-temp/location-recovery-window-review/` directory. To reproduce, apply `probes.patch` from that directory and run both debug JVM test tasks with `--tests '*NavigationProviderRecoveryGuidanceTest.reviewProbe*'` for each task. Both probes failed at the expected recovery or rendering assertion. After removing the patch, the existing focused tests passed with zero failures or skips, with 128 F-Droid tests and 150 Google Play tests. Verification was automated only. No app code was changed. No Gradle tasks are running. Local output is in `.codex-temp/location-recovery-window-review/focused.log`.

```powershell
$reviewFilters = @('--tests','*NavigationProviderRecoveryGuidanceTest','--tests','*NavigationRouteEtaHistoryTest','--tests','*TurnEventPlannerTest','--tests','*NavigationReadyRouteNotificationTest','--tests','*NavigationRouteStartApproachStateTest','--tests','*NavigationRouteBeelineStateTest','--tests','*NativeBeelineRecoveryIntegrationTest','--tests','*NavigationCompassRouteStartApproachRendererTest','--tests','*AndroidLocationModeNavigationTest','--tests','*NavigationServiceLocationRecoveryTest','--tests','*NavigationArrivalLifecycleTest','--tests','*NavigationStationarySleepTripStatsTest','--tests','*NavigationSessionGpxExportTest')
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle testFdroidDebugUnitTest @reviewFilters testGplayDebugUnitTest @reviewFilters --tests '*ViBRoCarGuidanceGplayTest' --tests '*ViBRoCarHostNavigationTest' --continue --offline --max-workers 4
```

## Follow-up review of ordinary navigation workflows

The user requested further checks for meaningful regressions against `main` in normal use. Reviewed background pause and resume, route updates and notices during signal loss, stop and arrival handling, simulation, trip export, and Android Auto guidance and ownership. No additional meaningful regressions were confirmed. The missed final alert after an 11-second recovery gap and the stale beeline projection remain open.

The focused automated run passed 78 F-Droid tests and 106 Google Play tests with no failures or skips. No app code changed. No Gradle tasks are running. Local output is in `.codex-temp/location-followup-normal-workflows.log`.

```powershell
$reviewFilters = @('--tests','*AndroidLocationModeNavigationTest','--tests','*NavigationServiceLocationRecoveryTest','--tests','*NavigationServiceSimulationTest','--tests','*NavigationServiceUiVisibilityTest','--tests','*NavigationForeground*Test','--tests','*NavigationSpeechForegroundControllerTest','--tests','*NavigationArrivalLifecycleTest','--tests','*NavigationDepartureIntegrationTest','--tests','*NavigationSpeculativeRouteReuseTest','--tests','*NavigationSessionRouteStateDisplayTest','--tests','*NavigationSessionGpxExportTest','--tests','*NavigationBlockedRouteStateTest')
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle testFdroidDebugUnitTest @reviewFilters testGplayDebugUnitTest @reviewFilters --tests '*ViBRoCarGuidanceGplayTest' --tests '*ViBRoCarHostNavigationTest' --tests '*ViBRoCarScreenLifecycleTest' --tests '*AndroidAutoGuidanceNotificationsTest' --continue --offline --max-workers 4
```

## Fixes for the recovery window and beeline display

The user asked to fix both open findings. The turn planner now uses the shared 15-second window to bound preserved road and beeline progress samples. It still requires a current fix no more than 10 seconds old, and ordinary beeline movement evidence keeps its existing freshness check. Location-off and waiting snapshots clear both the orientation arc and the beeline projection. The underlying route and target remain in the session and guidance returns on a fresh fix.

Both reproduction assertions failed before the production edits. The first verification run exposed a test position already inside the beeline's reached radius and PMD limits in the compass and recovery test classes. The revised tests exercise an active intermediate beeline after resume. PMD and the focused run then passed with 114 F-Droid tests and 126 Google Play tests, with no failures or skips. Local output is in `.codex-temp/location-recovery-window-fixes-red.log` and `.codex-temp/location-recovery-window-fixes-recheck.log`.

The broader automated run passed PMD, debug lint, and unsigned release assembly for both flavors. It passed 333 F-Droid tests and 357 Google Play tests, including the affected navigation and Android Auto coverage, with zero failures or skips. Gradle reported its existing deprecation notice. No Gradle tasks are running. Local output is in `.codex-temp/location-recovery-window-fixes-final.log`.

```powershell
$verificationFilters = @('--tests','*NavigationProviderRecoveryGuidanceTest','--tests','*NavigationRouteEtaHistoryTest','--tests','*NavigationEtaCadenceTest','--tests','*TurnEventPlannerTest','--tests','*NavigationReadyRouteNotificationTest','--tests','*NavigationRouteStartApproachStateTest','--tests','*NavigationRouteBeelineStateTest','--tests','*NativeBeelineRecoveryIntegrationTest','--tests','*NavigationCompass*Test','--tests','*NavCompass*Test','--tests','*NavigationRoadOrientationCueTest','--tests','*NavigationServiceStateCacheTest','--tests','*NavigationSessionRouteStateDisplayTest','--tests','*NavigationBeelineArrivalOrderingTest','--tests','*NavigationArrivalLifecycleTest','--tests','*NavigationDepartureIntegrationTest','--tests','*AndroidLocationModeNavigationTest','--tests','*NavigationServiceLocationRecoveryTest','--tests','*NavigationStationarySleepTripStatsTest','--tests','*NavigationTripMotionExpiryTest','--tests','*LocationProviderHandoverTest')
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle complexityCheck lintFdroidDebug lintGplayDebug assembleFdroidRelease assembleGplayRelease testFdroidDebugUnitTest @verificationFilters testGplayDebugUnitTest @verificationFilters --tests '*ViBRoCarGuidanceGplayTest' --tests '*ViBRoCarHostNavigationTest' --tests '*ViBRoCarScreenLifecycleTest' --continue --offline --max-workers 4
```

## Review of cycling from a beeline onto the road

The user requested further review against `main` for meaningful regressions in everyday navigation. A temporary session-level JVM probe reproduced another missed final turn alert in both flavors. A cyclist crossed a BRouter beeline at about 17 km/h using precise position-only fixes. Four seconds elapsed between the last accepted pre-pause fix and the first recovery fix, which joined the road 18.9 m before the first turn. The uninterrupted control issued the final alert with 4.0 seconds remaining. After the Location pause, the same fix issued the preparatory alert with 6.3 seconds remaining. The next accepted fix was past the turn and emitted only `PASSED`.

The beeline recovery sample keeps position and a movement flag. It leaves the speed in the recovery anchor at zero, so the position-only timing estimate is capped at 3 m/s even when pre-pause fixes support cycling pace. The road recovery path already retains measured progress speed for this purpose. If a fix is requested, keep the beeline timing estimate bounded by supported same-provider approach evidence and separate from live ETA and trip accounting.

The probe was removed from the source tree. Its patch and both XML results are in the ignored `.codex-temp/location-beeline-cycling-review/` directory. Apply `cycling-beeline-probe.patch` locally and run `testFdroidDebugUnitTest --tests '*NavigationProviderRecoveryGuidanceTest.reviewProbeCyclingBeelineHandoff'` and `testGplayDebugUnitTest` with the same filter to reproduce. Reverse the patch after running the probe. No app code changed. Verification was automated only.

The F-Droid control on `main` at `0c551866` also produced the final alert at 4.0 seconds on the same measurement sequence after clearing the disabled GPS provider's candidate. Its source, XML result, and log are in the same ignored directory. To repeat the control, copy `CyclingBeelineMainControlTest.java` into `app/src/test/java/vibro/navigator/nav/session/` on `main` in an isolated checkout and run `testFdroidDebugUnitTest --tests '*CyclingBeelineMainControlTest'`.

After removing the probe, 167 F-Droid tests and 196 Google Play tests passed with no failures or skips. The focused run covered turn and beeline guidance, provider acquisition and stall recovery, arrival, stationary sleep, trip export, simulation, foreground behavior, and Android Auto. No other meaningful regressions were confirmed. No Gradle tasks are running. Local output is in `.codex-temp/location-beeline-cycling-review/focused.log`. The detached baseline checkout was unregistered, and ignored build remnants remain under `main-control` because Windows rejected overlong paths during cleanup.

```powershell
$reviewFilters = @('--tests','*AndroidLocationModeNavigationTest','--tests','*NavigationServiceLocationRecoveryTest','--tests','*NavigationProviderRecoveryGuidanceTest','--tests','*NavigationRouteEtaHistoryTest','--tests','*TurnEventPlannerTest','--tests','*NavigationReadyRouteNotificationTest','--tests','*NavigationRouteStartApproachStateTest','--tests','*NavigationRouteBeelineStateTest','--tests','*NativeBeelineRecoveryIntegrationTest','--tests','*LocationProviderHandoverTest','--tests','*NavigationLocationControllerProviderModeTest','--tests','*NavigationGpsStatusResourcesRobolectricTest','--tests','*NavigationStationarySleepTripStatsTest','--tests','*NavigationArrivalLifecycleTest','--tests','*NavigationServiceSimulationTest','--tests','*NavigationSessionGpxExportTest','--tests','*NavigationServiceUiVisibilityTest','--tests','*NavigationForeground*Test','--tests','*NavigationSpeechForegroundControllerTest','--tests','*StraightLineQualityRecoveryTest','--tests','*NavigationCompassRouteStartApproachRendererTest')
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle testFdroidDebugUnitTest @reviewFilters testGplayDebugUnitTest @reviewFilters --tests '*ViBRoCarGuidanceGplayTest' --tests '*ViBRoCarHostNavigationTest' --tests '*ViBRoCarScreenLifecycleTest' --tests '*GplayFusedLocationClientTest' --continue --offline --max-workers 4
```

## Follow-up review of ordinary navigation regressions

Reviewed the branch against `main` for other meaningful regressions in manual and automatic pause, location acquisition and stall recovery, route updates and stop progress, and Android Auto guidance. No additional branch regression was confirmed. The previously reproduced final turn alert at a cycling beeline handoff remains open. A temporary F-Droid probe for a weak reported speed reproduced the missed maneuver on the uninterrupted control, so it did not establish a branch regression. The probe was kept outside the source tree.

The full debug JVM suites passed with zero failures, errors or skips. F-Droid ran 2,365 tests and Google Play ran 2,505. Verification was automated and the app code was unchanged. No Gradle test tasks are running. Local output is in `.codex-temp/location-regression-review-full-suites.log`.

```powershell
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle testFdroidDebugUnitTest testGplayDebugUnitTest --continue --offline --max-workers 4
```

## Fix for the cycling beeline turn alert

The user asked to fix the remaining confirmed regression. The beeline handoff now records position-only approach speed when two consecutive intervals from the same provider show progress toward the same target beyond the position uncertainty. It keeps the lower interval speed and caps it at 15 m/s. A fresh fix that rejoins the road uses that confirmed speed to bound turn timing. The estimate feeds the first road-turn alert and leaves ordinary motion confirmation, live ETA, arrival and trip accounting in their existing paths.

The permanent cycling reproduction failed on the paused case in both flavors before the fix. The first implementation attempt relied on the general position-only motion gate, which is deliberately conservative, and the original test fixture exceeded two PMD limits. The revised implementation measures approach progress in the beeline timing path. The reorganized fixture covers running and cycling with uninterrupted controls and verifies that a provider switch cannot use the saved speed. A separate test checks that one fast interval alone cannot raise the recovery speed. PMD and 105 focused tests per flavor passed with no failures or skips. Verification was automated.

The broader automated run passed PMD, debug lint, and 162 F-Droid and 184 Google Play tests with no failures or skips. Gradle finished and reported its existing deprecation notice. No Gradle test tasks are running. Local output is in `.codex-temp/location-beeline-cycling-fix-final.log`.

```powershell
$verificationFilters = @('--tests','*NavigationProviderRecoveryGuidanceTest','--tests','*NavigationBeelineTurnRecoveryTest','--tests','*NavigationRouteEtaHistoryTest','--tests','*NavigationEtaCadenceTest','--tests','*TurnEventPlannerTest','--tests','*NavigationReadyRouteNotificationTest','--tests','*NavigationRouteStartApproachStateTest','--tests','*NavigationRouteBeelineStateTest','--tests','*NativeBeelineRecoveryIntegrationTest','--tests','*NavigationBeelineHeadingHandoffTest','--tests','*NavigationBeelineArrivalOrderingTest','--tests','*NavigationArrivalLifecycleTest','--tests','*NavigationDepartureIntegrationTest','--tests','*AndroidLocationModeNavigationTest','--tests','*NavigationServiceLocationRecoveryTest','--tests','*NavigationStationarySleepTripStatsTest','--tests','*NavigationTripMotionExpiryTest','--tests','*NavigationSessionGpxExportTest','--tests','*LocationProviderHandoverTest')
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle complexityCheck lintFdroidDebug lintGplayDebug testFdroidDebugUnitTest @verificationFilters testGplayDebugUnitTest @verificationFilters --tests '*ViBRoCarGuidanceGplayTest' --tests '*ViBRoCarHostNavigationTest' --continue --offline --max-workers 4
```

## Review of cycling with fixed one-second location updates

Reviewed `79613f8a` against `main` for additional regressions in routine navigation. A JVM replay reproduced a late final turn alert in both flavors. A cyclist rode a BRouter beeline at about 17 km/h using fixed one-second GPS fixes with 3 m horizontal accuracy and no reported speed. A four-second Location interruption ended as the cyclist joined the road. The branch gave a preparatory alert estimating 15 seconds at the handoff, then gave the final alert three seconds later at about 5 m from the junction. The uninterrupted branch control and the F-Droid build of `main` at `0c551866` gave the final alert at the handoff, about 19 m from the junction.

The approach estimate only compares consecutive fixes and its position-based speed helper requires at least two seconds between them. The fixed cadence therefore cannot confirm a position-based approach speed, even when several independent observations are available. The next implementation step is to confirm approach speed from sufficiently spaced observations of the same target and provider. Preserve the existing position uncertainty and continuity checks and cover the supported one-second cadence.

The replay and its logs are in `.codex-temp/location-fixed-cadence-review/`. Run the following against the compiled debug app and test classes. The baseline uses the retained F-Droid classes built from `main` for the preceding cycling review and reconstructs the resource classes from its symbol list. The branch recovery replay fails its handoff assertion in both flavors. Both baseline cases pass.

```powershell
.\.codex-temp\location-fixed-cadence-review\run-probe.ps1
.\.codex-temp\location-fixed-cadence-review\run-probe.ps1 -Variant gplayDebug
.\.codex-temp\location-fixed-cadence-review\run-probe.ps1 -Checkout .codex-temp/location-beeline-cycling-review/main-control
```

The standard debug JVM suites passed with zero failures, errors or skips. F-Droid ran 2,367 tests and Google Play ran 2,507. The replay stays outside the production and test source sets. Verification was automated. No Gradle test tasks are running. The full log is in `.codex-temp/location-regression-current-full.log`.

```powershell
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle testFdroidDebugUnitTest testGplayDebugUnitTest --continue --offline --max-workers 4
```

## Follow-up review of routine navigation

Reviewed `53b91513` against `main` for other meaningful regressions. Checked manual and automatic pause ownership, acquisition after signal loss, route updates and turn guidance, stop and destination arrival, trip recording and export, simulation, and Android Auto guidance and screen lifecycle. No additional regression was confirmed. The fixed one-second cycling alert finding remains open.

Focused debug JVM checks passed in both flavors with zero failures, errors or skips. F-Droid ran 100 tests and Google Play ran 124. Verification was automated. No Gradle test tasks are running. Local output is in `.codex-temp/location-after-fixed-cadence-review.log`.

```powershell
$reviewFilters = @('--tests','*AndroidLocationModeNavigationTest','--tests','*NavigationServiceLocationRecoveryTest','--tests','*NavigationServiceLocationPauseTest','--tests','*NavigationReadyRouteNotificationTest','--tests','*NavigationRouteAppliedGuidanceFreshnessTest','--tests','*NavigationArrivalLifecycleTest','--tests','*NavigationBeelineArrivalOrderingTest','--tests','*NavigationStationarySleepTripStatsTest','--tests','*NavigationSessionGpxExportTest','--tests','*NavigationServiceSimulationTest','--tests','*NavigationServiceUiVisibilityTest','--tests','*NavigationDeviationConfirmationTest','--tests','*LocationProviderHandoverTest','--tests','*NavigationProviderRecoveryGuidanceTest','--tests','*NavigationSpeechForegroundControllerTest','--tests','*StraightLineQualityRecoveryTest')
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle testFdroidDebugUnitTest @reviewFilters testGplayDebugUnitTest @reviewFilters --tests '*ViBRoCarGuidanceGplayTest' --tests '*ViBRoCarHostNavigationTest' --tests '*ViBRoCarScreenLifecycleTest' --continue --offline --max-workers 4
```

## Fix for fixed-cadence cycling turn alerts

Extended the session replay to cover fixed one-second and four-second GPS observations. The one-second Location recovery case failed in both flavors before the fix. At 5 m reported accuracy, two seconds of travel can still be within the combined uncertainty of the fixes. The recovery estimator now retains fresh same-target, same-provider fixes and uses the nearest sufficiently spaced observation that shows displacement beyond that uncertainty. Two consecutive forward intervals still establish the approach speed. A recent backward interval prevents older movement from supplying the speed. The 5 m trace emitted the final alert at the road handoff with an estimate of 4.2 seconds in a separate JVM replay.

The final run passed PMD, debug lint, and the focused JVM suites. F-Droid ran 163 tests and Google Play ran 185, with zero failures, errors or skips. The replay passed in both flavors. Local output is in `.codex-temp/location-fixed-cadence-fix-final.log`. Verification was automated and no Gradle test tasks are running.

```powershell
$verificationFilters = @('--tests','*NavigationProviderRecoveryGuidanceTest','--tests','*NavigationBeelineTurnRecoveryTest','--tests','*NavigationRouteEtaHistoryTest','--tests','*NavigationEtaCadenceTest','--tests','*TurnEventPlannerTest','--tests','*NavigationReadyRouteNotificationTest','--tests','*NavigationRouteStartApproachStateTest','--tests','*NavigationRouteBeelineStateTest','--tests','*NativeBeelineRecoveryIntegrationTest','--tests','*NavigationBeelineHeadingHandoffTest','--tests','*NavigationBeelineArrivalOrderingTest','--tests','*NavigationArrivalLifecycleTest','--tests','*NavigationDepartureIntegrationTest','--tests','*AndroidLocationModeNavigationTest','--tests','*NavigationServiceLocationRecoveryTest','--tests','*NavigationStationarySleepTripStatsTest','--tests','*NavigationTripMotionExpiryTest','--tests','*NavigationSessionGpxExportTest','--tests','*LocationProviderHandoverTest')
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle testFdroidDebugUnitTest @verificationFilters testGplayDebugUnitTest @verificationFilters --tests '*ViBRoCarGuidanceGplayTest' --tests '*ViBRoCarHostNavigationTest' complexityCheck lintFdroidDebug lintGplayDebug --continue --offline --max-workers 4
```

## Merge-readiness review

Reviewed `7c5b7abc` against `main` at `0c551866` for meaningful regressions in routine navigation. Checked pause ownership and resumption, location subscription and stall recovery, on-road and beeline turn alerts, stop and arrival continuity, trip accounting, and phone and Android Auto guidance. No additional regression was confirmed.

The one-second cycling replay with 5 m reported accuracy passed in both flavors. After Location returned, the final alert played at the road handoff with 18.9 m and 4.2 seconds remaining. The uninterrupted control on `main` alerted at the same distance with 4.1 seconds remaining. Subsequent fixes produced no duplicate alert. Verification used automated tests only.

Both full debug JVM suites passed with zero failures, errors or skips. F-Droid ran 2,368 tests and Google Play ran 2,508. The full log is in `.codex-temp/location-merge-review-full.log`. No Gradle test tasks are running. Remove this temporary plan before the merge as required by `AGENT.md`.

```powershell
.\.codex-temp\location-fixed-cadence-review\run-probe.ps1 -Accuracy 5
.\.codex-temp\location-fixed-cadence-review\run-probe.ps1 -Variant gplayDebug -Accuracy 5
.\.codex-temp\location-fixed-cadence-review\run-probe.ps1 -Checkout .codex-temp/location-beeline-cycling-review/main-control -Accuracy 5
.\gradlew.bat --init-script .codex-temp/location-recovery-forks.gradle testFdroidDebugUnitTest testGplayDebugUnitTest --continue --offline --max-workers 4
```
