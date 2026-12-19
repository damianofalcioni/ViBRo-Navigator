package vibro.navigator.nav.compass;

import androidx.annotation.Nullable;

import vibro.navigator.nav.orientation.NavigationHeadingSource;

public final class CompassOrientationCue {
    public final float targetHeadingDegrees;
    public final boolean showTurnArc;
    @Nullable
    public final Float routeReferenceHeadingDegrees;
    @Nullable
    private final Float stationaryApproachBearingDegrees;
    @Nullable
    private final RoadTurn roadTurn;

    public CompassOrientationCue(float targetHeadingDegrees) {
        this(targetHeadingDegrees, null, null, true, null);
    }

    private CompassOrientationCue(float targetHeadingDegrees, @Nullable Float routeReferenceHeadingDegrees,
            @Nullable Float stationaryApproachBearingDegrees, boolean showTurnArc, @Nullable RoadTurn roadTurn) {
        this.targetHeadingDegrees = normalizeHeading(targetHeadingDegrees);
        this.routeReferenceHeadingDegrees = routeReferenceHeadingDegrees;
        this.stationaryApproachBearingDegrees = stationaryApproachBearingDegrees;
        this.showTurnArc = showTurnArc;
        this.roadTurn = roadTurn;
    }

    public static CompassOrientationCue forExitBearing(float targetHeadingDegrees) {
        return new CompassOrientationCue(targetHeadingDegrees, null, null, false, null);
    }

    public static CompassOrientationCue forLocalRoute(float routeHeadingDegrees, float targetHeadingDegrees) {
        return new CompassOrientationCue(targetHeadingDegrees, normalizeHeading(routeHeadingDegrees), null, true, null);
    }

    public static CompassOrientationCue forCloseRoadTurn(@Nullable Float routeHeadingDegrees,
            float connectorHeadingDegrees, float targetHeadingDegrees, int turnDegrees) {
        return new CompassOrientationCue(targetHeadingDegrees, routeHeadingDegrees, null, true,
                new RoadTurn(targetHeadingDegrees, normalizeSignedDegrees(turnDegrees), connectorHeadingDegrees));
    }

    public static CompassOrientationCue forStationaryApproach(float approachBearingDegrees) {
        return new CompassOrientationCue(approachBearingDegrees, null, normalizeHeading(approachBearingDegrees),
                true, null);
    }

    CompassOrientationCue withDisplayHeading(float headingDegrees, NavigationHeadingSource source) {
        if (stationaryApproachBearingDegrees == null && roadTurn == null) {
            return this;
        }
        if (roadTurn != null) {
            return roadTurn.forDisplayHeading(this, headingDegrees, source);
        }
        float target = source == NavigationHeadingSource.ROUTE ? headingDegrees : stationaryApproachBearingDegrees;
        return withTarget(target, showTurnArc);
    }

    private CompassOrientationCue withTarget(float target, boolean showArc) {
        return Float.compare(targetHeadingDegrees, target) == 0 && showTurnArc == showArc ? this
                : new CompassOrientationCue(target, routeReferenceHeadingDegrees, stationaryApproachBearingDegrees,
                        showArc, roadTurn);
    }

    public static CompassOrientationCue fromRelativeTurn(float currentHeadingDegrees, float turnDegrees) {
        return new CompassOrientationCue(currentHeadingDegrees + normalizeSignedDegrees(turnDegrees));
    }

    private static float normalizeSignedDegrees(float degrees) {
        float normalized = (degrees + 540f) % 360f - 180f;
        return normalized == -180f ? 180f : normalized;
    }

    private static float normalizeHeading(float headingDegrees) {
        float normalized = headingDegrees % 360f;
        if (normalized < 0f) {
            normalized += 360f;
        }
        return normalized;
    }

    private record RoadTurn(float target, float turnDegrees, float connectorHeading) {
        private static final float EXIT_ALIGNMENT_DEGREES = 3f;

        CompassOrientationCue forDisplayHeading(CompassOrientationCue cue, float heading,
                NavigationHeadingSource source) {
            float arc = normalizeSignedDegrees(target - heading);
            boolean pointsAgainstTurn = arc * turnDegrees < 0f;
            if (source != NavigationHeadingSource.ROUTE && keepsLiveExitBearing(arc)) {
                // Rotating the phone past the exit must not move the marker on an ordinary connector.
                return cue.withTarget(target, !pointsAgainstTurn && arc != 0f);
            }
            // A curved connector can put the outgoing road on the wrong side of the real turn.
            return cue.withTarget(pointsAgainstTurn ? normalizeHeading(heading + turnDegrees) : target, true);
        }

        private boolean keepsLiveExitBearing(float arc) {
            boolean connectorAlreadyOpposesTurn = normalizeSignedDegrees(target - connectorHeading) * turnDegrees < 0f;
            return !connectorAlreadyOpposesTurn || Math.abs(arc) <= EXIT_ALIGNMENT_DEGREES;
        }
    }
}
