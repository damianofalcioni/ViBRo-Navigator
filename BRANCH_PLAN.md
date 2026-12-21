# Straight Line blocked-road action

- Branch: `codex/straight-line-blocked-road`, based on `main` at `75959e8b`.
- Request: Disable Blocked road when no intermediate stops remain in Straight Line mode, including Android Auto. A tap or stale callback must not report arrival from afar. Stop skipping still works while intermediate stops remain; routed modes are unchanged.
- Implemented: `StraightLineNavigationState` shares its intermediate-stop-only predicate between the display snapshot and `NavigationBlockedRoadAction`. Skipping advances the stop index without marking arrival; the final destination still requires location confirmation. The phone disables the button and the car template omits the action. The car adapter already reacts to changes in the shared availability flag. `SPECIFICATION.md` documents the revised behavior.
- Validation: The new session assertions reproduced the bug before the fix. All 16 `NavigationSessionTest` tests passed in each flavor, and all 12 `ViBRoCarAppServiceSettingsGplayTest` tests passed. Both debug lint and APK assembly tasks and `complexityCheck` passed. No device or head-unit installation has been requested yet.
- Follow-up regression review against `main` (`75959e8b`): **No high-impact regressions found in normal use.** Based on code inspection, intermediate stops remain skippable; reaching or skipping the last stop disables the phone control and removes the Android Auto action without stopping final-destination guidance. The session rejects stale callbacks on the final leg, and arrival still requires a location fix that meets the existing confirmation criteria. Routed-mode behavior is unchanged.
- The user reported lint and tests already green. The earlier full-suite process and logs are no longer available locally; no builds or tests were rerun for this review. The previous verification command is retained below. Do not merge or push without instruction; remove this temporary plan before any approved merge.

```powershell
.\gradlew.bat lintFdroidDebug lintGplayDebug complexityCheck assembleFdroidDebug assembleGplayDebug testFdroidDebugUnitTest testGplayDebugUnitTest --offline --max-workers=2 --console=plain --info
```
