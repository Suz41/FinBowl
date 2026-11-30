package com.finbowl.app.widget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.util.Log;
import android.widget.RemoteViews;

import com.finbowl.app.FinBowlActivity;
import com.finbowl.app.JellyfinController;
import com.finbowl.app.JellyfinServerService;
import com.finbowl.app.JellyfinWebActivity;
import com.finbowl.app.NetworkUtils;
import com.finbowl.app.core.LowRamConfig;
import com.termux.R;

import java.util.Locale;

/**
 * Android Home Screen Widget Provider for FinBowl.
 * Provides glanceable Jellyfin server status, LAN endpoint, RAM profile headroom,
 * and quick controls (START, RESTART, STOP, WEB UI).
 */
public class FinBowlWidgetProvider extends AppWidgetProvider {

    private static final String TAG = "FinBowlWidgetProvider";

    public static final String ACTION_PIN_WIDGET = "com.finbowl.app.widget.ACTION_PIN_WIDGET";
    public static final String ACTION_WIDGET_UPDATE = "com.finbowl.app.widget.ACTION_WIDGET_UPDATE";

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        for (int appWidgetId : appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId);
        }
    }

    public static void updateAppWidget(Context context, AppWidgetManager appWidgetManager, int appWidgetId) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_finbowl_status);

        JellyfinController controller = JellyfinController.getInstance();
        JellyfinController.State jfState = (controller != null) ? controller.getState() : JellyfinController.State.STOPPED;

        boolean isRunning = (jfState == JellyfinController.State.RUNNING);
        boolean isStarting = (jfState == JellyfinController.State.STARTING || jfState == JellyfinController.State.INITIALIZING);
        boolean isStopping = (jfState == JellyfinController.State.STOPPING);
        boolean isCrashed = (jfState == JellyfinController.State.CRASHED
                || jfState == JellyfinController.State.CRASH_LOOP
                || jfState == JellyfinController.State.FAILED);

        String lanEndpoint = getLanAddress();
        LowRamConfig.LowRamTuning tuning = LowRamConfig.resolveTuning(context);

        if (isRunning) {
            JellyfinController.ServerHealth health = controller.getServerHealth();
            views.setImageViewResource(R.id.widget_dot, R.drawable.widget_status_dot_green);
            views.setTextViewText(R.id.widget_status_text, "RUNNING");
            views.setTextColor(R.id.widget_status_text, Color.parseColor("#10B981"));

            views.setTextViewText(R.id.widget_uptime, formatUptime(health.uptimeSeconds));
            views.setTextColor(R.id.widget_uptime, Color.parseColor("#34D399"));

            views.setTextViewText(R.id.widget_text_endpoint, "http://" + lanEndpoint);
            views.setTextColor(R.id.widget_text_endpoint, Color.parseColor("#38BDF8"));

            views.setTextViewText(R.id.widget_text_services, "Jellyfin 12.4.0 • Online");
            views.setTextColor(R.id.widget_text_services, Color.parseColor("#E4E4E7"));

            String detail = tuning.getSummaryLabel() + " • RAM " + health.ramUsagePercent + "%";
            views.setTextViewText(R.id.widget_text_services_detail, detail);
            views.setTextColor(R.id.widget_text_services_detail, Color.parseColor("#A1A1AA"));

            views.setTextColor(R.id.widget_btn_start, Color.parseColor("#52525B"));
            views.setTextColor(R.id.widget_btn_restart, Color.parseColor("#F59E0B"));
            views.setTextColor(R.id.widget_btn_stop, Color.parseColor("#E11D48"));
            views.setTextColor(R.id.widget_btn_web, Color.parseColor("#38BDF8"));
        } else if (isStarting) {
            views.setImageViewResource(R.id.widget_dot, R.drawable.widget_status_dot_amber);
            views.setTextViewText(R.id.widget_status_text, "STARTING...");
            views.setTextColor(R.id.widget_status_text, Color.parseColor("#F59E0B"));

            views.setTextViewText(R.id.widget_uptime, "BOOTING");
            views.setTextColor(R.id.widget_uptime, Color.parseColor("#F59E0B"));

            views.setTextViewText(R.id.widget_text_endpoint, "Starting Jellyfin 12.4.0...");
            views.setTextColor(R.id.widget_text_endpoint, Color.parseColor("#A1A1AA"));

            views.setTextViewText(R.id.widget_text_services, tuning.getSummaryLabel());
            views.setTextColor(R.id.widget_text_services, Color.parseColor("#71717A"));

            views.setTextViewText(R.id.widget_text_services_detail, "Binding port 8096 & loading .NET 10");
            views.setTextColor(R.id.widget_text_services_detail, Color.parseColor("#52525B"));

            views.setTextColor(R.id.widget_btn_start, Color.parseColor("#52525B"));
            views.setTextColor(R.id.widget_btn_restart, Color.parseColor("#F59E0B"));
            views.setTextColor(R.id.widget_btn_stop, Color.parseColor("#E11D48"));
            views.setTextColor(R.id.widget_btn_web, Color.parseColor("#52525B"));
        } else if (isStopping) {
            views.setImageViewResource(R.id.widget_dot, R.drawable.widget_status_dot_amber);
            views.setTextViewText(R.id.widget_status_text, "STOPPING...");
            views.setTextColor(R.id.widget_status_text, Color.parseColor("#F97316"));

            views.setTextViewText(R.id.widget_uptime, "--:--:--");
            views.setTextColor(R.id.widget_uptime, Color.parseColor("#52525B"));

            views.setTextViewText(R.id.widget_text_endpoint, "Terminating Jellyfin...");
            views.setTextColor(R.id.widget_text_endpoint, Color.parseColor("#71717A"));

            views.setTextViewText(R.id.widget_text_services, "Flushing SQLite & state");
            views.setTextColor(R.id.widget_text_services, Color.parseColor("#71717A"));

            views.setTextViewText(R.id.widget_text_services_detail, "Releasing wake locks and port 8096");
            views.setTextColor(R.id.widget_text_services_detail, Color.parseColor("#52525B"));

            views.setTextColor(R.id.widget_btn_start, Color.parseColor("#52525B"));
            views.setTextColor(R.id.widget_btn_restart, Color.parseColor("#52525B"));
            views.setTextColor(R.id.widget_btn_stop, Color.parseColor("#52525B"));
            views.setTextColor(R.id.widget_btn_web, Color.parseColor("#52525B"));
        } else {
            views.setImageViewResource(R.id.widget_dot, R.drawable.widget_status_dot_red);
            views.setTextViewText(R.id.widget_status_text, isCrashed ? "ERROR" : "STOPPED");
            views.setTextColor(R.id.widget_status_text, isCrashed ? Color.parseColor("#EF4444") : Color.parseColor("#71717A"));

            views.setTextViewText(R.id.widget_uptime, "--:--:--");
            views.setTextColor(R.id.widget_uptime, Color.parseColor("#52525B"));

            views.setTextViewText(R.id.widget_text_endpoint, "Server offline");
            views.setTextColor(R.id.widget_text_endpoint, Color.parseColor("#71717A"));

            views.setTextViewText(R.id.widget_text_services, "Jellyfin Server Offline");
            views.setTextColor(R.id.widget_text_services, Color.parseColor("#52525B"));

            views.setTextViewText(R.id.widget_text_services_detail, "Tap START • " + tuning.getSummaryLabel());
            views.setTextColor(R.id.widget_text_services_detail, Color.parseColor("#3F3F46"));

            views.setTextColor(R.id.widget_btn_start, Color.parseColor("#FFFFFF"));
            views.setTextColor(R.id.widget_btn_restart, Color.parseColor("#52525B"));
            views.setTextColor(R.id.widget_btn_stop, Color.parseColor("#52525B"));
            views.setTextColor(R.id.widget_btn_web, Color.parseColor("#52525B"));
        }

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }

        Intent openAppIntent = new Intent(context, FinBowlActivity.class);
        openAppIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent piApp = PendingIntent.getActivity(context, 100, openAppIntent, flags);
        views.setOnClickPendingIntent(R.id.widget_root, piApp);

        Intent startIntent = new Intent(context, JellyfinServerService.class);
        startIntent.setAction(JellyfinServerService.ACTION_START_JELLYFIN);
        PendingIntent piStart = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? PendingIntent.getForegroundService(context, 104, startIntent, flags)
                : PendingIntent.getService(context, 104, startIntent, flags);
        views.setOnClickPendingIntent(R.id.widget_btn_start, piStart);

        Intent restartIntent = new Intent(context, JellyfinServerService.class);
        restartIntent.setAction(JellyfinServerService.ACTION_RESTART);
        PendingIntent piRestart = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? PendingIntent.getForegroundService(context, 105, restartIntent, flags)
                : PendingIntent.getService(context, 105, restartIntent, flags);
        views.setOnClickPendingIntent(R.id.widget_btn_restart, piRestart);

        Intent stopIntent = new Intent(context, JellyfinServerService.class);
        stopIntent.setAction(JellyfinServerService.ACTION_STOP_JELLYFIN);
        PendingIntent piStop = PendingIntent.getService(context, 106, stopIntent, flags);
        views.setOnClickPendingIntent(R.id.widget_btn_stop, piStop);

        Intent openWebIntent = new Intent(context, JellyfinWebActivity.class);
        openWebIntent.putExtra(JellyfinWebActivity.EXTRA_URL, "http://127.0.0.1:8096");
        openWebIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent piWeb = PendingIntent.getActivity(context, 101, openWebIntent, flags);
        views.setOnClickPendingIntent(R.id.widget_btn_web, piWeb);

        appWidgetManager.updateAppWidget(appWidgetId, views);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (intent == null) return;

        String action = intent.getAction();
        Log.d(TAG, "onReceive action=" + action);

        if (ACTION_PIN_WIDGET.equals(action)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                try {
                    AppWidgetManager appWidgetManager = AppWidgetManager.getInstance(context);
                    ComponentName myProvider = new ComponentName(context, FinBowlWidgetProvider.class);
                    if (appWidgetManager != null && appWidgetManager.isRequestPinAppWidgetSupported()) {
                        appWidgetManager.requestPinAppWidget(myProvider, null, null);
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "requestPinAppWidget error: " + t.getMessage());
                }
            }
        } else if (ACTION_WIDGET_UPDATE.equals(action)
                || AppWidgetManager.ACTION_APPWIDGET_UPDATE.equals(action)
                || AppWidgetManager.ACTION_APPWIDGET_OPTIONS_CHANGED.equals(action)) {
            updateAllWidgets(context);
        }
    }

    public static void updateAllWidgets(Context context) {
        if (context == null) return;
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(context);
            ComponentName cn = new ComponentName(context, FinBowlWidgetProvider.class);
            int[] ids = mgr.getAppWidgetIds(cn);
            if (ids != null && ids.length > 0) {
                for (int id : ids) {
                    updateAppWidget(context, mgr, id);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "updateAllWidgets failed: " + t.getMessage());
        }
    }

    private static String formatUptime(long sec) {
        if (sec <= 0) return "--:--:--";
        long h = sec / 3600;
        long m = (sec % 3600) / 60;
        long s = sec % 60;
        return String.format(Locale.ROOT, "%02d:%02d:%02d", h, m, s);
    }

    private static String getLanAddress() {
        String ip = NetworkUtils.getRawLanIp();
        return (ip != null ? ip : "127.0.0.1") + ":8096";
    }
}
