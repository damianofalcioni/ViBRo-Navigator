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

    public CompassOrientationCue(float targetHeadingDegrees) {
        this(targetHeadingDegrees, null, null, true);
    }

    private CompassOrientationCue(float targetHeadingDegrees, @Nullable Float routeReferenceHeadingDegrees,
            @Nullable Float stationaryApproachBearingDegrees, boolean showTurnArc) {
        this.targetHeadingDegrees = normalizeHeading(targetHeadingDegrees);
        this.routeReferenceHeadingDegrees = routeReferenceHeadingDegrees;
        this.stationaryApproachBearingDegrees = stationaryApproachBearingDegrees;
        this.showTurnArc = showTurnArc;
    }

    public static CompassOrientationCue forExitBearing(float targetHeadingDegrees) {
        return new CompassOrientationCue(targetHeadingDegrees, null, null, false);
    }

    public static CompassOrientationCue forLocalRoute(float routeHeadingDegrees, float targetHeadingDegrees) {
        return new CompassOrientationCue(targetHeadingDegrees, normalizeHeading(routeHeadingDegrees), null, true);
    }

    public static CompassOrientationCue forStationaryApproach(float approachBearingDegrees) {
        return new CompassOrientationCue(approachBearingDegrees, null, normalizeHeading(approachBearingDegrees), true);
    }

    CompassOrientationCue withDisplayHeading(float headingDegrees, NavigationHeadingSource source) {
        if (stationaryApproachBearingDegrees == null) {
            return this;
        }
        // While the heading is held, the approach cue points straight ahead. A live compass uses the route bearing.
        float target = source == NavigationHeadingSource.ROUTE ? headingDegrees : stationaryApproachBearingDegrees;
        return Float.compare(targetHeadingDegrees, target) == 0 ? this
                : new CompassOrientationCue(target, null, stationaryApproachBearingDegrees, showTurnArc);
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
}
