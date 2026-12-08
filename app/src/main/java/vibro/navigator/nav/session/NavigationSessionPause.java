package vibro.navigator.nav.session;

/** Applies pause boundaries to both trip accounting and navigation evidence. */
public final class NavigationSessionPause {
    private NavigationSessionPause() { }

    public static boolean pause(NavigationSession session, long nowMs) {
        if (!session.started || session.paused) {
            return false;
        }
        session.paused = true;
        session.components.tripStatsTracker.pause(nowMs);
        session.components.headingResolver.clearRouteDisagreement();
        session.components.routeState.clearMotionEvidence(true);
        session.components.straightLineState.clearMotionEvidence();
        return true;
    }

    public static boolean resume(NavigationSession session, long nowMs) {
        if (!session.started || !session.paused) {
            return false;
        }
        session.paused = false;
        session.components.tripStatsTracker.resume(nowMs);
        session.components.headingResolver.clearRouteDisagreement();
        // A route result may have seeded evidence while location evaluation was paused.
        session.components.routeState.clearMotionEvidence(false);
        session.components.straightLineState.clearMotionEvidence();
        session.components.locationEvaluator.resetDepartureMonitoring();
        return true;
    }
}
