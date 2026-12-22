package vibro.navigator.nav.format;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.nav.route.GeoJsonRoute;
import vibro.navigator.nav.route.VoiceHint;

final class NavArrivalHintFactory {
    static final int ARRIVAL_COMMAND = 100;
    static final int INTERMEDIATE_ARRIVAL_COMMAND = 101;

    private NavArrivalHintFactory() {
    }

    @Nullable
    static VoiceHint syntheticArrivalUnlessProvided(@NonNull GeoJsonRoute route, int startHintIdx) {
        for (int i = startHintIdx; i < route.voiceHints.size(); i++) {
            if (route.voiceHints.get(i).command == ARRIVAL_COMMAND) {
                return null;
            }
        }
        return new VoiceHint(route.track.size() - 1, ARRIVAL_COMMAND, 0, 0.0, 0);
    }
}
