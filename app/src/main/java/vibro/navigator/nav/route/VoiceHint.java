package vibro.navigator.nav.route;

import androidx.annotation.Nullable;

public final class VoiceHint {
    public static final int UNKNOWN_ROUNDABOUT_EXIT = -1;
    private static final int ROUNDABOUT_CLOCKWISE = 14;
    private static final int ROUNDABOUT_COUNTERCLOCKWISE = 13;

    public final int indexInTrack;
    public final int command;
    public final int exitNumber;
    public final double distanceToNextMeters;
    public final int angleDegrees;
    public final int roundaboutExitTrackIndex;

    public VoiceHint(int indexInTrack, int command, int exitNumber, double distanceToNextMeters, int angleDegrees) {
        this(indexInTrack, command, exitNumber, distanceToNextMeters, angleDegrees, null);
    }

    VoiceHint(int indexInTrack, int command, int exitNumber, double distanceToNextMeters, int angleDegrees,
            @Nullable Integer roundaboutExitTrackIndex) {
        this.indexInTrack = indexInTrack;
        this.command = command;
        this.exitNumber = exitNumber;
        this.distanceToNextMeters = distanceToNextMeters;
        this.angleDegrees = angleDegrees;
        this.roundaboutExitTrackIndex = isRoundabout() && roundaboutExitTrackIndex != null
                && roundaboutExitTrackIndex > indexInTrack
                ? roundaboutExitTrackIndex : UNKNOWN_ROUNDABOUT_EXIT;
    }

    public boolean isRoundabout() {
        return command == ROUNDABOUT_COUNTERCLOCKWISE || command == ROUNDABOUT_CLOCKWISE;
    }

    boolean isUTurn() {
        return command == 10 || command == 11 || command == 15;
    }

    public boolean isRoadManeuver() {
        return (command >= 2 && command <= 11) || (command >= 13 && command <= 15)
                || command == 17 || command == 18;
    }

    public VoiceHint afterTrackPointInsertion(int index) {
        int shiftedTrackIndex = indexInTrack >= index ? indexInTrack + 1 : indexInTrack;
        int shiftedExitIndex = roundaboutExitTrackIndex;
        if (shiftedExitIndex != UNKNOWN_ROUNDABOUT_EXIT) {
            if (index <= indexInTrack) {
                shiftedExitIndex++;
            } else if (index <= shiftedExitIndex + 1) {
                // An inserted stop can replace the geometry through the circle or onto the exit road.
                shiftedExitIndex = UNKNOWN_ROUNDABOUT_EXIT;
            }
        }
        if (shiftedTrackIndex == indexInTrack && shiftedExitIndex == roundaboutExitTrackIndex) {
            return this;
        }
        return new VoiceHint(shiftedTrackIndex, command, exitNumber, distanceToNextMeters, angleDegrees,
                shiftedExitIndex);
    }
}
