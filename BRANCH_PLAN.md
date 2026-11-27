# Location-off navigation pause

Branch `codex/pause-when-location-off` starts from `main`. The user approved pausing an active trip when Android Location is switched off, keeping the route visible, and showing a one-time toast plus a persistent status. Resume while Location is off repeats the toast. Automatically paused trips continue after an eligible post-enable fix. Manually paused trips require Resume. Ordinary signal loss shows a waiting state and keeps acquisition active.

The Android master switch is observed in `AndroidLocationModeMonitor` across the service lifetime. `NavigationServicePause` coordinates manual and automatic pause, and `NavigationServiceLocationPause` tracks automatic pause ownership and the eligibility window. Recovery reuses the session filter and existing stalled-fix check. Phone and Android Auto share the status and binder guard. App-local simulation remains independent of physical Location during the preview.

The user asked to shut down the emulator and use automated tests only. The emulator was stopped, ADB showed no connected devices, and the live toggle smoke test was not completed. No device testing remains authorized.

## Verification

- Both full debug JVM suites passed before the final behavior-preserving PMD refactor. F-Droid ran 2,323 tests and Google Play ran 2,462, with zero failures. The combined run reported only the PMD findings that prompted the final refactor.
- The final tree passed PMD, lint for both debug flavors, and focused JVM tests. F-Droid ran 39 focused tests and Google Play ran 117, with zero failures. The Gradle plugin still emits its `Configuration.setVisible` deprecation.
- All three new strings are present once in each of the 18 supported locales. `git diff --check` passed.

To reproduce the final verification in PowerShell:

```powershell
$locationPauseFilters = @('--tests','*LocationModeNavigationTest','--tests','*NavigationServiceLocationPauseTest','--tests','*NavigationServiceLocationRecoveryTest','--tests','*LocationProviderHandoverTest','--tests','*NavigationSessionLocationStateTest')
.\gradlew.bat complexityCheck lintFdroidDebug lintGplayDebug testFdroidDebugUnitTest @locationPauseFilters testGplayDebugUnitTest @locationPauseFilters --tests '*ViBRoCar*Test' --continue --warning-mode all
```

The recorded run also used a temporary Gradle init script setting `maxParallelForks = 2` for test tasks and `--max-workers 3`. These affect scheduling only. No Gradle commands are running. The maintained requirements are in `SPECIFICATION.md` section 4.5.5. Remove this plan on the working branch before any separately approved merge.
