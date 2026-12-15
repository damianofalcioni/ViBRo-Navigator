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
            float targetHeadingDegrees, int turnDegrees) {
        return new CompassOrientationCue(targetHeadingDegrees, routeHeadingDegrees, null, true,
                new RoadTurn(targetHeadingDegrees, normalizeSignedDegrees(turnDegrees)));
    }

    public static CompassOrientationCue forStationaryApproach(float approachBearingDegrees) {
        return new CompassOrientationCue(approachBearingDegrees, null, normalizeHeading(approachBearingDegrees),
                true, null);
    }

    CompassOrientationCue withDisplayHeading(float headingDegrees, NavigationHeadingSource source) {
        if (stationaryApproachBearingDegrees == null && roadTurn == null) {
            return this;
        }
        float target = roadTurn == null
                ? (source == NavigationHeadingSource.ROUTE ? headingDegrees : stationaryApproachBearingDegrees)
                : roadTurn.targetFrom(headingDegrees);
        return Float.compare(targetHeadingDegrees, target) == 0 ? this
                : new CompassOrientationCue(target, routeReferenceHeadingDegrees, stationaryApproachBearingDegrees,
                        showTurnArc, roadTurn);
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

    private record RoadTurn(float target, float turnDegrees) {
        float targetFrom(float heading) {
            float arc = normalizeSignedDegrees(target - heading);
            // A live or held heading on a curved connector can put the outgoing road on the wrong side.
            return turnDegrees != 0f && arc * turnDegrees <= 0f ? normalizeHeading(heading + turnDegrees) : target;
        }
    }
}
