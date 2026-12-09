# Roundabout compass cue

The user reported a left-pointing compass cue on a straight approach at about 14:29 in the November 4, 2026 navigation log. The second roundabout exit traversed about 15 m of the circle. BRouter's −88° maneuver angle and the 152.29° approach bearing reproduce the 64.29° cue. The actual exit road bears about 146°.

The user approved keeping the cue and favored route-following guidance for short roundabout traversals. Use the matched approach and a short lookahead inside confirmed traversals of up to 50 m. For longer traversals, preview the geometry of the exit road. If exit geometry is unavailable, retain a cue aligned with the approach until the entry. Preserve instruction text, speech, vibration, and turn timing.

Base is main at `158e0770`. Work on `codex/roundabout-compass-cue`. `GeoJsonRoundaboutParser` attaches a verified exit index to the BRouter voice hint. The beeline appender remaps bounds when inserting a stop before a roundabout and discards bounds if the inserted geometry interrupts it. `RoundaboutOrientationCue` applies the shared display policy. The specification covers the three geometry cases and Round Trip mode.

Replayed the attached route with the production GeoJSON parser and cue resolver. The approach cue is 152.33° and the traversal is 15.18 m. The focused `NavigationRoadOrientationCueTest`, `BRouterRouterTest`, and `complexityCheck` passed. ADB reports no attached device.

Ran `.\gradlew.bat testFdroidDebugUnitTest testGplayDebugUnitTest lintFdroidDebug lintGplayDebug complexityCheck --warning-mode all`. Both lint reports found no issues, PMD passed, and the 445 Google Play suites passed. One F-Droid test worker exited with code 10 after a connection reset. The first run completed 403 F-Droid suites. The 18 remaining suites passed in a separate `.\gradlew.bat testFdroidDebugUnitTest --tests <class> ... --max-workers=1 --warning-mode all` invocation, with one filter per missing class. Combined XML reports cover 421 F-Droid suites, with no failures or errors and matching test counts against all common Google Play suites. The initial F-Droid reports were copied to a temporary directory outside the repository. The build reports an existing Gradle configuration deprecation.

Diff reviewed and checked with `git diff --cached --check`. No Gradle commands are active. On-device verification remains available when a phone is connected.

Follow-up review reproduced three regressions and the user requested fixes for all of them. A short roundabout's lookahead could hide an announced turn just after the exit, stay visible after exit under dynamic polling, and show a false turn when a stationary fix drifted inside. The compass now gives announced road turns priority and requires confirmed motion for the lookahead. Guidance applies the existing 1-second acquisition interval while a fix matches a verified short traversal. Both use the same traversal check.

The JVM replays showed the close follow-up turn cue at its original 3.09-second alert, suppressed the false turn during 5.7 m of stationary GPS drift, and cleared the roundabout cue at the first exit fix. In the 42 m cadence replay at 25 km/h, that fix arrived 0.82 seconds after exit, down from 2.82 seconds. Six focused F-Droid test classes passed all 47 tests.

Full verification passed with `.\gradlew.bat lintFdroidDebug lintGplayDebug testFdroidDebugUnitTest testGplayDebugUnitTest complexityCheck --max-workers=2 --warning-mode all`. F-Droid ran 2,451 tests in 421 suites and Google Play ran 2,591 tests in 445 suites. Both lint reports were clean and the complexity check passed. The existing Gradle configuration deprecation remains. There are no active Gradle commands. On-device verification is pending a connected phone.
