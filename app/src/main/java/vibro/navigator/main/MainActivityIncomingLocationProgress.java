package vibro.navigator.main;

import android.view.View;
import android.widget.TextView;

import androidx.annotation.StringRes;

import vibro.navigator.R;

final class MainActivityIncomingLocationProgress {
    private final View panel;
    private final TextView message;

    MainActivityIncomingLocationProgress(MainActivity activity, Runnable onSkip) {
        panel = activity.findViewById(R.id.incomingRouteProgress);
        message = activity.findViewById(R.id.incomingRouteMessage);
        activity.findViewById(R.id.skipIncomingRouteButton).setOnClickListener(view -> onSkip.run());
    }

    void render(@StringRes int label) {
        if (label == 0) {
            panel.setVisibility(View.GONE);
            return;
        }
        panel.setVisibility(View.VISIBLE);
        if (!message.getText().equals(message.getResources().getText(label))) {
            message.setText(label);
        }
    }
}
