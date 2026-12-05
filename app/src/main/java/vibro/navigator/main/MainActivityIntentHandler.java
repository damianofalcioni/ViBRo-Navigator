package vibro.navigator.main;

import vibro.navigator.R;
import vibro.navigator.android.dispatch.AndroidTaskScheduler;
import vibro.navigator.android.service.AndroidServiceRunningState;
import vibro.navigator.android.intent.AndroidNavigationRequestIntentContract;
import vibro.navigator.intent.IntentLocationParser;
import vibro.navigator.intent.IntentMapShortUrlResolver;
import vibro.navigator.nav.service.NavigationService;
import vibro.navigator.nav.ui.NavigationActivity;


import android.app.Activity;
import android.content.Intent;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import vibro.navigator.poi.CoordinateParser;
import vibro.navigator.poi.Poi;
import vibro.navigator.poi.ui.PoiInputController;
import vibro.navigator.poi.ui.PoiReverseGeocodeController;
import vibro.navigator.logging.AppLogger;

final class MainActivityIntentHandler {

    interface LocationTarget {
        @NonNull
        PoiInputController get();
    }

    private static final String TAG = "MainIntentHandler";
    private static final ExecutorService SHORT_LINK_EXECUTOR = Executors.newSingleThreadExecutor();

    private MainActivityIntentHandler() {
    }

    static boolean redirectGpxImportDuringActiveNavigation(
            @NonNull Activity activity,
            @Nullable Intent intent
    ) {
        return redirectGpxImportDuringActiveNavigation(
                activity,
                intent,
                MainActivityGpxImportController.isGpxImportIntent(intent)
                        && AndroidServiceRunningState.isRunning(activity, NavigationService.class)
        );
    }

    static boolean redirectGpxImportDuringActiveNavigation(
            @NonNull Activity activity,
            @Nullable Intent intent,
            boolean navigationServiceRunning
    ) {
        if (!navigationServiceRunning || !MainActivityGpxImportController.isGpxImportIntent(intent)) {
            return false;
        }
        AppLogger.i(TAG, "Ignoring GPX import while navigation service is running");
        Toast.makeText(activity, R.string.msg_gpx_import_blocked_navigation, Toast.LENGTH_SHORT).show();
        Intent navigationIntent = new Intent(activity, NavigationActivity.class);
        navigationIntent.putExtra(NavigationActivity.EXTRA_RESUME_EXISTING, true);
        navigationIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        activity.startActivity(navigationIntent);
        return true;
    }

    static boolean handleOpenNavigationIntent(@NonNull Activity activity, @Nullable Intent intent) {
        if (intent == null || !intent.getBooleanExtra(MainActivity.EXTRA_OPEN_NAVIGATION, false)) {
            return false;
        }
        AppLogger.i(TAG, "Forwarding notification tap to NavigationActivity");
        Intent navigationIntent = new Intent(activity, NavigationActivity.class);
        navigationIntent.putExtra(NavigationActivity.EXTRA_RESUME_EXISTING, true);
        AndroidNavigationRequestIntentContract.putInto(
                navigationIntent,
                AndroidNavigationRequestIntentContract.fromIntent(intent)
        );

        intent.removeExtra(MainActivity.EXTRA_OPEN_NAVIGATION);
        intent.removeExtra(NavigationActivity.EXTRA_RESUME_EXISTING);
        activity.setIntent(intent);
        activity.startActivity(navigationIntent);
        return true;
    }

    static boolean handleIncomingIntent(
            @NonNull Activity activity,
            @NonNull Intent intent,
            @NonNull PoiInputController destinationController,
            @NonNull MainActivityStopController stopController,
            @NonNull MainActivityRouteModeController routeModeController,
            @NonNull PoiReverseGeocodeController reverseGeocodeController,
            @NonNull Runnable onAsyncComplete
    ) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return false;
        }
        if (redirectGpxImportDuringActiveNavigation(activity, intent)) {
            activity.finish();
            return false;
        }
        if (MainActivityGpxImportController.importIfSupported(
                activity,
                intent,
                destinationController,
                stopController,
                routeModeController,
                reverseGeocodeController,
                onAsyncComplete
        )) {
            return true;
        }
        return handleIncomingLocation(
                activity,
                intent,
                () -> MainActivityStopRowOperations.incomingLocationTarget(destinationController, stopController),
                reverseGeocodeController,
                onAsyncComplete
        );
    }

    private static boolean handleIncomingLocation(
            @NonNull Activity activity,
            @NonNull Intent intent,
            @NonNull LocationTarget targetController,
            @NonNull PoiReverseGeocodeController reverseGeocodeController,
            @NonNull Runnable onAsyncComplete
    ) {
        if (intent.getBooleanExtra(MainActivityIncomingLocationState.APPLIED, false)) {
            AppLogger.d(TAG, "handleIncomingIntent ignored applied intent");
            return false;
        }
        String query = IntentLocationParser.parseToQuery(
                intent.getAction(),
                intent.getDataString(),
                intent.getStringExtra(Intent.EXTRA_TEXT)
        );
        if (query == null || query.trim().isEmpty()) {
            String shortMapUrl = IntentLocationParser.extractShortMapUrl(
                    intent.getAction(),
                    intent.getDataString(),
                    intent.getStringExtra(Intent.EXTRA_TEXT)
            );
            if (shortMapUrl != null) {
                expandIncomingShortMapUrl(
                        activity,
                        intent,
                        shortMapUrl,
                        targetController,
                        reverseGeocodeController,
                        onAsyncComplete
                );
                return true;
            }
            showUnrecognizedIntent(activity, intent);
            AppLogger.d(TAG, "No destination extracted from intent");
            intent.putExtra(MainActivityIncomingLocationState.APPLIED, true);
            return false;
        }
        String trimmedQuery = query.trim();
        applyIncomingLocation(
                targetController.get(),
                reverseGeocodeController,
                trimmedQuery
        );
        intent.putExtra(MainActivityIncomingLocationState.APPLIED, true);
        return false;
    }

    private static void expandIncomingShortMapUrl(
            @NonNull Activity activity,
            @NonNull Intent intent,
            @NonNull String shortMapUrl,
            @NonNull LocationTarget targetController,
            @NonNull PoiReverseGeocodeController reverseGeocodeController,
            @NonNull Runnable onAsyncComplete
    ) {
        AppLogger.i(TAG, "Expanding incoming Google Maps short link=" + shortMapUrl);
        SHORT_LINK_EXECUTOR.execute(() -> {
            String query = parseExpandedShortMapUrl(shortMapUrl);
            AndroidTaskScheduler.main().post(() -> {
                applyResolvedShortMapUrl(activity, intent, query, targetController, reverseGeocodeController);
                onAsyncComplete.run();
            });
        });
    }

    @Nullable
    private static String parseExpandedShortMapUrl(@NonNull String shortMapUrl) {
        try {
            String expandedUrl = IntentMapShortUrlResolver.expand(shortMapUrl);
            if (expandedUrl == null) {
                return null;
            }
            AppLogger.i(TAG, "Expanded incoming Google Maps short link to=" + expandedUrl);
            return IntentLocationParser.parseToQuery(Intent.ACTION_VIEW, expandedUrl, null);
        } catch (IOException | ClassCastException e) {
            AppLogger.e(TAG, "Failed to expand incoming Google Maps short link=" + shortMapUrl, e);
            return null;
        }
    }

    static void applyResolvedShortMapUrl(
            @NonNull Activity activity,
            @NonNull Intent intent,
            @Nullable String query,
            @NonNull LocationTarget targetController,
            @NonNull PoiReverseGeocodeController reverseGeocodeController
    ) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        if (query == null || query.trim().isEmpty()) {
            showUnrecognizedIntent(activity, intent);
            AppLogger.d(TAG, "No destination extracted from expanded Google Maps short link");
            intent.putExtra(MainActivityIncomingLocationState.APPLIED, true);
            return;
        }
        applyIncomingLocation(
                targetController.get(),
                reverseGeocodeController,
                query.trim()
        );
        intent.putExtra(MainActivityIncomingLocationState.APPLIED, true);
    }

    private static void showUnrecognizedIntent(@NonNull Activity activity, @NonNull Intent intent) {
        if (Intent.ACTION_VIEW.equals(intent.getAction()) || Intent.ACTION_SEND.equals(intent.getAction())) {
            Toast.makeText(activity, R.string.msg_intent_unrecognized, Toast.LENGTH_SHORT).show();
        }
    }

    private static void applyIncomingLocation(
            @NonNull PoiInputController targetController,
            @NonNull PoiReverseGeocodeController reverseGeocodeController,
            @NonNull String trimmedQuery
    ) {
        Poi parsedPoi = CoordinateParser.tryParse(trimmedQuery, trimmedQuery);
        if (parsedPoi != null) {
            reverseGeocodeController.setPoiAndResolveAddress(targetController, parsedPoi);
            AppLogger.i(TAG, "Applied incoming location POI=" + parsedPoi.displayLabel()
                    + " (" + parsedPoi.lat + "," + parsedPoi.lon + ")");
        } else {
            targetController.setText(trimmedQuery);
            AppLogger.i(TAG, "Applied incoming location query=" + trimmedQuery);
        }
        targetController.getEditText().requestFocus();
    }

    @NonNull
    static String describeIntent(@Nullable Intent intent) {
        if (intent == null) {
            return "null";
        }
        return "action=" + safe(intent.getAction())
                + ", data=" + safe(intent.getDataString())
                + ", type=" + safe(intent.getType());
    }

    @NonNull
    private static String safe(@Nullable String value) {
        return value == null ? "null" : value;
    }
}

