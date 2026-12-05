# Background restriction diagnostics and startup guidance

The user requested fixes for the three findings from review of `736737c7` against `origin/main` at `4900c919`. Continue on `codex/background-restriction-diagnostics`.

- Apply the route-mode switch when a shared location arrives while the startup advisory is open. Keep applying the location itself after startup continues.
- When Android reports a restriction on Samsung, open the app's Battery settings via app details and explain the Device Care alternative. Keep the Device Care shortcut available for checking Samsung's sleeping-app policy when Android reports no restriction or cannot report a status.
- Open app details on Pixel and explain both the Android 12–13 Battery options and the newer background usage switch. Localize the shared instructions in all supported app languages.

Implemented the changes in `MainActivity`, `AndroidBackgroundRestriction`, and all 18 app string catalogs. The Robolectric coverage exercises a shared address from Round Trip mode while the advisory is open and the Samsung and Pixel settings paths. `SPECIFICATION.md` now records the behavior. XML parsing found exactly one new string and one app-name placeholder in each catalog.

The focused validation below passed. F-Droid and Google Play each ran 80 tests with zero failures, errors or skips. Debug lint passed for both variants, and PMD and `git diff --check` passed. Gradle reported its existing deprecation notice. No build is running. No phone was connected for on-device verification.

```powershell
$reviewFilters = @('--tests','*MainActivityBackgroundRestrictionTest','--tests','*AboutBackgroundRestrictionRobolectricTest','--tests','*AboutPermissionStatusRowsRobolectricTest','--tests','*AndroidFirstRunPermissionsTest','--tests','*MainActivityFirstRunSetupTest','--tests','*MainActivityWelcomeScreenTest','--tests','*MainActivityIncomingLocationTest','--tests','*MainActivityRouteModeControllerTest')
.\gradlew.bat --console=plain --offline --continue --max-workers 4 testFdroidDebugUnitTest @reviewFilters testGplayDebugUnitTest @reviewFilters lintFdroidDebug lintGplayDebug complexityCheck
```

## Follow-up regression review

Reviewed `521849a5` against `origin/main` at `4900c919` after the three fixes above. The review traced first-run and returning-user startup, incoming locations, Settings launches, and diagnostic refresh. Lint and tests were already green and were skipped for this review. Findings are based on code inspection.

- Returning users can lose a shared location while the background restriction advisory is open. Share a destination and then a stop before choosing Continue. `MainActivity.onNewIntent` replaces the activity intent for each share, while startup reads only the most recent intent. The destination is dropped and the stop can take its place. The same two shares on the base branch are applied in order.
- Activity recreation can suppress the warning for a new restriction. If the restriction becomes active while MainActivity is away and Android recreates it before the user returns, startup records the current restriction as the previous status. The resume check then sees no transition. A warning already shown by the resume check can also disappear on rotation because only the startup warning is saved.

Both findings are pending. Remove this temporary plan before an approved merge, following `AGENT.md`.

## Additional routine-use review

Rechecked `a939c238` against `origin/main` at `4900c919` for other regressions in routine use. Traced navigation notification resume, first-run and returning-user BRouter setup, and the background restriction status and Settings paths. No additional meaningful regression was confirmed by code inspection. The two findings above remain pending. Lint and tests were skipped for this review.

## Fixes for both follow-up findings

The user requested both fixes. MainActivity now retains pending locations independently of the most recent activity intent. It dispatches deferred shares in arrival order when startup continues and saves any unapplied locations across recreation. A short link still selects its field against the form present when resolution completes. The background restriction check now saves the previous status and any unacknowledged resume warning and restores them before the next foreground check.

Added focused coverage for multiple deferred shares, including recreation before and after applying the route, and for recreation before and during a foreground warning. The final run below passed PMD and debug lint. F-Droid and Google Play each ran 100 focused tests with zero failures, errors, or skips. `git diff --check` passed. Gradle reported its existing deprecation notice. No build is running and no phone was connected for on-device verification.

```powershell
$reviewFilters = @('--tests','*MainActivityBackgroundRestrictionTest','--tests','*AboutBackgroundRestrictionRobolectricTest','--tests','*AboutPermissionStatusRowsRobolectricTest','--tests','*AndroidFirstRunPermissionsTest','--tests','*MainActivityFirstRunSetupTest','--tests','*MainActivityWelcomeScreenTest','--tests','*MainActivityIncomingLocation*Test','--tests','*MainActivityRouteModeControllerTest','--tests','*MainActivityGpx*Test','--tests','*MainActivityBRouterRecoveryTest','--tests','*MainActivityCustomProfileTaskTest')
.\gradlew.bat --console=plain --offline --continue --max-workers 4 complexityCheck testFdroidDebugUnitTest @reviewFilters testGplayDebugUnitTest @reviewFilters lintFdroidDebug lintGplayDebug
```

## Review after the follow-up fixes

Reviewed `9d196f55` against `origin/main` at `4900c919` by inspecting startup, deferred shares, activity recreation, GPX import, and diagnostics. Lint and tests were already green and were skipped for this review. No on-device reproduction was performed.

- Pending: Deferred shares can fill the destination and stop in reverse order. Share a Google Maps short link for the destination and then a plain address for a stop while the startup warning is open. On Continue, the queue starts resolving the short link asynchronously, then immediately puts the address in the empty destination. The resolved link then fills the stop. `MainActivityIncomingLocationState.onStartupReady` starts handlers in order, but `MainActivityIntentHandler.handleIncomingLocation` lets the later share change the form before the earlier link resolves.

## Further routine-use review

Reviewed `770f03ed` against `origin/main` at `4900c919` by inspecting the branch and Android's single-task intent delivery. Lint and tests were skipped. No on-device reproduction was performed.

- Pending. A GPX import can disappear when a returning user opens a GPX file, sees the startup warning, and returns via the ViBRo launcher icon before continuing. `MainActivity.onNewIntent` replaces the current GPX intent with `ACTION_MAIN`. `MainActivityIncomingLocationState` excludes GPX from pending inputs and checks only the current intent when startup resumes, so the route never imports or shows an error. On the base branch the importer starts as soon as the returning user's main screen opens, without waiting for the warning.

Rechecked `93aee05c` against `origin/main` at `4900c919` for routine regressions in first-run permissions, BRouter setup, navigation startup, and diagnostics. The app code matched the previous review. Code inspection found no additional meaningful regression. Lint and tests were skipped.

## Fixes for short-link ordering and GPX retention

Both remaining review findings are fixed. MainActivity keeps location shares and GPX requests in one saved queue. It waits for short-link resolution or a GPX read to finish before applying a later input. A GPX import still replaces the form when its turn arrives, and the navigation guard rechecks delayed GPX requests. Launcher intents leave the queue intact. Recreation restores unfinished inputs after the form and does not replay a completed import.

The focused tests cover a short link followed by an address, continued processing after a failed link, and a pending GPX import across a launcher intent and recreation. The GPX test also verifies that recreating after import preserves an edit to the destination.

The final command passed PMD and both debug lint checks. F-Droid and Google Play each ran 90 tests with zero failures, errors or skips. `git diff --check` passed. Gradle reported its existing deprecation notice. No build is running, and `adb devices` reported no connected device.

```powershell
$reviewFilters = @('--tests','*MainActivityBackgroundRestrictionTest','--tests','*MainActivityIncomingLocation*Test','--tests','*MainActivityGpx*Test','--tests','*MainActivityIntentHandlerTest','--tests','*MainActivityFirstRunSetupTest','--tests','*MainActivityWelcomeScreenTest','--tests','*MainActivityRouteModeControllerTest','--tests','*MainActivityBRouterRecoveryTest','--tests','*MainActivityCustomProfileTaskTest','--tests','*GpxWaypointParserTest','--tests','*IntentMapShortUrlResolverTest')
.\gradlew.bat --console=plain --offline --continue --max-workers 4 complexityCheck testFdroidDebugUnitTest @reviewFilters testGplayDebugUnitTest @reviewFilters lintFdroidDebug lintGplayDebug
```

## Review after the incoming route queue fixes

Reviewed `e82bcd55` against `origin/main` at `4900c919` by tracing first-run setup, the restriction warning and Settings return, and incoming route inputs before and after startup.

- Finding, resolved below. An earlier input could hold up a later plain address, coordinates, or local GPX on the already-open route screen. The queue waited for short-link redirect resolution or a GPX read before handling the next input. Short-link requests have separate eight-second connect and read timeouts per request. A GPX provider read has no application deadline. The route screen showed no pending status and gave users no way to skip the stalled input. The base branch applied a plain share immediately and read local GPX independently of a short link.

No other routine-use regression was identified. Findings are based on code inspection. Lint and tests were already green and were skipped. `git diff --check main...HEAD` passed. No device check was performed.

## Independent routine-use recheck

Rechecked `22686363` against `origin/main` at `4900c919` for findings beyond the recorded input-queue delay. The application diff is unchanged from `e82bcd55`. Traced first-run completion, returning from Android Settings, BRouter setup, navigation notification handoff, and About diagnostics. Code inspection found no additional meaningful regression. `git diff --check main...HEAD` passed. Lint, tests and device verification were skipped.

## Fix for the stalled input queue

The user asked to fix all open findings. The route screen now shows whether it is opening a map link or importing GPX. Skip removes the current request, releases the queue immediately, and discards any late callback. Remaining inputs retain arrival order. The worker pool permits another read if a cancelled provider or connection is still returning, with a fixed limit on concurrent workers. The status and Skip label are localized in all 18 catalogs.

Added coverage for skipping a stalled short link, ignoring a result already posted, preserving a skip across recreation, and protecting the existing route when a GPX is skipped. The full command below passed PMD and debug lint in both flavors. F-Droid ran 2,389 unit tests and Google Play ran 2,529, with zero failures, errors, or skips. XML validation found each new label exactly once in each of the 18 catalogs. `git diff --cached --check` passed. Gradle reported its deprecation notice. No build is running, and `adb devices` reported no connected device.

```powershell
.\gradlew.bat --console=plain --offline --continue --max-workers 4 complexityCheck testFdroidDebugUnitTest testGplayDebugUnitTest lintFdroidDebug lintGplayDebug
```

The local build log is `.codex-temp/route-input-verification.log`.

## Review after adding Skip

Reviewed `255c420b` against `origin/main` at `4900c919` for additional regressions in routine use. The loading row sits at the top of `activity_main.xml` with no system-bar insets. Android 15 and later enforce edge-to-edge for the app's target SDK, so the status bar can cover part of the loading message and Skip control during a slow map-link or GPX read. Apply status-bar and display-cutout insets to the pinned row. This finding is based on the layout and [Android's edge-to-edge behavior](https://developer.android.com/about/versions/15/behavior-changes-15#edge-to-edge).

Code inspection found no other meaningful regression. `git diff --check origin/main...HEAD` and `./gradlew.bat --console=plain --offline --max-workers 4 assembleFdroidDebug` passed. Lint and tests were skipped. The Android 16 emulator could not boot because its system image is missing. No verification command is running.

## Further routine-use recheck

Rechecked `0b4f3d86` against `origin/main` at `4900c919`. The app diff is unchanged from `255c420b`. Traced ordinary GPX opens and shares, notification handoff, first-run BRouter setup, and returning from Settings. An XML comparison confirmed the existing route controls and all existing strings match the base across 18 catalogs. The Skip row inset finding remains open. No additional meaningful regression was identified. `git diff --check origin/main...HEAD` passed. Lint, tests and device verification were skipped.

## Fix for the loading row insets

The user asked to fix all open findings. The route screen now applies top and side window insets for system bars and display cutouts to the pinned loading row. The row still collapses when a read completes or is skipped. `SPECIFICATION.md` records that the loading controls must clear the system bars and cutouts. Added a Robolectric regression check on Android 11 and 15 for receiving insets before showing the row and for repeated inset dispatch while a GPX read is active.

The command below passed PMD and both debug lint checks. F-Droid and Google Play each ran 28 focused tests with zero failures, errors or skips. `git diff --check` passed. No device was connected, and no validation command is running. The local build log is `.codex-temp/loading-row-insets.log`.

```powershell
$insetReviewFilters = @('--tests','*MainActivityBackgroundRestrictionTest','--tests','*MainActivityIncomingLocation*Test','--tests','*MainActivityGpx*Test')
.\gradlew.bat --console=plain --offline --continue --max-workers 4 complexityCheck testFdroidDebugUnitTest @insetReviewFilters testGplayDebugUnitTest @insetReviewFilters lintFdroidDebug lintGplayDebug
```

## Review after the inset fix

Reviewed `32116c2a` against `origin/main` at `4900c919` for additional regressions in routine use. Traced startup and Settings returns, navigation notification handoff, incoming shares and GPX reads, queue cancellation and recreation, and the diagnostics rows. The existing route controls match the base layout after accounting for the scroll view's weighted sizing. Code inspection found no additional meaningful regression. `git diff --check origin/main...HEAD` passed. Lint, tests, and device verification were skipped for this review.
