package vibro.navigator.nav.route;

import java.util.Objects;

import androidx.annotation.Nullable;

import vibro.navigator.nav.guidance.NavigationAcquisitionQuality;
import vibro.navigator.nav.route.NavigationRouteArrivalApproach.Sample;

/** A stop on an opposing road must not erase the course evidence that rejected its approach. */
final class NavigationArrivalCourseEvidence {
    private static final double ROAD_CENTER_METERS = 3.0;
    private static final long MIN_SAMPLE_SPACING_MS = 750L;
    private static final long MAX_SAMPLE_GAP_MS = 10_000L;
    private String provider;
    private long firstOpposedMs = -1;
    private boolean repeatedOpposition;

    void clear() {
        firstOpposedMs = -1;
        repeatedOpposition = false;
        provider = null;
    }

    @Nullable
    PolylineIndex.Match eligibleMatch(Sample sample, @Nullable PolylineIndex.Match match, boolean verifiedReturn) {
        if (!sample.insideTargetRadius()) {
            clear();
            return match;
        }
        if (!sample.target().contains(match, sample.accuracy())) {
            return match;
        }
        if (sample.opposes(match)) {
            rememberIfMeasured(sample);
            return null;
        }
        if (clearsOpposition(sample, match)) {
            clear();
        }
        return repeatedOpposition && !verifiedReturn ? null : match;
    }

    private static boolean clearsOpposition(Sample sample, PolylineIndex.Match match) {
        return match.distanceToTrackMeters <= ROAD_CENTER_METERS || sample.aligns(match);
    }

    private void rememberIfMeasured(Sample sample) {
        if (!measuredMovingCourse(sample)) {
            return;
        }
        var fix = sample.fix();
        long measuredMs = fix.getElapsedRealtimeOrTimeMs();
        long span = measuredMs - firstOpposedMs;
        if (firstOpposedMs < 0 || !Objects.equals(provider, fix.getProvider()) || span > MAX_SAMPLE_GAP_MS) {
            provider = fix.getProvider();
            firstOpposedMs = measuredMs;
        } else if (span >= MIN_SAMPLE_SPACING_MS) {
            repeatedOpposition = true;
        }
    }

    private static boolean measuredMovingCourse(Sample sample) {
        var fix = sample.fix();
        float uncertainty = fix.getBearingAccuracyDegrees();
        return fix.hasBearing() && fix.hasBearingAccuracy() && uncertainty >= 0f && uncertainty <= 25f
                && NavigationAcquisitionQuality.trustworthyNativeSpeedMps(fix) >= 0.35f;
    }

}
