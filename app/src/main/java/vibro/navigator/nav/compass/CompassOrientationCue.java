package vibro.navigator.nav.compass;

import androidx.annotation.Nullable;

public final class CompassOrientationCue {
    public final float targetHeadingDegrees;
    @Nullable
    public final Float routeReferenceHeadingDegrees;

    public CompassOrientationCue(float targetHeadingDegrees) {
        this(targetHeadingDegrees, null);
    }

    private CompassOrientationCue(float targetHeadingDegrees, @Nullable Float routeReferenceHeadingDegrees) {
        this.targetHeadingDegrees = normalizeHeading(targetHeadingDegrees);
        this.routeReferenceHeadingDegrees = routeReferenceHeadingDegrees;
    }

    public static CompassOrientationCue forLocalRoute(float routeHeadingDegrees, float targetHeadingDegrees) {
        return new CompassOrientationCue(targetHeadingDegrees, normalizeHeading(routeHeadingDegrees));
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
