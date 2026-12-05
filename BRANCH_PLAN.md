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

No fix is pending. Remove this temporary plan before an approved merge, following `AGENT.md`.
