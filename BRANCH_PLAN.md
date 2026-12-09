# Trip statistics for sparse GPS updates

The user reported that the November 4 trip showed 29 min 12 s elapsed, 9 min 54 s moving, and 3 min 42 s stationary, and asked for a fix. The log shows eight consecutive one-minute GPS gaps requested by the app while it was recording movement. Trip time and distance currently expire 10 seconds after the last fix, independently of the requested cadence. Elapsed time measures the full session and was correct.

Branch `codex/trip-stats-gps-cadence` is based on `main` at `ba790496`. Update trip accounting for fresh, agreeing, same-provider fixes delivered within the requested interval and a bounded allowance for callback jitter. Credit the interval after the second fix so a missed update never extends the existing live timer. Provider changes, recovery, paused tracking, and unknown or conflicting motion must not establish a sparse connection. Preserve intentional stationary sleep and the separate guidance and display freshness rules.

The requested interval now flows through `NavigationSessionLocationEvaluator` and `NavigationTripStatsTracker` to `NavigationTripMotionStats`. The next agreeing fix can close a sparse interval and connect distance when both fixes show movement. The previous ten-second live cap remains until that confirmation. Manual pause drops the previous fix as a connection anchor. `SPECIFICATION.md` documents the update. Regression coverage includes routed and Straight Line navigation, stationary intervals, callback and measurement timing, unknown or conflicting motion, provider changes, recovery, and continuity loss.

Before the fix, `gradlew.bat testGplayDebugUnitTest --tests '*NavigationMovingEvidenceIntegrationTest.scheduledSparseGpsFixesRecoverMovingTimeAndDistanceInBothModes' --console=plain` reproduced the regression. It counted 20,000 ms of movement across 80,040 ms of scheduled updates. The full check with `gradlew.bat testGplayDebugUnitTest testFdroidDebugUnitTest lintGplayDebug lintFdroidDebug complexityCheck --continue --console=plain` passed 2,536 Google Play tests, 2,396 F-Droid tests, and both lint tasks. Its PMD task reported the complexity of the statistics update method. The method was split without changing its decisions, and the final check below covers the resulting source. No device appeared in `adb devices -l`. Keep the branch plan until an approved merge is requested.

```powershell
.\gradlew.bat testGplayDebugUnitTest --tests '*NavigationTrip*' --tests '*NavigationStationarySleepTripStatsTest' --tests '*NavigationMovingEvidenceIntegrationTest' --tests '*NavigationServiceLocationPauseTest' testFdroidDebugUnitTest --tests '*NavigationTrip*' --tests '*NavigationStationarySleepTripStatsTest' --tests '*NavigationMovingEvidenceIntegrationTest' --tests '*NavigationServiceLocationPauseTest' lintGplayDebug lintFdroidDebug complexityCheck --continue --console=plain
```

The final check passed all 55 focused tests in each flavor, both Android lint tasks with no issues, and the PMD complexity check. The Gradle 10 compatibility notice also appeared on the baseline. `git diff --check` passed. No on-device run was possible without a connected device.

## Routine-use regression review

Reviewed `3b901c9e` against `main` at `ba790496`, including the requested cadence, motion expiry, provider recovery, pause and intentional stationary sleep paths. The review focused on meaningful regressions in routine use. It used code inspection and `git diff --check` because lint and tests were already passing.

One regression remains in routed navigation. `NavigationSessionLocationEvaluator` records the trip fix before `NavigationRouteEvaluator` runs off-track verification. A fresh same-provider fix that reports movement after a scheduled long gap can permanently add the full interval and a distance segment to an unverified off-route position. At a 60-second cadence the baseline credits at most the initial 10 seconds of motion and adds no distance segment for that gap. Returning to the route during verification leaves the new credit in the trip totals. A follow-up should gate trip settlement and the distance anchor on route position verification, with coverage for a sparse off-route fix followed by an on-route correction. The review did not change app code.

## Follow-up routine-use review

A separate regression affects moving time in stop-and-go traffic even when both fixes are accurate and on route. `NavigationTripMotionStats` uses agreement at the endpoints to classify the entire sparse interval. An isolated Java replay drove the routed session at 25 m/s until the scheduler requested 60 seconds. It then supplied an on-route fix 187.5 m farther along the straight road at the same endpoint speed, modeling seven seconds of braking, 45 seconds stopped and eight seconds of acceleration. The current branch credited 60 seconds of moving time, zero stationary time and 187.3 m. The same replay with the four navigation session classes compiled from `main` credited 10 seconds of moving time, zero stationary time and zero distance. The 45 seconds of overcount in the branch also depress the moving average, even though its distance improves. A follow-up should preserve independently supported distance while leaving ambiguous time unclassified when progress fails to support continuous movement. No app code changed and the review did not rerun lint or the test suites.

## Additional routine-use check

Reviewed `ecffb11f` against `main` at `ba790496`. Traced fixed one-second and dynamic location requests, manual and automatic pause/resume, stalled location recovery, intentional stationary sleep, and the trip dialog's use of the resulting snapshot. No further meaningful routine-use regression was identified. The off-route verification and stop-and-go findings remain open. `git diff --check main...HEAD` passed. This review used code inspection and skipped lint, tests and device verification.

## Fix both reported regressions

The user asked to fix both findings on the current branch. Before the fix, `gradlew.bat testGplayDebugUnitTest --tests '*NavigationMovingEvidenceIntegrationTest.sparseOffRouteFixAndReturnDoNotConnectTripDistance' --tests '*NavigationMovingEvidenceIntegrationTest.sparseStopAndGoPreservesDistanceWithoutAssumingContinuousMovement' --console=plain` reproduced both failures. The off-route sample added a full minute and remained a live motion anchor. The stop-and-go sample added a full minute of moving time. The pre-fix Gradle log is `.codex-temp/sparse-trip-regression-before.log`.

Trip accounting now consumes the routed evaluator's off-track verification decision. Held fixes cannot open motion or anchor distance, and the next usable fix starts a new distance segment. For a scheduled moving interval the displacement must exceed the combined provider accuracy radii. When both reported speeds are trustworthy, the displacement plus those radii must also support at least half the lower endpoint speed to credit the full time. Ambiguous intervals retain independently supported distance and the original live motion prefix, and both are excluded from the moving average. The tests cover the correction and new anchor, stop-and-go in both modes, steady scheduled travel, and the moving-average inputs. `SPECIFICATION.md` records the resulting rules.

The first full run used `gradlew.bat testGplayDebugUnitTest testFdroidDebugUnitTest lintGplayDebug lintFdroidDebug complexityCheck --offline --continue --max-workers 4 --console=plain`. It passed 2,538 Google Play tests and 2,397 of 2,398 F-Droid tests, including both new regressions, plus both lint tasks. `NavigationServiceRouteCallbackTest.rejectedBackgroundBeelineRecoveryDoesNotEmitOrReplaceRoute` failed only because GPX export names crossed a wall-clock second. All five tests in that class passed on an isolated F-Droid classpath rerun. PMD flagged class complexity, so the scheduled interval policy and its integration tests now live in dedicated classes. A standalone JUnit run passed all 23 focused tests after the split. The full log is `.codex-temp/sparse-trip-fixes-validation.log`. The first focused run passed the regressions in both flavors. Trip motion remained at PMD's class threshold until the common location-anchor check was consolidated. The final Gradle run uses the filters below and logs to `.codex-temp/sparse-trip-fixes-verified.log`. No device appeared in `adb devices -l`.

```powershell
$filters = @('--tests', '*NavigationSparseTripStatsIntegrationTest', '--tests', '*NavigationMovingEvidenceIntegrationTest', '--tests', '*NavigationTrip*', '--tests', '*NavigationStationarySleepTripStatsTest', '--tests', '*NavigationServiceLocationPauseTest', '--tests', '*NavigationReacquisitionRouteTest', '--tests', '*OffTrackPositionVerificationTest')
.\gradlew.bat testGplayDebugUnitTest @filters testFdroidDebugUnitTest @filters lintGplayDebug lintFdroidDebug complexityCheck --offline --continue --max-workers 4 --console=plain
```

Final validation passed 61 focused tests per flavor, both Android lint tasks and the PMD complexity check. `git diff --check` passed. Both trip-stat regressions are fixed. The unrelated GPX timestamp test is outside this change.

## Review after the sparse trip stats fixes

Reviewed `4bf1364a` against `main` at `ba790496` for additional regressions in routine use. Used code inspection and a standalone Java replay with the existing Google Play debug classpath. Did not rerun lint, the test suites, or device checks.

A genuine wrong turn or detour after a scheduled GPS gap now loses ordinary moving time and distance while routed guidance verifies the position. The replay followed the scheduler's requested intervals at 25 m/s until it requested 60 seconds. The next accurate GPS fix was 75 m off route, followed by three requested 3-second fixes along a parallel road. Both revisions excluded the minute-long connection to the first off-route fix. Over the subsequent 9 seconds, `main` credited 9 seconds and 224.6 m while the branch credited neither. The location evaluator treats every fix held for route verification as unknown for trip accounting, so it discards the short follow-up segments even when they confirm real travel.

Preserve the guard against the initial sparse connection and any jump back to the route. A follow-up should retain or recover the short segments when independent fixes confirm real travel off route. No production code was changed in this review.

## Additional routine-use review

Reviewed `1f2aceaf` against `main` at `ba790496` for findings beyond the confirmed-detour issue. A standalone Java replay used the Straight Line scheduler and reliable native walking speed of 1 m/s. The scheduler requested 10-second updates. Two successive same-provider fixes arrived 10.2 seconds apart. The first fix had a 30 m lateral GPS error and 15 m reported accuracy. The second returned to the walking line with 4 m reported accuracy. The branch credited 57.7 m for the two intervals, which covered 20.4 m of actual walking. Totals showed 84 m over a 50 m walk and 6 km/h moving average against 4 km/h max speed. The branch control with accurate coordinates and the baseline with either set of coordinates each ended at 26 m and added no distance during those two intervals.

The sparse interval check bounds displacement from below using endpoint speed and position accuracy. There is no upper plausibility check or corroboration for the distance, so a modest GPS shift and correction can both count as travel. This is separate from route verification and the prior moving-time overcount at stops. Preserve sparse credit for plausible movement while guarding the distance and moving average against transient location corrections. No production code changed. Lint and test suites were skipped as requested.

## Moving-average coverage review

Reviewed `5d0e6532` against `main` at `ba790496`. A standalone Straight Line replay walked steadily at 2 m/s for 68 seconds and then at 0.8 m/s for 204 seconds. During the slower portion, the scheduler requested 10-second updates and the GPS provided accurate coordinates every 10.2 seconds with a reported radius of 6 m and reliable speed. The branch counted 4 min 25 s as moving overall and used only the first 65 seconds for the moving average. It still displayed 7 km/h after the slow walk, whose actual whole-trip average was 4 km/h. The same branch displayed 4 km/h when the slow fixes arrived every 10.0 seconds. `main` displayed 2 km/h with 10.2-second fixes because its distance undercount remained in the calculation.

When slow progress fits within the two accuracy radii, the scheduled interval path discards its distance and subtracts the credited moving time from the moving-average denominator. The dialog labels the remaining faster portion as the trip moving average with no coverage indication. Account for sustained slower motion or show that the average covers only part of the trip. The replay used continuous travel without a stop, detour, or GPS position jump. No production code changed. Lint, test suites, and device checks were skipped.

## Follow-up routine-use check

Reviewed `a118ee5a` against `main` at `ba790496`. A standalone session replay with both revisions returned identical moving time, stationary time, distance and maximum speed for one-second fixes, manual pause and resume, provider reacquisition, GPS-to-fused handover, and a 30-second stationary sleep followed by movement. Inspected the shared trip snapshot and location scheduling paths. No additional meaningful regression was found beyond the three findings above. `git diff --check origin/main...HEAD` passed. Lint, test suites, and device checks were skipped.

## Fix the three reported trip-statistics regressions

The user asked to fix all three outstanding findings on the current branch. Preserve the existing sparse timing and stop-and-go protections. Stage ordinary trip travel during off-route verification and commit it only when the off-route fixes are confirmed. Apply an upper plausibility bound to sparse displacement when both endpoint speeds are trustworthy. Mark the moving average as partial with its covered moving duration when some credited moving time is excluded. Add targeted regression coverage and validate both Android flavors.

The original scheduler-driven replays recovered 9 seconds and 224.6 m of confirmed detour travel, added zero distance for the sideways drift and correction, and marked the slow-walk moving average as partial with 65 seconds of coverage. A standalone run of the sparse trip, off-track verification, and trip formatter tests passed all 12 tests after the maintainability refactor.

The initial Gradle run used `.\gradlew.bat testGplayDebugUnitTest testFdroidDebugUnitTest lintGplayDebug lintFdroidDebug complexityCheck --offline --continue --max-workers 4 --console=plain`. It passed all 2,541 Google Play tests, 2,401 F-Droid tests, and both lint tasks. Its PMD task flagged method complexity and coupling on the initial implementation. The changed sources passed a standalone PMD run after the refactor. The initial Gradle log is `.codex-temp/sparse-trip-three-fixes-validation.log`. No connected device appeared in `adb devices -l`.

The final Gradle run passed all 64 focused tests in each flavor, both Android lint tasks, and the PMD complexity check. The log is `.codex-temp/sparse-trip-three-fixes-verified.log`. `git diff --check` passed.

```powershell
$filters = @('--tests', '*NavigationSparseTripStatsIntegrationTest', '--tests', '*NavigationMovingEvidenceIntegrationTest', '--tests', '*NavigationTrip*', '--tests', '*NavigationStationarySleepTripStatsTest', '--tests', '*NavigationServiceLocationPauseTest', '--tests', '*NavigationReacquisitionRouteTest', '--tests', '*OffTrackPositionVerificationTest')
.\gradlew.bat testGplayDebugUnitTest @filters testFdroidDebugUnitTest @filters lintGplayDebug lintFdroidDebug complexityCheck --offline --continue --max-workers 4 --console=plain
```

## Review of the current trip-statistics fixes

Reviewed `beb35e86` and the working-tree updates against `main` at `ba790496`. A standalone Java replay drove `NavigationSessionResourceAdapter.onRawLocationChanged` with the scheduler's requested intervals. It compiled the changed production classes from each revision against the existing Google Play debug classpath. Run the local replay with `& .codex-temp/trip-stats-additional-review/run-review.ps1`. Lint, the test suites, and device checks were outside this review.

- A short detour can end before three off-route fixes corroborate travel. Drive at 25 m/s until the scheduler requests 60 seconds. Then send two fixes 48 m off route at the end of the gap and 3 seconds later, followed 3 seconds later by a fix 10 m off route. Give each fix 5 m reported accuracy and approximately 75 m of progress per 3-second interval. From the first off-route fix through the rejoin, `main` credited 6 seconds and 149.7 m. The current branch discarded both intervals. The working tree resumed credit from the return fix on the following interval.
- A 20-second stop can pass the minimum progress check. On a straight routed segment with a 60-second request, use 25 m/s at both endpoints and 825 m of displacement. The same observations fit 26 seconds at road speed, 7 seconds braking, 20 seconds stopped, and 7 seconds accelerating. Both the commit and the working tree credited 60 seconds moving and zero stationary. `main` credited the original 10-second motion prefix.
- Straight Line walking distance can include a GPS position error when fixes carry speed without speed accuracy. Walk at 1 m/s until the scheduler requests 10 seconds, then send two fixes 10.2 seconds apart. Offset the first fix by 40 m laterally with reported accuracy of 15 m, and return the second fix to the walking line with reported accuracy of 4 m. The working tree credited 38.5 m for 20.4 m of actual travel. It credited 20.6 m with accurate positions and zero with the same offset and reliable speed accuracy. `main` added no distance during those two intervals. The sparse distance check bypasses the upper speed bound whenever either speed accuracy is unavailable.

## Additional routine-use check after the findings

Compared `dcc7af29` and the working-tree updates with `main` at `ba790496`. The standalone replay at `& .codex-temp/trip-stats-additional-review/run-review.ps1 -Replay TripRoutineFlowReview` produced matching results across all three versions. It covered one-second fixes in routed and Straight Line modes through movement, a stop, a 30-second stationary sleep, and departure. It also checked turn events, requested cadence, reroute decisions and trip totals through pause, fused recovery between two turns, and a return to GPS. Inspection covered how the route evaluation conveys position verification, how the trip dialog reads the snapshot, and how the translated coverage format is shared with the battery estimate. No additional meaningful regression was found beyond the three open findings. Lint, the test suites, and device checks were outside this review.

## Fix the three remaining trip-statistics regressions

The user asked to fix all three findings from the current-trip-statistics review. Build on the existing working-tree changes. Use a plausible on-route return as a third observation for a short detour, retain only the supported moving prefix when sparse progress leaves room for a substantial stop, and use reported speed as a distance plausibility bound even when speed accuracy is unavailable. Cover the three recorded scenarios and their existing controls through the normal location session entry point.

The three new checks reproduced the loss of all 6 seconds at a short rejoin, the credit of all 60 seconds across the stop, and the extra 38.6 m of walking distance before the fix. The early rejoin now requires both provisional connectors to agree with measured travel. The regression checks cover a plausible return after an implausible first connector and an implausible return after a plausible first connector. Sparse time requires progress consistent with at least 80% of the mean of two trustworthy native speeds. The distance ceiling uses available finite positive reported speed when accuracy metadata is missing, while the full moving-time check requires trustworthy speeds. The specification records both decisions.

The first full Gradle run was stopped when the final detour guard and its coverage superseded the compiled sources. The standalone focused check on the final source passed 31 tests. The final Gradle invocation uses the command below and logs to `.codex-temp/trip-stats-additional-review/fix-final.log`. No Android device was connected.

```powershell
$filters = @('--tests','*NavigationSparseTripStatsIntegrationTest','--tests','*NavigationMovingEvidenceIntegrationTest','--tests','*NavigationTrip*','--tests','*NavigationStationarySleepTripStatsTest','--tests','*NavigationServiceLocationPauseTest','--tests','*NavigationReacquisitionRouteTest','--tests','*OffTrackPositionVerificationTest')
.\gradlew.bat testGplayDebugUnitTest @filters testFdroidDebugUnitTest @filters lintGplayDebug lintFdroidDebug complexityCheck --offline --continue --max-workers 4 --console=plain
```

Final validation passed 72 focused tests per flavor, both Android lint tasks, and the PMD complexity check. The original scheduler-driven replay credited 6 seconds and 149.7 m through the short detour rejoin. It credited 10 seconds of moving time and 824.1 m across the interval containing the 20-second stop. It rejected the lateral walking jump with missing speed accuracy and credited 20.6 m with accurate positions and the same speed metadata. The routine-flow replay continued to match `main` for the one-second updates, stationary sleep, and provider recovery between turns. `git diff --check` passed.

## Routine-use review after the final trip-statistics fixes

Compared `da30dba0` with `main` at `ba790496` through the scheduler-driven session entry point. The replay in `.codex-temp/trip-stats-additional-review/TripPostFixReview.java` reaches a scheduled 60-second gap before starting each detour. The first detour fix is 27 m from the route. Two 3-second follow-ups move 24 m parallel to the route and then 24 m perpendicularly toward it. All three fixes report 8 m/s with 0.25 m/s speed accuracy and 4 m position accuracy. `main` credited 6 seconds and 47.4 m between the first off-route fix and the rejoin. The branch credited neither. A grid detour with alternating 24 m legs lost 18 seconds and 142.1 m. The diagonal rejoin control retained 6 seconds and 47.0 m on both revisions.

`NavigationTripDetourStats` checks the connector speeds, then requires `NavigationMovementEvidence` to confirm net displacement of at least 80% of the path length. Two equal right-angle legs have roughly 71% net displacement even when both measured speeds agree with the fixes. The rejoin discards all provisional trip statistics. The detour accounting needs corroboration that can retain genuine turns while rejecting GPS jumps. Guidance used the same cadence in both revisions.

Ran `& .codex-temp/trip-stats-additional-review/run-review.ps1 -Replay TripPostFixReview` and `& .codex-temp/trip-stats-additional-review/run-review.ps1 -Replay TripRoutineFlowReview`. The routine replay continued to match `main` for one-second routed and Straight Line fixes, stationary sleep, and pause and provider recovery between turns. No further meaningful routine-use regression was identified. Lint, the test suites, and device checks were skipped. This review changed no app code.

## Further routine-use review of GPS interruptions

Compared `2896d360` with `main` at `ba790496` using `& .codex-temp/trip-stats-additional-review/run-review.ps1 -Replay TripFurtherReview`. A driver on a straight detour gradually approaching the route received accurate fixes at the requested 3-second cadence. The movement evidence corroborated travel after 6 seconds. Trip totals still showed zero detour travel through 42 seconds and jumped by 45 seconds and 1,123.5 m at the rejoin. Both revisions ultimately credited the same travel in the uninterrupted control.

With a single 12-second gap after four 3-second follow-ups, the rejoin credited 43 seconds and 823.7 m on `main` and 21 seconds and 524.2 m on the branch. The gap restarted route verification and `NavigationTripDetourStats.updateWindow` discarded the old accumulator, including 12 seconds and 299.5 m recorded before the gap. This failure occurs after coherent travel has already been confirmed in a straight line. Trip accounting should retain corroborated intervals when verification restarts and continue to break the connection across the missing fixes.

The focused review also replayed Straight Line walking with GPS or fused fixes and with and without native speed. The attempted position-drift variants matched the baseline. Lint, the test suites, and device checks were skipped. This review changed no app code.

## Routine-use review of GPS callback timing

Compared `6a14a8e` with `main` at `ba790496` using `& .codex-temp/trip-stats-additional-review/run-review.ps1 -Replay TripRemainingReview`. At the normal 12-second routed cadence, the same steady 191.8 m of measured travel added 12 seconds of moving time with immediate delivery and 15 seconds with a 3-second callback delay. `main` credited the same 10-second prefix in both variants. The new scheduled-gap path decides whether the travel is plausible using measurement timestamps, then settles confirmed moving time using receipt timestamps. A delayed callback extends the covered duration without supplying more measured travel.

The Straight Line replay used 15 fixes at approximately 10-second intervals during a steady 2.2 m/s jog, with a mix of reported speed accuracy and callbacks delayed by 3 seconds. Both variants credited 166.3 m toward the moving average, but the delayed variant reported 90.5 seconds of coverage instead of 75.5 seconds. The dialog displayed 7 km/h instead of 8 km/h. The resulting average was about 16% lower before rounding. The shift accumulated because the intervening intervals with uncertain speeds were excluded from the average. Use the same observation span for the distance and duration of an included interval.

Fixed one-second routed and Straight Line replays matched `main` through destination arrival, including the arrival event and trip totals. Lint, the test suites, and device checks were skipped. This review changed no app code.

## Additional routine-use check through intermediate stops

Compared `1286331e` with `main` at `ba790496` using `& .codex-temp/trip-stats-additional-review/run-review.ps1 -Replay TripWaypointReview`. At both one-second and three-second fix cadences, the routed replay began off the road, joined the route, reached a required intermediate stop, waited and moved on to the destination. The Straight Line replay used the same stop and arrival. Trip totals, stop and arrival events, and the routed handoff matched `main`. Verified that the renamed battery partial-duration format preserved its placeholders and text in all 18 resource files. No further meaningful routine-use regression was identified in this pass. Lint, the test suites, and device checks were skipped. This review changed no app code.

## Fix the three open trip-statistics regressions

The user asked to fix all three open findings on the current branch. Trip accounting now credits speed-supported right-angle detours while rejecting a correction that doubles back. It transfers corroborated intervals to the main trip as soon as the evidence supports them. A renewed verification window discards only its uncorroborated intervals, and the existing motion expiry still prevents a distance connector across a GPS interruption. Route verification still controls guidance and scheduling.

Confirmed same-provider intervals now use their measurement timestamps for both moving time and distance. This includes ordinary connectors after a sparse fix so a catch-up callback cannot shorten their measured duration. Settled time keeps a monotonic boundary to prevent delayed fixes from counting an overlapping span twice. The proportional distance adjustment uses that same boundary. Hardware-sleep credit and unsupported motion prefixes continue to use their existing evidence windows. `SPECIFICATION.md` describes the behavior.

Three targeted checks reproduced the failures before the fix. The final direct JUnit invocation at `& .codex-temp/trip-stats-additional-review/run-focused.ps1` passed 36 tests. The first Gradle run passed focused tests and lint in both flavors and flagged complexity. After separating the detour evidence and time and distance accumulation, the final Gradle command below passed 77 focused tests per flavor, both Android lint tasks, and the PMD complexity check. The log is `.codex-temp/trip-stats-additional-review/fix-all-final.log`. `git diff --check` passed. No device was connected.

The original scheduler-driven replays recovered 6 seconds and 47.4 m for a right-angle rejoin and 18 seconds and 142.1 m for the grid detour. The interrupted detour matched `main` at 43 seconds and 823.7 m, and the delayed and immediate delivery runs both showed a partial moving average of 8 km/h over 1 min 16 s. Earlier sparse GPS safeguards, routine sleep and recovery, and waypoint completion were checked again. Replay output is `.codex-temp/trip-stats-additional-review/fix-all-replays.log`.

```powershell
$filters = @('--tests','*NavigationSparseTripStatsIntegrationTest','--tests','*NavigationMovingEvidenceIntegrationTest','--tests','*NavigationTrip*','--tests','*NavigationStationarySleepTripStatsTest','--tests','*NavigationServiceLocationPauseTest','--tests','*NavigationReacquisitionRouteTest','--tests','*OffTrackPositionVerificationTest')
.\gradlew.bat testGplayDebugUnitTest @filters testFdroidDebugUnitTest @filters lintGplayDebug lintFdroidDebug complexityCheck --offline --continue --max-workers 4 --console=plain
```

## Routine-use review after measured trip timing

Compared `b361b8b6` with `main` at `ba790496`. A standalone Java replay used the scheduler-driven routed session and two accurate 3-second fixes after the first detour observation. On a near-straight rejoin at constant speed, omitting only the return fix's speed accuracy reduced the branch's credited travel from 6 seconds and 149.7 m to zero. `main` credited the same 6 seconds and 149.7 m in both variants, and the session still classified the return fix as moving. When the driver instead rejoined and braked to a stop from 12 m/s, `main` credited 6 seconds and 35.8 m from the supported moving observations. The branch again credited zero. The early-return path requires trustworthy speed metadata on both connectors and discards the entire provisional buffer if the last fix cannot corroborate it. A follow-up should preserve independently supported travel without accepting an unverified return connector.

Ran `& .codex-temp/trip-stats-additional-review/run-review.ps1 -Replay TripReviewFollowup` and `git diff --check main...HEAD`. App code was unchanged. Lint, the test suites, and device checks were skipped.

## Routine-use recheck at the 12-second routed cadence

Compared `4aa29b74` with `main` at `ba790496` using `& .codex-temp/trip-stats-additional-review/run-review.ps1 -Replay TripRoutineRecheck`. At the scheduler's 12-second routed interval, a cyclist travelling steadily at 4 m/s received a fix 30 m to the side of the road with 12 m reported accuracy. The app requested a 1-second follow-up, which put the cyclist back on the road. Over the actual 52 m of travel, the branch added 55.3 m at the bad fix and 29.6 m at the correction, displaying 85.0 m of added travel. `main` added no initial distance and 29.6 m at the correction. The branch also overcounted at 5 m/s. At the 20-second cadence the branch activated off-route verification and added neither connector in the same position-error scenario. Trip accounting extends connectors beyond 10 seconds, while the off-route verification that protects them starts at 15 seconds. A follow-up should apply the trip-position guard across the 12-second scheduled interval without changing when guidance verifies an off-route position.

The fixed one-second routed and Straight Line stop-and-go replays matched `main` for moving time, stationary time and distance, including interruptions. The ordinary adaptive Straight Line walk and stop replay also matched. `git diff --check main...HEAD` passed. App code was unchanged. Lint, the test suites and device checks were skipped.

## Routine-use recheck of delayed location delivery

Compared `40844f9d` with `main` at `ba790496` using `& .codex-temp/trip-stats-additional-review/run-review.ps1 -Replay TripLifecycleReview`. In routed navigation at 25 m/s, three fixes measured at 3-second intervals arrived together after a 10.5-second callback gap. All three fixes were fresh and the session accepted them as moving. Across the next 15 seconds of steady travel, `main` credited 299.7 m and the branch credited 124.9 m. Both credited 374.6 m when the same fixes were delivered promptly. The first delayed callback settles a time-only moving prefix through the old fix's expiry. Subsequent valid measured connectors overlap that prefix, and the branch's distance proration drops them even though their distance was never credited. A separate 8-second request with one callback delayed by 6 seconds reproduced the same mechanism. The next 12-second connector added 159.8 m to the branch instead of 191.8 m with prompt delivery.

Routed and Straight Line stationary-sleep and wake replays matched `main` with immediate and delayed callbacks. The moving-average drop during an ordinary crosswalk stop reproduced identically on `main` and the branch. `git diff --check main...HEAD` passed. App code was unchanged. Lint, the test suites and device checks were skipped.

## Routine-use review of reroute and round-trip arrival

Compared `c9de523c` with `main` at `ba790496` using `& .codex-temp/trip-stats-additional-review/run-review.ps1 -Replay TripRouteHandoffReview`. The replay drove a wrong turn through automatic reroute and destination arrival, then completed a Round Trip. Both revisions produced the same reroute timing, turn and arrival events, accepted-fix count, moving time, stationary time and distance at one-second and three-second fix cadences. The renamed localized duration format preserved its exact text and placeholders in all 18 resource files. No further meaningful routine-use regression was identified. `git diff --check main...HEAD` passed. App code was unchanged. Lint, the test suites and device checks were skipped.

## Fix the three confirmed trip-statistics regressions

The user asked to fix all three open findings. Keep guidance timing and the original sparse-stop and GPS-correction safeguards. Use an independently verified trip position at the 10-second motion expiry while retaining the existing guidance verification threshold. Allow a geometrically plausible return without trustworthy positive speed to corroborate earlier detour travel. A stop or unknown motion supplies position evidence without adding distance for its connector. Bound time-only credit by the next fresh chronological measurement so it cannot consume a later measured connector.

The scheduler-driven replays in `.codex-temp/trip-stats-additional-review/fix-latest-replays.log` reproduced the findings on `2a05c3f` and verified all three fixes. The short rejoin recovered 6 seconds and 149.7 m without speed accuracy. The stopping rejoin recovered 6 seconds and 35.8 m. The 12-second off-route correction added zero distance and still requested the same 1-second follow-up. Queued fresh fixes recovered 299.7 m, up from 124.9 m, and the next interval following a delayed 8-second fix recovered 191.8 m. Reroute and Round Trip turn and arrival events were unchanged. Added focused integration coverage for each regression and kept the control for a GPS correction that doubles back.

The final Gradle run passed 81 focused tests per flavor, Android lint for Google Play and F-Droid, and the PMD complexity check. The earlier runs passed tests and lint and flagged complexity, which was resolved by extracting the prefix boundary and reusing the measured-fix chronology check. The final log is `.codex-temp/trip-stats-additional-review/fix-latest-verified.log`. `git diff --check` passed. No device appeared in `adb devices -l`.

```powershell
$filters=@('--tests','*NavigationSparseTripStatsIntegrationTest','--tests','*NavigationMovingEvidenceIntegrationTest','--tests','*NavigationTrip*','--tests','*NavigationStationarySleepTripStatsTest','--tests','*NavigationServiceLocationPauseTest','--tests','*NavigationReacquisitionRouteTest','--tests','*OffTrackPositionVerificationTest')
.\gradlew.bat testGplayDebugUnitTest @filters testFdroidDebugUnitTest @filters lintGplayDebug lintFdroidDebug complexityCheck --offline --continue --max-workers 4 --console=plain
```

## Routine-use review after the latest detour fixes

Compared `53e31674` with `main` at `ba790496` through the scheduler-driven session entry point. Run the standalone replay with `& .codex-temp/trip-stats-additional-review/run-review.ps1 -Replay TripNextReview`. The app code was unchanged. Lint, test suites and device checks were skipped.

- An automatic reroute at the scheduled 12-second cadence can discard confirmed travel. At 12 m/s, take a wrong turn and continue along the new road with 4 m GPS accuracy. The reroute is confirmed after a 1-second follow-up on both revisions. Apply the replacement immediately, as the service can do with a completed speculative route. Through the first accepted fix on the new route, main credits 2 seconds and 24.0 m after the first off-route fix. The branch credits neither, and the same deficit remains as travel continues. The replacement resets trip position verification before its four-second evidence window can close. The next NONE result clears the provisional accounting, and the trip needs a fresh anchor. The control that keeps the old route until verification settles recovers the buffered travel.
- An early rejoin while braking can still discard a valid preceding detour leg when the return fix has trustworthy positive speed. After a scheduled 60-second gap, deliver a 12 m/s off-route fix, a second 12 m/s fix about 36 m along three seconds later, and a 5 m/s fix back inside the route corridor another three seconds later. Each fix reports 4 m position accuracy and 0.2 m/s speed accuracy. The session accepts the return as moving. The return's filtered chord is about 19 m, below the required 20.4 m. Main credits 6 seconds and 55.0 m. The branch credits neither. The stop control still keeps 6 seconds and 36.0 m of earlier travel. The return's speed now determines whether the entire buffer is discarded. Preserve the supported earlier leg when the return position corroborates the path even if its own distance is uncertain.

`git diff --check main...HEAD` passed before the handoff update.

## Routine-use review of stop-and-go cycling and walking with fused fixes

Compared `0d6f2c94` against `main` at `ba790496` through the scheduler-driven session entry point. Run `& .codex-temp/trip-stats-additional-review/run-review.ps1 -Replay TripEverydayReview`. The app code was unchanged. Lint, test suites and device checks were skipped.

- A cyclist at the normal 20-second routed cadence brakes for two seconds, waits eight seconds, accelerates for three seconds and rides the remaining seven seconds. The two fixes report 5 m/s with 0.2 m/s speed accuracy and show 47.5 m of progress. With 5 m position accuracy on each fix the branch retains 10 seconds of moving time and 47.4 m. With 18 m accuracy and identical coordinates and speeds it credits 20 seconds of moving time, zero stationary time and the same distance. Main retains 10 seconds of moving time in both cases. Adding both accuracy radii as if they were observed progress makes weaker fixes count stopped time as movement.
- A steady Straight Line walk at 1.4 m/s reaches the 10-second cadence with position-derived movement from fused fixes without native speed. Give it two accepted fixes 10.2 seconds apart. Move the first fix 30 m laterally with reported accuracy of 16 m and put the second back on the walking line with 5 m accuracy. Both fixes still classify as moving. The branch credits 62.3 m for 28.6 m of actual travel. Main adds no distance during those two intervals. The branch credits 28.5 m in the accurate-position control and zero with the same lateral error and reported native speed. When neither fix reports speed, the sparse distance path accepts both the shift and its correction with no upper plausibility bound.

## Routine-use review of stop-and-go timing with delayed callbacks

Compared `16d455b5` against `main` at `ba790496` through the scheduler-driven session entry point. Run `& .codex-temp/trip-stats-additional-review/run-review.ps1 -Replay TripInterruptionReview`. The app code was unchanged. Lint, test suites and device checks were skipped.

Identical fused measurements through twelve ordinary slowdowns, stops and departures produce different trip statistics when only callback delivery time changes. In both routed and Straight Line navigation, the branch with three-second fixes reports 213 seconds moving, 120 seconds stationary and a 15 km/h moving average with immediate delivery. Deliver those same fresh fixes 2.5 seconds later and it reports 183 seconds moving, 90 seconds stationary and 17 km/h. Distance remains 880.3 m. Main's settled motion totals and distance are invariant. With fixed one-second updates and a one-second delay, the branch also loses 12 seconds of each classification and displays 18 instead of 17 km/h. The transition to UNKNOWN settles the prior evidence from the prior fix's receipt to the new fix's measurement. Mixing those clocks subtracts delivery latency at each stop and restart even though the same motion classifications and positions were accepted. Preserve the supported chronological prefix without bridging an unknown span or crediting distance twice.

Quick and longer manual pause and resume checks produced the expected distance break on the branch and did not reveal an additional regression.

## Routine-use recheck of route handoffs and arrival

Compared `05d3e2be` with `main` at `ba790496`. The current branch and main matched for route-start approach, intermediate and final stops, reroute and Round Trip arrival at ordinary one-second or three-second update rates. One-second routed and Straight Line stops, stationary sleep and wake, and provider recovery between turns also matched. Replayed these using `TripWaypointReview`, `TripRouteHandoffReview` and `TripRoutineFlowReview` with the local standalone replay script.

The new `TripBeelineArrivalReview` drove a road segment through a native or BRouter-appended final beeline to arrival. Both revisions requested the same intervals and emitted the same alerts at the same times. The one-second totals matched. Adaptive tracking recovered 6 seconds and 107.9 m through the expected sparse intervals on the branch. Run `& .codex-temp/trip-stats-additional-review/run-review.ps1 -Replay TripBeelineArrivalReview`.

The queued-fix and single-delayed-fix controls in `TripLifecycleReview` retained the intended sparse accounting changes. No additional meaningful regression was confirmed beyond the five already recorded. App code was unchanged. Lint, test suites and device checks were skipped.

## Routine-use review of moving-average coverage after reacquisition

Compared `7760fdcc` against `main` at `ba790496`. A Straight Line walking replay followed the 10-second acquisition cadence. It included one scheduled interval whose speed metadata did not support full moving-time credit and then a brief signal gap of 21 seconds. The recovery fix was accepted with UNKNOWN motion and contributed no distance. On the branch, moving time rose from 55 to 65 seconds as expected. The moving-average numerator stayed at 67.8 m, but the new coverage label rose from 45 to 55 seconds and the displayed speed fell from 5 to 4 km/h. The first subsequent accepted fix did not reverse the change. Main likewise credited the 10-second time-only prefix and presented a moving average without an explicit coverage label. The branch's stated coverage includes the time-only prefix even though its distance was dropped. Exclude such prefixes from moving-average coverage while keeping supported trip moving time.

Run `& .codex-temp/trip-stats-additional-review/run-review.ps1 -Replay TripAverageCoverageReview`. The app code was unchanged. Lint, test suites and device checks were skipped.

## Routine-use review of moving-average bias from GPS scatter

Compared `28b18423` against `main` at `ba790496`. The Straight Line session requested 10-second updates for a steady walk at 1.4 m/s. The next 50 fixes arrived on receipt at 10.1-second intervals, reported trustworthy native speed consistently and showed small along-track variations within their reported 6 or 7 m accuracy. Across three deterministic scatter sequences, the branch displayed a 6 km/h partial moving average and a 5 km/h maximum. The actual pace was 5.04 km/h during every included interval. With 7 m accuracy the branch also credited only 401 to 501 m of the 707 m walked. Without position scatter the branch credited 706.2 m and displayed 5 km/h. At exact 10-second intervals the branch and main credited about 699 m of 700 m with the same scatter and displayed a moving average of about 5 km/h. Main's existing sparse distance undercount omitted all 50 affected intervals at 10.1 seconds.

A cutoff applied independently to each sparse displacement drops the negative position errors that take progress below the summed accuracy radii. The corresponding durations are removed from the moving average, while intervals with positive errors remain and skew even the average for its stated coverage. This differs from a genuine speed change with legitimately partial coverage, and from a single speedless position jump. Evaluate progress across consecutive consistent observations or account for positional uncertainty across the whole covered period.

Run `& .codex-temp/trip-stats-additional-review/run-review.ps1 -Replay TripGpsScatterReview`. The app code was unchanged. Lint, test suites and device checks were skipped.

## Routine-use recheck of route guidance and consecutive sessions

Compared `f1c12b4f` with `main` at `ba790496` through the location session entry point. After a scheduled 60-second gap the two versions gave identical location interval, turn event and reroute decisions for an off-route reading that corrected and for a genuine departure that triggered a reroute.

Stopped the first trip while it had partial moving-average coverage and provisional detour travel, then started a Straight Line trip in the same session object. The initial dialog snapshot cleared motion, distance, fix count, max speed and screen counters. The branch also cleared moving-average exclusions. After ten one-second fixes, both versions reported seven seconds moving and 14.0 m on the new trip.

No additional meaningful regressions were confirmed. Run `& .codex-temp/trip-stats-additional-review/run-review.ps1 -Replay TripRestartGuidanceReview`. The app code was unchanged. Lint, test suites and device checks were skipped.

## Fix all seven open trip-statistics regressions

The user asked to fix all seven follow-up findings on this branch. Retain the scheduler and guidance behavior, the existing sparse stop and position-jump safeguards, and previously verified trip accounting. The work covers confirmed reroute and braking-rejoin continuity, conservative sparse stop and speedless position handling, measured timing through delayed callbacks, paired moving-average coverage, and aggregation of noisy slow progress. Implemented in the session and trip-accounting paths. The original full Gradle run used an earlier implementation and was stopped after reporting maintainability findings that prompted further refactoring. Its log is `.codex-temp/trip-stats-additional-review/fix-seven-validation.log`.

The final standalone replays recovered 24.0 m and two seconds through the immediate reroute and 55.0 m and six seconds through the braking rejoin. The cycling stop kept 47.4 m of supported distance and ten seconds of moving time. Both speedless position shifts and their corrections added zero distance, while the accurate control retained 28.5 m. The stop-and-go runs produced identical motion totals with immediate and delayed delivery. Reacquisition left the moving average at 5 km/h over 45 seconds. All three 7 m accuracy walking replays displayed 5 km/h and credited 674.9 to 699.3 m of the 707 m walked. Queued and ordinary delayed fixes, waypoint and beeline arrival, guidance verification, and new-trip resets passed their replay controls. The replay log is `.codex-temp/trip-stats-additional-review/fix-seven-final-replays.log`.

The final Gradle run passed all 112 focused tests per flavor, Android lint for Google Play and F-Droid, and the repository PMD complexity check. The log is `.codex-temp/trip-stats-additional-review/fix-seven-verified.log`. The usual Gradle 10 compatibility notice appeared. `git diff --check` passed. No device was attached for an on-device check.

```powershell
$filters = @()
foreach ($pattern in @('*NavigationSparseTravelRegressionTest','*NavigationSparseTripStatsIntegrationTest','*NavigationMovingEvidenceIntegrationTest','*NavigationTrip*','*NavigationStationarySleepTripStatsTest','*NavigationServiceLocationPauseTest','*NavigationReacquisitionRouteTest','*OffTrackPositionVerificationTest','*NavigationLocationMotionModelTest','*NavigationRouteDeviation*Test')) {
    $filters += @('--tests', $pattern)
}
.\gradlew.bat testGplayDebugUnitTest @filters testFdroidDebugUnitTest @filters lintGplayDebug lintFdroidDebug complexityCheck --offline --continue --max-workers 4 --console=plain
```

## Routine-use review after the seven fixes

Reviewed `a317efc4` against `main` at `ba790496` and the preceding branch revision `3520bdb0`. Two findings remain open.

- Straight Line walking with scheduled sparse fixes loses settled time and distance when callbacks are delayed. The session requested 10-second updates for a steady 1.4 m/s walk with accurate coordinates, reported accuracy of 6 m, and speed accuracy of 0.15 m/s. Over 50 intervals measured 10.1 seconds apart, the latest branch recorded 505.0 seconds and 706.2 m with prompt delivery, 492.5 seconds and 688.7 m at 0.5 seconds of delivery delay, and 442.4 seconds and 619.4 m at 2.5 seconds of delay. The preceding branch revision recorded 505.0 seconds and 706.2 m in all three variants. Main's existing sparse distance cutoff omitted the connectors. The walking aggregation posts a receipt-based prefix before corroboration. When the measured pair is confirmed, the settled boundary prevents recovering the uncredited time between measurement and receipt and prorates away distance. Restore the full confirmed measured span while avoiding duplicate credit of the prefix.
- The live moving timer can count backward on an ordinary late callback. Both routed and Straight Line sessions accepted fixes measured every three seconds during steady travel. When a callback arrived 2.5 seconds late, moving time fell from 26.0 seconds at the previous simulated tick to 24.0 seconds on callback, and dropped again on each subsequent late callback. Main's timer advanced through the same stream. The branch settles using measurement timestamps while its live snapshot starts counting at receipt. Align the live interval with the settled time boundary while preserving motion expiry.

Run the standalone session replays with `& .codex-temp/trip-stats-additional-review/run-latest-review.ps1 -Replay TripWalkingCadenceFollowup` and `& .codex-temp/trip-stats-additional-review/run-latest-review.ps1 -Replay TripLiveTimerFollowup`. For these comparisons, `HEAD` is the reviewed app code. The off-route follow-up replay matched main's settled totals after verification for a U-turn, a pull-over, a curved rejoin, and a longer detour. The review skipped lint, the test suites, and device checks.

## Additional routine-use review of walking pace changes

Reviewed `3a2d7770` against `main` at `ba790496` and the preceding implementation at `3520bdb0`. One further regression is open. In a Straight Line walk with fused fixes that reported 3 m accuracy and no native speed, the scheduler requested 10-second updates. With fixes measured and delivered every 10.1 seconds, increasing pace from 0.7 to 1.4 m/s resulted in five consecutive moving fixes with no credited distance over 50.5 seconds. After twelve fixes the current branch recorded 98.9 m of 169.7 m travelled and the preceding implementation recorded 169.2 m. The 0.9 to 1.6 m/s replay skipped the first four connectors. A constant pace, native-speed readings, and fixes at exactly 10 seconds served as controls. Main already omitted distance across gaps over 10 seconds.

The speedless sparse distance ceiling uses the previous fix's position-derived speed, averaged from the oldest coherent reference up to 150 seconds back. Sustained progress at the new pace can therefore be rejected for several fixes while the old pace remains in the reference. Retain the single-correction safeguard and allow several consistent recent positions to corroborate a pace increase.

Run `& .codex-temp/trip-stats-additional-review/run-latest-review.ps1 -Replay TripWalkingPaceFollowup` for the pace checks. `TripOrdinaryProviderFollowup` also matched main's distance and settled time for one-second routed and Straight Line walking and GPS–fused–GPS handoffs with and without a short signal gap. Moving-average coverage excluded handoff time with no distance connector as designed. Lint, the test suites, and device checks were skipped.

## Settle trip motion on the measurement timeline

The user approved replacing independent moving-time accumulation with tracked time minus stationary time. Store paused time separately and derive unclassified time from the remainder of elapsed time. Start live credit at the monotonic measurement boundary and cap it at the existing observation deadline. Pause settles and clears the current observation, including confirmed hardware sleep cancelled by the pause. Resume establishes a new boundary for connectors. Receipt-time delivery gates and route guidance continue to operate independently.

Pending walking intervals keep their supported prefix available to the live snapshot while waiting for the next fix. The accumulator settles the selected measured interval or supported fallback once. When speedless walking exceeds the old pace estimate, independent, similarly paced forward legs can corroborate both distances. The position-only check retains the absolute walking limit and the accuracy and direction safeguards. Moving-average coverage still requires distance and corresponding moving time. The three open findings above have focused regression coverage, along with pause, sleep cancellation, and delayed receipt of fresh fixes.

The original walking replay now reports 505.0 seconds and 706.2 m with prompt delivery and with 0.5 or 2.5 seconds of delay. The live timer is continuous on ordinary late moving callbacks in both navigation modes. The speedless pace change credits both legs after the first follow-up and finishes at 169.2 m. The queued-fix replay credits the full 374.6 m, matching prompt delivery. Stop-and-go replays give the same settled totals at all tested callback delays. Immediate reroute, braking rejoin, conservative stop-and-go time, the speedless correction guard, beeline arrivals, and consecutive sessions retained their expected behavior. See `.codex-temp/trip-stats-additional-review/timeline-replays.log`.

The full Gradle run passed 2,570 Google Play and 2,430 F-Droid unit tests, both lint tasks, and PMD. Its log is `.codex-temp/trip-stats-additional-review/timeline-final-validation.log`. After the final cached-fix guard was added, the direct JUnit replay passed 38 tests. The final Gradle run passed 116 focused tests per flavor, both Android lint tasks, and PMD. Its log is `.codex-temp/trip-stats-additional-review/timeline-final-verified.log`. `git diff --check` passed. No device appeared in `adb devices -l`.

```powershell
.\gradlew.bat testGplayDebugUnitTest testFdroidDebugUnitTest lintGplayDebug lintFdroidDebug complexityCheck --offline --continue --max-workers 4 --console=plain
```

```powershell
$filters = @('--tests', '*NavigationTrip*', '--tests', '*NavigationSparseTravelRegressionTest', '--tests', '*NavigationSparseTripStatsIntegrationTest', '--tests', '*NavigationMovingEvidenceIntegrationTest', '--tests', '*NavigationStationarySleepTripStatsTest', '--tests', '*NavigationServiceLocationPauseTest', '--tests', '*NavigationProviderRecoveryGuidanceTest', '--tests', '*NavigationArrivalLifecycleTest', '--tests', '*OffTrackPositionVerificationTest')
.\gradlew.bat testGplayDebugUnitTest @filters testFdroidDebugUnitTest @filters lintGplayDebug lintFdroidDebug complexityCheck --offline --continue --max-workers 4 --console=plain
```

## Routine-use review after the measurement timeline fix

Compared `e4c6f5ec` with `main` at `ba790496`. One regression remains in the trip-only off-route verifier. At the requested 8-second cadence, a routed session travelling at 8 m/s accepted a fix 16 m from the route centerline with 4 m reported accuracy. It then accepted an on-route fix at the requested 1-second follow-up. With prompt delivery the branch settled 65.6 m and 9 seconds through the rejoin. With the same measurements delivered 2.5 seconds late, the branch settled zero distance and 8 seconds. Main retained 7.4 m for the rejoin connector in the delayed run. An additional scheduled on-route fix left the branch's 65.6 m deficit relative to its prompt-delivery control intact. The verifier measures from the preceding fix's measurement to the current callback receipt, so delivery latency can start a sparse verification window even when the measured gap is within the ordinary 10-second evidence window. Use the measured gap for trip verification while retaining the existing guidance verification and sparse-correction guard.

Run `& .codex-temp/trip-stats-additional-review/run-current-review.ps1 -Replay TripReviewCurrent`. The one- and three-second walking controls matched main. `TripRoutineFlowReview` matched for ordinary stops, hardware sleep and wake, and guidance through provider recovery. The recovery replay omitted five seconds of explicit paused time as specified. App code was unchanged. Lint, the test suites, and device checks were skipped.

## Routine-use review of the live timers at stops and departures

Compared `c0844fae` with `main` at `ba790496` using the regular stop-and-go cycling replay. At one- and three-second fix cadences, with 2.5 seconds of delivery delay, both routed and Straight Line navigation reduced the displayed moving time by two seconds at each of twelve stops. The stationary timer dropped by two seconds on each departure. At the one-second cadence, the first stop displayed 19 s and then 17 s, and the first departure displayed 14 s and then 12 s of stationary time. The previous render was half a second before the callback. Main's displayed counters advanced or held across the same transitions. Distance and settled motion totals matched main. The live snapshot extrapolates the previous classification up to the render time, then the next snapshot closes that classification at the earlier measurement when the incoming fix has unknown motion. The steady-travel timer fix does not cover this transition. Preserve the measured totals while making the provisional portion clear in the dialog or keeping it out of the displayed totals.

Run `& .codex-temp/trip-stats-additional-review/run-current-review.ps1 -Replay TripLiveTransitionsReview`. `TripBeelineArrivalReview` matched main's turn and arrival events for native and appended beelines at fixed and adaptive cadences. App code was unchanged. Lint, the test suites, and device checks were skipped.

## Routine-use review of GPS corrections along the route

Compared `90c41d72` with `main` at `ba790496`. A cyclist approaching a turn at 4 m/s advanced 48 m during the scheduled 12-second interval. The fix landed 24 m ahead on the same road, within its reported 24 m accuracy. Three seconds later, the requested follow-up landed at the cyclist's actual position with 4 m accuracy. Speed, speed accuracy and forward bearing agreed across the fixes. Both revisions requested the same intervals and stayed on the route. Through the correction, the branch added 69.6 m for the first connector and 9.6 m for the shorter connector back, crediting 79.2 m for 60.0 m of actual travel. Another two fixes left the branch at 103.2 m for 84.0 m of travel. Main skipped the 12-second connector and added only the 9.6 m correction through the second fix. A 20 m overshoot also produced a 13.1 m overcount, while the accurate control credited 123.9 m of 124.0 m. The trip-only off-route verifier never starts because the overshoot lies along the mapped road. The sparse speed ceiling permits the first displacement in isolation, and the shorter interval then treats the backward correction as additional distance. Corroborate the long connector with the short follow-up when travel direction contradicts the apparent reversal.

Run `& .codex-temp/trip-stats-additional-review/run-current-review.ps1 -Replay TripPositionCorrectionsReview`. `TripWaypointReview` matched main for ordinary route-start handoff, intermediate stops, and final arrival. App code was unchanged. Lint, the test suites, and device checks were skipped.

## Routine-use recheck of recovery and trip completion

Compared `6fc94096` with `main` at `ba790496`. No additional meaningful regression was confirmed. Routed and Straight Line sessions matched for stationary sleep and departure with immediate or delayed callbacks, and GPS–fused–GPS handoffs retained the same distance and settled time with and without a short signal interruption. The current branch recovered the expected distance on delayed on-route fixes and kept the moving average paired with measured distance through a crosswalk stop. Automatic reroute and Round Trip replays matched turn and arrival events, accepted-fix count, and settled trip statistics at one- and three-second fix cadences. A consecutive trip cleared its previous counters, and the reroute and correction controls agreed with main on guidance.

Ran `TripLifecycleReview`, `TripOrdinaryProviderFollowup`, `TripRouteHandoffReview`, and `TripRestartGuidanceReview` with `& .codex-temp/trip-stats-additional-review/run-current-review.ps1 -Replay <name>`. Output is in `.codex-temp/trip-stats-additional-review/recovery-arrival-review.log`. App code was unchanged. Lint, the test suites, and device checks were skipped.

## Fix the three regressions from the final reviews

The user asked to fix all three open findings on `codex/trip-stats-gps-cadence`. Trip-only position verification now measures gaps and corroboration on the fix timeline. The Trip Stats dialog shows settled moving and stationary times so an observation cannot retract time shown during a previous refresh. Elapsed and screen times still advance between fixes. For a plausible forward overshoot, hold the sparse interval for an ordinary follow-up. A more accurate fix that appears to reverse position despite consistent forward course can replace the two distances with their corroborated net progress. A genuine change of course keeps both eligible legs. The existing walking corroboration, normal sparse settlement, and guidance timing still apply.

The three focused checks reproduced the issues before the fix. See `.codex-temp/trip-stats-additional-review/fix-three-reproduction.log`. The full Gradle run passed all 2,573 Google Play and 2,433 F-Droid tests and both lint tasks. PMD flagged class complexity, so the position checks were split and interval settlement was simplified. The revised source passed a standalone PMD check and 69 focused JVM tests. The final Gradle run passed 120 focused tests per flavor, both Android lint tasks, and PMD. Its log is `.codex-temp/trip-stats-additional-review/fix-three-final-verified.log`. `git diff --check` passed. No device appeared in `adb devices -l`.

Compared the pre-fix branch with the working version using `& .codex-temp/trip-stats-additional-review/run-three-fix-replays.ps1`. The delayed detour matched prompt delivery at 65.6 m and nine settled seconds through the rejoin. The formatted moving and stationary counters never decreased through stop-and-go at one- and three-second fix cadences. The cycling replay with a 24 m overshoot credited 59.9 m through the correction and 83.9 m through another two fixes, compared with 60.0 m and 84.0 m travelled. Walking scatter, stationary sleep, delayed on-route fixes, and a consecutive trip retained their expected results. See `.codex-temp/trip-stats-additional-review/fix-three-replays.log`.

```powershell
.\gradlew.bat testGplayDebugUnitTest testFdroidDebugUnitTest lintGplayDebug lintFdroidDebug complexityCheck --offline --continue --max-workers 4 --console=plain

$filters = @()
foreach ($pattern in @('*NavigationTrip*','*NavigationSparseTravelRegressionTest','*NavigationSparseTripStatsIntegrationTest','*NavigationMovingEvidenceIntegrationTest','*NavigationStationarySleepTripStatsTest','*NavigationServiceLocationPauseTest','*NavigationProviderRecoveryGuidanceTest','*NavigationArrivalLifecycleTest','*OffTrackPositionVerificationTest')) {
    $filters += @('--tests', $pattern)
}
.\gradlew.bat testGplayDebugUnitTest @filters testFdroidDebugUnitTest @filters lintGplayDebug lintFdroidDebug complexityCheck --offline --continue --max-workers 4 --console=plain
```

## Routine-use review after the timing and correction fixes

Compared `f783ed4d` with `main` at `ba790496`. One additional regression is open. A steady 1.4 m/s Straight Line walk received fresh fixes every 10.1 seconds against a 10-second request. Every third fix landed 12 m sideways with reported accuracy of 12 m. The other fixes stayed on the walking line with 4 m accuracy. Over 48 intervals the branch recorded 744.8 m of 678.7 m travelled and displayed a moving average of 6 km/h. The accurate control recorded 678.0 m and displayed 5 km/h. Main omitted the distance across gaps over 10 seconds. The paired walking check rejects the zigzag as incoherent, then the fallback counts its individually plausible legs. A follow-up should retain corroborated forward progress without adding the sideways error and its correction to the trip path. Run `& .codex-temp/trip-stats-additional-review/run-current-review.ps1 -Replay TripPositionCorrectionsReview` and compare the `walk 100ms extra everyThird=true` rows at 0 m and 12 m.

`TripRoutineFlowReview`, `TripWaypointReview`, `TripBeelineArrivalReview`, and `TripRestartGuidanceReview` retained the expected one-second stop and sleep accounting, route and provider handoffs, turn and arrival events, and the trip reset. The provider-recovery replay omitted the five-second explicit pause as designed. App code was unchanged. Lint, the test suites, and device checks were skipped.

## Routine-use review after a brief GPS interruption

Compared the app code at `80879ea0` with `main` at `ba790496`. One further trip-statistics regression is open. With fixed one-second updates, a driver travelling about 46 km/h briefly lost GPS. The first fix after a 12-second gap was 31 m from the route centerline. Accurate fixes resumed at one-second intervals and followed a steady merge back onto the route with 4 m reported accuracy. Through the first on-route fix five seconds later, main credited 64.0 m and five seconds after reception resumed. The branch credited neither. The deficit persisted through subsequent on-route fixes. Both versions omitted the connector across the interruption and made the same guidance decisions without rerouting. The same loss reproduced for gaps of 11–14 seconds, and a 27 m initial offset at 5 m accuracy lost 51.2 m and four seconds. The on-route recovery and the 10-second gap controls matched main.

An off-route fix starts trip verification when the measured gap exceeds 10 seconds, even at the fixed one-second setting where the missed updates cannot form a sparse connector. On rejoin, it drops its buffered one-second fixes before the six-second movement check can corroborate them. Preserve supported travel after reception returns while continuing to break the connection across the missing fixes.

Run `& .codex-temp/trip-stats-additional-review/run-current-review.ps1 -Replay TripBriefSignalReturnReview`. The output is in `.codex-temp/trip-stats-additional-review/brief-signal-return-review.log`. The existing `TripOrdinaryProviderFollowup`, `TripLifecycleReview`, and `TripEverydayReview` replays retained the intended provider handoff, stationary sleep, delayed-fix, and sparse stop-and-go results. Lint, the test suites, and device checks were skipped.

## Routine-use review of variable-speed traffic

Compared the app code at `406d2d6f` with `main` at `ba790496`. One further trip-statistics regression is open. The routed session requested 60-second updates on a straight road. A driving replay sampled 12 m/s (43 km/h) at each fix, accelerated to 18 m/s (65 km/h) between fixes, and stopped at a traffic light in each of three intervals. With varied stop timing and 52 seconds stopped in total, the branch recovered 1,896.9 m of 1,899.0 m travelled, then credited all 180 seconds as moving. The run with three 20-second stops also credited all 180 seconds as moving. Sampling the same trajectories every second recorded all 52 or 60 stationary seconds on both revisions. At the sparse cadence, main retained 30 seconds of moving time and left the rest unclassified.

The sparse movement check compares progress with 80% of the mean speed at the two fixes. The earlier stop-and-go controls used the same speed at the endpoints and at cruise. Faster travel between fixes can make the check pass through ordinary full stops. Distance remains supported in this replay. Continuous moving time needs separate evidence.

Run `& .codex-temp/trip-stats-additional-review/run-current-review.ps1 -Replay TripVariableSpeedTrafficReview`. The output is in `.codex-temp/trip-stats-additional-review/variable-speed-traffic-review.log`. `TripInterruptionReview` matched the expected settled distance and times for ordinary stops with immediate and delayed callbacks at one- and three-second cadences. Its manual pause controls broke the distance connection and excluded the pause as designed. Lint, the test suites, and device checks were skipped.

## Routine-use recheck of route transitions

Compared `bd434b44` with `main` at `ba790496`. No additional meaningful regression was confirmed. Manual intermediate-target skips in routed and Straight Line navigation produced matching turn and arrival events at fixed and adaptive update rates. Fixed-rate trip totals matched. The routed adaptive replay recovered 100.7 m and six seconds across scheduled gaps. Automatic reroute and Round Trip replays matched turn and arrival events, accepted-fix count, and settled trip statistics at one- and three-second update rates. Native and appended destination beelines matched guidance and arrival timing at fixed and adaptive update rates.

Ran `TripTargetSkipReview`, `TripRouteHandoffReview`, and `TripBeelineArrivalReview` with `& .codex-temp/trip-stats-additional-review/run-current-review.ps1 -Replay <name>`. Output is in `.codex-temp/trip-stats-additional-review/transition-recheck-<name>.log`. Lint, the test suites, and device checks were skipped.

## Fix the three remaining routine-use regressions

The user asked to fix all three open findings on `codex/trip-stats-gps-cadence`. The branch now recognizes a poorer middle walking position as lateral scatter when the reliable surrounding positions, speed and measured course corroborate forward travel. Trip-only off-route verification now starts on an eligible scheduled connector. A missed one-second update stream resumes ordinary trip accounting while guidance keeps its original verification policy. For sparse intervals with two endpoints, continuous moving credit also requires the progress shortfall to stay within three seconds at the measured mean speed. The trip still credits supported distance and leaves ambiguous time unclassified. Endpoints alone cannot detect a stop exactly offset by faster travel.

The before-and-after session replays restored the walking total from 744.8 m to 678.0 m for 678.7 m travelled and restored the moving average from 6 to 5 km/h. The brief GPS interruption retained 64.0 m and five seconds after reception resumed without connecting across the gap. The minute-cadence traffic replay retained 1,896.9 m and credited 30 supported seconds across three minutes, down from 180. The one-second traffic control continued to record the actual 52 stopped seconds. Delayed on-route fixes and manual target-skip guidance matched their controls. Replay logs are under `.codex-temp/trip-stats-additional-review/open-trip-fix-*.log`. The initial focused JVM run passed 72 tests. The initial Gradle run (log `open-trip-fix-gradle.log` in the same directory) ran both lint tasks and flagged complexity in a settlement method and a test class. It was stopped after the corrections superseded its source. The settlement now shares the same eligibility check as trip-only verification, and the new regression checks live together in the focused test class. The final direct JUnit run passed all 72 tests. The final reroute and Round Trip replays matched turn events, arrival and trip totals. No device appeared in `adb devices -l`.

The final Gradle run passed all 123 focused tests per flavor, both Android lint tasks, and the PMD complexity check. The log is `.codex-temp/trip-stats-additional-review/open-trip-fix-verified.log`. The command below reproduces the final check. `git diff --check` passed.

```powershell
$filters = @()
foreach ($pattern in @('*NavigationTrip*','*NavigationSparseTravelRegressionTest','*NavigationSparseTripStatsIntegrationTest','*NavigationMovingEvidenceIntegrationTest','*NavigationStationarySleepTripStatsTest','*NavigationServiceLocationPauseTest','*NavigationProviderRecoveryGuidanceTest','*NavigationArrivalLifecycleTest','*OffTrackPositionVerificationTest')) {
    $filters += @('--tests', $pattern)
}
.\gradlew.bat testGplayDebugUnitTest @filters testFdroidDebugUnitTest @filters lintGplayDebug lintFdroidDebug complexityCheck --offline --continue --max-workers 4 --console=plain
```

## Routine-use review of quick rejoins after a scheduled GPS update

Compared `f012dad0` with `main` at `ba790496`. One additional regression is open. At the requested 12-second cadence, a driver travelling about 47 km/h received a fix 36 m off the mapped route and then followed a steady merge toward it. All fixes had 4 m reported position accuracy and reliable native speed and course. Both revisions requested one-second follow-ups. When the fifth follow-up returned inside the route corridor, main had credited 64.9 m and five seconds of moving time since the off-route fix. The branch credited zero distance and zero moving time for that segment. No route recalculation was requested. At the requested 20-second cadence, the same merge received three-second follow-ups and the branch recovered all 77.9 m and six seconds observed through the return fix, matching main.

The trip verifier can discard the dense follow-ups when they get back inside the corridor before the six-second movement window settles. Its turn check requires two legs of at least two seconds and uses adjacent fixes, so it cannot corroborate the one-second legs. A follow-up should preserve corroborated post-gap travel at the rapid cadence while continuing to reject an isolated GPS correction and avoiding a connector across the unverified scheduled gap. This case starts with a scheduled update arriving as requested. The earlier recovery fix covers an interruption to a fixed one-second stream.

Run `& .codex-temp/trip-stats-additional-review/run-current-review.ps1 -Replay TripScheduledRejoinReview`. The output is in `.codex-temp/trip-stats-additional-review/scheduled-rejoin-review.log`. `TripPositionCorrectionsReview` also retained the existing walking scatter and forward overshoot fixes. Lint, the test suites, and device checks were skipped.

## Routine-use review of steady cycling with minute GPS updates

Compared `ee86500f` with `f783ed4d` and `main` at `ba790496`. The scheduler requested all twelve one-minute fixes in a steady 4 m/s cycling replay. Each fix reported 12 m position accuracy and 0.2 m/s speed accuracy. Two patterns of along-road drift stayed inside the reported accuracy and ended at the actual position. Over 12 minutes of uninterrupted movement, the branch credited 7 min 50 s for the first pattern and 10 min 20 s for the slower drift. The branch credited 2,876.8 m of 2,880.0 m travelled in both cases. `f783ed4d` credited all 12 minutes in both cases and measured 14.38 km/h. The branch credited all 12 minutes when supplied with accurate positions and the same reported accuracy. `main` already counted only two minutes and zero distance at this cadence. The first drift pattern also raised the branch's moving average to 15.14 km/h by including more fixes where the position error increased measured progress.

The three-second limit added in `f012dad0` evaluates net displacement for each interval independently. At 4 m/s, a change in position error of just over 12 m reduces the interval from 60 seconds to the 10-second prefix, even when adjacent fixes recover that much measured progress. Preserve the protection against traffic stops when investigating whether adjacent, consistent observations can distinguish temporary position drift from sustained missing movement.

Run `& .codex-temp/trip-stats-additional-review/run-long-cadence-review.ps1 -Replay TripLongCadenceScatterReview`. Results are in `.codex-temp/trip-stats-additional-review/long-cadence-scatter-review.log`. The `TripVariableSpeedTrafficReview` control still credited 30 supported seconds across 180 seconds in both sparse traffic profiles and retained supported distance. `git diff --check main...HEAD` passed. Lint, the test suites, and device checks were skipped.

## Routine-use recheck of pauses, recovery, and arrival

Compared `d0ed57f3` with `main` at `ba790496`. No additional meaningful regression was confirmed. Routed and Straight Line stop-and-go replays matched main's settled moving time, stationary time, and distance at one- and three-second fix cadences, including callbacks delayed by up to 2.5 seconds. The branch excluded explicit pauses and kept moving-average coverage paired with measured distance. Stationary sleep and wake, ordinary walking, and GPS–fused–GPS handoffs matched main's settled motion and distance.

Route-start handoff, intermediate stops, manual skips, automatic rerouting, Round Trip completion, and native and appended beeline arrivals produced the same guidance and arrival decisions. Fixed-cadence trip totals matched in these replays. The adaptive beeline and routed target-skip replays recovered distance across eligible sparse intervals.

Ran `TripInterruptionReview`, `TripLifecycleReview`, and `TripOrdinaryProviderFollowup` with `& .codex-temp/trip-stats-additional-review/run-further-lifecycle-review.ps1 -Replay <name>`. Ran `TripRouteHandoffReview`, `TripWaypointReview`, `TripBeelineArrivalReview`, and `TripTargetSkipReview` with `& .codex-temp/trip-stats-additional-review/run-current-review.ps1 -Replay <name>`. Logs are in `.codex-temp/trip-stats-additional-review/further-lifecycle-*.log`. `git diff --check main...HEAD` passed. Lint, the test suites, and device checks were skipped.

## Fix quick rejoins and sparse moving time under GPS drift

The user asked to fix both open findings. Quick returns can corroborate post-gap travel from two independently timed groups of rapid fixes when the path, native speed, and native course agree. A scheduled timing shortfall can be corroborated by adjacent measurements with opposing position error and sufficient combined progress under the existing limit. The repair preserves the supported distance during the decision and pairs it with the recovered duration in the moving average. Each surplus is used at most once. `SPECIFICATION.md` records both policies.

The focused checks failed on the original code with 0 of 5 moving seconds after the quick rejoin and 470 of 720 moving seconds during steady cycling. The revised code passed 76 focused JVM tests. The before-and-after replays recovered 64.9 m and five seconds at the quick rejoin, and all 12 minutes at 14.38 km/h for both steady cycling patterns. The traffic-stop replay still credited 30 supported seconds across 180 seconds, and the walking scatter and forward overshoot controls matched their prior results. Run `& .codex-temp/trip-stats-additional-review/run-trip-recovery-replay.ps1 -Replay <name>` for `TripScheduledRejoinReview`, `TripLongCadenceScatterReview`, `TripVariableSpeedTrafficReview`, and `TripPositionCorrectionsReview`. Logs are in `.codex-temp/trip-stats-additional-review/trip-recovery-Trip*.log`. No device appeared in `adb devices -l`.

The initial Gradle run passed all 2,581 Google Play and 2,441 F-Droid tests and both lint tasks. Its PMD finding prompted a small refactor to connector validation. The final Gradle run passed all 127 focused tests per flavor, both Android lint tasks, and PMD. `git diff --check` passed. The logs are `.codex-temp/trip-stats-additional-review/trip-recovery-gradle.log` and `.codex-temp/trip-stats-additional-review/trip-recovery-final-verified.log`.

```powershell
.\gradlew.bat testGplayDebugUnitTest testFdroidDebugUnitTest lintGplayDebug lintFdroidDebug complexityCheck --offline --continue --max-workers 4 --console=plain

$filters = @()
foreach ($pattern in @('*NavigationTrip*','*NavigationSparseTravelRegressionTest','*NavigationSparseTripStatsIntegrationTest','*NavigationMovingEvidenceIntegrationTest','*NavigationStationarySleepTripStatsTest','*NavigationServiceLocationPauseTest','*NavigationProviderRecoveryGuidanceTest','*NavigationArrivalLifecycleTest','*OffTrackPositionVerificationTest')) {
    $filters += @('--tests', $pattern)
}
.\gradlew.bat testGplayDebugUnitTest @filters testFdroidDebugUnitTest @filters lintGplayDebug lintFdroidDebug complexityCheck --offline --continue --max-workers 4 --console=plain
```

## Routine-use review of short and turning rejoins

Compared `eeb6516b` with `main` at `ba790496`. One trip-statistics regression remains. In a routed replay at 43 km/h with 4 m GPS accuracy, a scheduled 12-second update landed off route and triggered one-second follow-ups. A four-second turning rejoin recorded 48.1 m and four moving seconds on main. The branch discarded the entire segment. A three-second straight rejoin also lost 36.0 m and three moving seconds. The five-second straight control retained 59.9 m and five moving seconds on both revisions. The replays requested the same guidance intervals and never requested rerouting.

`NavigationTripDetourStats.returnToRoute` drops the buffered intervals when corroboration fails. Grouped rapid fixes require at least four seconds and consistent course across every connector. The separate turn check looks at adjacent fixes and requires each leg to span at least two seconds. Preserve corroborated travel through a genuine turn while retaining protection against a GPS correction.

Run `& .codex-temp/trip-stats-additional-review/final-head-review/run-turning-rejoin-review.ps1` and compare the `12000 28 turns=false`, `12000 42 turns=true`, and `12000 42 turns=false` rows. The log is `.codex-temp/trip-stats-additional-review/final-head-review/turning-rejoin-review.log`. Code inspection covered the remaining trip timing, dialog, pause, recovery and guidance changes, with no other significant regression confirmed. Lint, the test suites, and device checks were skipped.

## Routine-use review of the GPS drift fix in stop-and-go traffic

One additional regression is open. The app requested one-minute GPS fixes for a 12-minute cycling replay with six traffic-light stops lasting 16–22 seconds. With accurate positions and 12 m reported accuracy, the current branch credited all 12 minutes as moving, including 1 min 56 s spent stopped. Sampling the same ride every second recorded all 1 min 56 s as stationary. Before the drift fix (`f012dad0`), the sparse replay credited seven minutes as moving and left the rest unclassified. Both versions recorded 2,868.6 m of 2,871.8 m travelled. The steady cycling and repeated-stop controls without extra progress in a neighboring minute matched between the two revisions.

`NavigationTripSparseTiming.confirmsWithHistory` uses extra progress from a faster minute to close a slower minute that fails its own continuous-movement check. The replay has real differences in pace between minutes, so the extra progress does not establish movement during the slower minute. Preserve the supported distance and the uncertainty in moving time when neighboring progress is consistent with both GPS drift and real variation in pace.

Run `& .codex-temp/trip-stats-additional-review/final-head-review/run-alternating-traffic-review.ps1` and compare the `Varied cruising speeds and stop durations` rows for `main`, `before-drift`, and `HEAD`. Output is in `.codex-temp/trip-stats-additional-review/final-head-review/alternating-traffic-review.log`. The earlier waypoint, route handoff, restart, pause, provider recovery, and beeline arrival scenarios were also replayed against `main` using the current app code. No separate significant regression was confirmed in those scenarios. Lint, the existing test suites, and device checks were skipped.

## Routine-use recheck with recorded location streams

No additional significant regression was confirmed. Replayed the recorded GNSS departure, poor-signal approach, fused departure, and legacy provider handover traces through the trip session on `main` (`ba790496`) and the current app code (`eeb6516b`). Both revisions accepted the same fixes, made the same motion classifications, and recorded the same distances at original delivery timing and with 1 or 2.5 seconds of extra delay. The branch kept the poor-signal approach's moving time stable across those delivery delays. One-second walking replays with positions rounded to 1–3 m and with or without reported course produced matching distance, moving time, and moving averages.

Run `& .codex-temp/trip-stats-additional-review/final-head-review/run-recorded-streams-review.ps1` after the turning-rejoin replay prepares the compiled revision directories. See `.codex-temp/trip-stats-additional-review/final-head-review/recorded-streams-review.log`. Lint, the existing test suites, and device checks were skipped.

## Fix short rejoins and ambiguous sparse moving time

The user asked to fix both open regressions. Rapid rejoins now corroborate short, independently timed legs using measured speed, trustworthy course, and position accuracy. The course check follows turns across one or more connectors. Ambiguous sparse moving intervals keep supported distance and the original motion prefix. The remaining time stays unclassified because the same fix sequence can reflect either GPS drift or a real change in pace. The specification records both policies.

The focused checks reproduced the losses of three and four moving seconds and reproduced the traffic replay's 720-second moving total before the fix. All 80 focused JVM checks passed with the revised code, including a gradual turn across one-second fixes. Run `& .codex-temp/trip-stats-additional-review/run-trip-recovery-focused.ps1` before committing and `& .codex-temp/trip-stats-additional-review/final-head-review/run-fix-both-replays.ps1` against the compiled baseline. Logs are under `.codex-temp/trip-stats-additional-review/final-head-review/`. No device appeared in `adb devices -l`.

The before-and-after replays recovered 36.0 m and three seconds for the short straight rejoin and 48.1 m and four seconds for a turning or gradual rejoin. The varied traffic-light replay retained 2,868.6 m and credited seven minutes of supported movement out of 12 minutes elapsed. The one-second replay recorded all 1 min 56 s of stationary time. The steady cycling control with accurate fixes retained all 12 moving minutes. Both drift profiles kept 2,876.8 m of distance and credited 7 min 50 s and 10 min 20 s of supported movement. The walking scatter and sparse forward position correction controls retained their measured totals.

The initial broad Gradle run flagged reassigning a test parameter. It was stopped after the course and test revisions superseded its inputs. The final Gradle run passed 131 focused tests in each flavor, both Android lint tasks, and PMD. See `fix-both-verified.log` in the same directory. `git diff --check` passed.

```powershell
$filters = @()
foreach ($pattern in @('*NavigationTrip*','*NavigationSparseTravelRegressionTest','*NavigationSparseTripStatsIntegrationTest','*NavigationMovingEvidenceIntegrationTest','*NavigationStationarySleepTripStatsTest','*NavigationServiceLocationPauseTest','*NavigationProviderRecoveryGuidanceTest','*NavigationArrivalLifecycleTest','*OffTrackPositionVerificationTest')) {
    $filters += @('--tests', $pattern)
}
.\gradlew.bat testGplayDebugUnitTest @filters testFdroidDebugUnitTest @filters lintGplayDebug lintFdroidDebug complexityCheck --offline --continue --max-workers 4 --console=plain
```

## Routine-use review after the short rejoin and sparse timing fixes

Compared `cdf72779` with `main` at `ba790496`. No additional high-impact regression was confirmed. Standalone session replays produced matching guidance and arrival events for intermediate stops, manual target skips, automatic rerouting, Round Trip completion, and native and appended beelines. The branch recovered supported travel at adaptive cadence. Consecutive sessions reset their counters. One-second stationary sleep and wake matched main, and provider recovery preserved distance while excluding the paused time. Recorded GNSS and fused streams retained their accepted fix counts, motion classifications, and distances with original delivery timing and added delays of one and 2.5 seconds.

Compared `TripEverydayReview`, `TripRoutineFlowReview`, `TripWaypointReview`, `TripRouteHandoffReview`, `TripBeelineArrivalReview`, `TripRestartGuidanceReview`, `TripTargetSkipReview`, `TripRecordedStreamsReview`, and a standalone fixed-cadence stop-and-go and recovery replay. The sources and output are under `.codex-temp/trip-stats-additional-review/`. The latest comparison logs are in its `current-head-regression-review` directory. Ran `git diff --check origin/main...HEAD`. The review skipped lint, the test suites, and device checks. App code was unchanged.
