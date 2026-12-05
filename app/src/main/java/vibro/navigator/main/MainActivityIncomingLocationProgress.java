package vibro.navigator.main;

import android.view.View;
import android.widget.TextView;

import androidx.annotation.StringRes;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import vibro.navigator.R;

final class MainActivityIncomingLocationProgress {
    private final View panel;
    private final TextView message;

    MainActivityIncomingLocationProgress(MainActivity activity, Runnable onSkip) {
        panel = activity.findViewById(R.id.incomingRouteProgress);
        message = activity.findViewById(R.id.incomingRouteMessage);
        activity.findViewById(R.id.skipIncomingRouteButton).setOnClickListener(view -> onSkip.run());

        View root = activity.findViewById(R.id.mainRoot);
        int left = panel.getPaddingLeft();
        int top = panel.getPaddingTop();
        int right = panel.getPaddingRight();
        int bottom = panel.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets safeArea = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            panel.setPadding(left + safeArea.left, top + safeArea.top, right + safeArea.right, bottom);
            return windowInsets;
        });
        root.requestApplyInsets();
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
