# Straight Line blocked-road action

- Branch: `codex/straight-line-blocked-road`, based on `main` at `75959e8b`.
- Request: Disable Blocked road when no intermediate stops remain in Straight Line mode, including Android Auto. A tap or stale callback must not report arrival from afar. Stop skipping still works while intermediate stops remain; routed modes are unchanged.
- Implemented: `StraightLineNavigationState` shares its intermediate-stop-only predicate between the display snapshot and `NavigationBlockedRoadAction`. Skipping advances the stop index without marking arrival; the final destination still requires location confirmation. The phone disables the button and the car template omits the action. The car adapter already reacts to changes in the shared availability flag. `SPECIFICATION.md` documents the revised behavior.
- Validation: The new session assertions reproduced the bug before the fix. All 16 `NavigationSessionTest` tests passed in each flavor, and all 12 `ViBRoCarAppServiceSettingsGplayTest` tests passed. Both debug lint and APK assembly tasks and `complexityCheck` passed. No device or head-unit installation has been requested yet.
- Full flavor suites are running in the same verification invocation below (launcher PID `26388`). Check `D:/TOOLS/pi-agent-portable/temp/vibe-straight-verify-20261221-134747.out.log` and the corresponding `.err.log` for the final result before starting another build in this checkout. If logs are unavailable in a fresh checkout, rerun the command. Do not merge or push without instruction; remove this temporary plan before any approved merge.

```powershell
.\gradlew.bat lintFdroidDebug lintGplayDebug complexityCheck assembleFdroidDebug assembleGplayDebug testFdroidDebugUnitTest testGplayDebugUnitTest --offline --max-workers=2 --console=plain --info
```
