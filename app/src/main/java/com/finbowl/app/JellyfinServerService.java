package com.finbowl.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import com.finbowl.app.core.LowRamConfig;
import com.termux.R;

/**
 * Foreground service keeping FinBowl's standalone Jellyfin server alive across Android OEMs.
 * Holds PARTIAL_WAKE_LOCK while Jellyfin is active and handles START_STICKY LMK revival.
 */
public class JellyfinServerService extends Service implements JellyfinController.Listener {

    private static final String TAG = "JellyfinServerService";
    public static final String ACTION_START = "com.finbowl.app.START";
    public static final String ACTION_START_JELLYFIN = "com.finbowl.app.START_JELLYFIN";
    public static final String ACTION_STOP_JELLYFIN = "com.finbowl.app.STOP_JELLYFIN";
    public static final String ACTION_RESTART = "com.finbowl.app.RESTART";
    public static final String ACTION_STOP = "com.finbowl.app.STOP";
    public static final String ACTION_KEEP_ALIVE = "com.finbowl.app.KEEP_ALIVE";
    public static final String CHANNEL_ID = "finbowl_server_service";
    private static final int NOTIFICATION_ID = 1001;

    private JellyfinController controller;
    private PowerManager.WakeLock wakeLock;
    private android.net.wifi.WifiManager.MulticastLock multicastLock;
    private final Handler lockHandler = new Handler(Looper.getMainLooper());
    private static final long DISCOVERY_WINDOW_MS = 60_000L; // 60 seconds SSDP/mDNS discovery window
    private final Runnable multicastReleaseRunnable = () -> {
        synchronized (JellyfinServerService.this) {
            if (multicastLock != null && multicastLock.isHeld()) {
                try {
                    multicastLock.release();
                    Log.i(TAG, "Wi-Fi MulticastLock released after discovery window");
                } catch (Exception e) {
                    Log.w(TAG, "Failed to release MulticastLock: " + e.getMessage());
                }
            }
        }
    };
    private boolean hasStarted = false;
    private long serviceStartTimeMs = 0;

    private static final String PREF_NAME = "finbowl_service";
    private static final String KEY_SERVER_ACTIVE = "server_active";

    private boolean isServerActivePref() {
        return getSharedPreferences(PREF_NAME, MODE_PRIVATE).getBoolean(KEY_SERVER_ACTIVE, false);
    }

    private void setServerActivePref(boolean active) {
        getSharedPreferences(PREF_NAME, MODE_PRIVATE).edit().putBoolean(KEY_SERVER_ACTIVE, active).apply();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        controller = JellyfinController.getInstance();
        controller.setContext(getApplicationContext());
        controller.addListener(this);
        acquireLocks();
        PasswordResetManager.getInstance(getApplicationContext()).startMonitoring();
        promoteToForeground(buildNotification("FinBowl Jellyfin", "Starting...", null, "Starting", false, false, false));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String action = intent.getAction();
            if (ACTION_START_JELLYFIN.equals(action) || ACTION_START.equals(action)) {
                Log.i(TAG, "Service received START - launching Jellyfin server");
                setServerActivePref(true);
                hasStarted = true;
                acquireLocks();
                promoteToForeground(buildNotification("FinBowl Jellyfin", "Starting...", null, "Starting", false, false, false));
                controller.start(getApplicationContext());
                updateNotificationState();
            } else if (ACTION_STOP_JELLYFIN.equals(action) || ACTION_STOP.equals(action)) {
                Log.i(TAG, "Service received STOP - stopping Jellyfin server");
                setServerActivePref(false);
                hasStarted = false;
                releaseLocks();
                controller.stop();
                updateNotificationState();
                stopSelf();
            } else if (ACTION_RESTART.equals(action)) {
                Log.i(TAG, "Service received RESTART - restarting Jellyfin server");
                setServerActivePref(true);
                hasStarted = true;
                acquireLocks();
                promoteToForeground(buildNotification("FinBowl Jellyfin", "Restarting server...", null, "Restarting", false, false, false));
                controller.restart(getApplicationContext());
                updateNotificationState();
            } else if (ACTION_KEEP_ALIVE.equals(action)) {
                hasStarted = true;
                acquireLocks();
                updateNotificationState();
            }
        } else {
            // Intent is null: restarted by Android OS after Low Memory Killer (START_STICKY)
            boolean wasActive = isServerActivePref();
            Log.i(TAG, "JellyfinServerService restarted by OS after LMK (wasActive=" + wasActive + ")");
            if (wasActive) {
                hasStarted = true;
                acquireLocks();
                promoteToForeground(buildNotification("FinBowl Jellyfin", "Recovering after OS kill...", null, "Recovering", false, false, false));
                controller.start(getApplicationContext());
                updateNotificationState();
            } else {
                releaseLocks();
                stopForegroundCompat();
                stopSelf();
            }
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (controller != null) {
            controller.removeListener(this);
        }
        PasswordResetManager.getInstance(getApplicationContext()).stopMonitoring();
        releaseLocks();
        stopForegroundCompat();
        super.onDestroy();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        Log.i(TAG, "Task removed from recents - preserving foreground Jellyfin service");
        super.onTaskRemoved(rootIntent);
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onServerChanged(final JellyfinController.State state) {
        updateNotificationState();
        FinBowlQuickSettingsTileService.requestTileUpdate(this);
    }

    @Override
    public void onBootstrapProgress(final String message, final int percent) {
        updateNotificationState();
    }

    private void updateNotificationState() {
        lockHandler.post(() -> {
            JellyfinController.State jfState = controller != null ? controller.getState() : JellyfinController.State.STOPPED;
            boolean jfRunning = (jfState == JellyfinController.State.RUNNING);
            boolean isInitializing = (jfState == JellyfinController.State.INITIALIZING);
            boolean isStarting = (jfState == JellyfinController.State.STARTING || isInitializing);
            boolean isFailed = (jfState == JellyfinController.State.FAILED
                    || jfState == JellyfinController.State.CRASHED
                    || jfState == JellyfinController.State.CRASH_LOOP);

            if (jfRunning) {
                if (serviceStartTimeMs == 0) {
                    serviceStartTimeMs = System.currentTimeMillis();
                }
            } else if (!isStarting) {
                serviceStartTimeMs = 0;
            }

            if (jfRunning || isStarting) {
                hasStarted = true;
                acquireLocks();

                String lan = NetworkUtils.getLanAddress();
                String fullUrl = (lan != null) ? lan : "http://127.0.0.1:8096";

                String title;
                String shortText;
                String expandedText;
                String subText;

                if (isInitializing) {
                    int pct = controller != null ? controller.getBootstrapProgressPercent() : 0;
                    String bMsg = controller != null ? controller.getBootstrapProgressMessage() : "Extracting runtime...";
                    int displayPct = Math.max(5, pct);
                    title = "FinBowl Setup (" + displayPct + "%)";
                    shortText = (bMsg != null && !bMsg.isEmpty()) ? bMsg : "Configuring Jellyfin runtime...";
                    expandedText = shortText;
                    subText = displayPct + "%";
                } else if (isStarting) {
                    title = "FinBowl Jellyfin";
                    shortText = "Starting Jellyfin server...";
                    expandedText = shortText;
                    subText = "Starting";
                } else {
                    LowRamConfig.LowRamTuning tuning = LowRamConfig.resolveTuning(getApplicationContext());
                    title = "FinBowl Jellyfin";
                    shortText = fullUrl;
                    expandedText = fullUrl + "\n" + tuning.getSummaryLabel();
                    subText = "Online";
                }

                Notification notification = buildNotification(title, shortText, expandedText, subText, jfRunning, isInitializing, false);
                promoteToForeground(notification);
                com.finbowl.app.widget.FinBowlWidgetProvider.updateAllWidgets(getApplicationContext());
            } else if (isFailed && hasStarted) {
                serviceStartTimeMs = 0;
                releaseLocks();
                String err = (controller != null && controller.getLastError() != null) ? controller.getLastError() : "Server stopped unexpectedly";
                String title = (jfState == JellyfinController.State.CRASH_LOOP) ? "FinBowl: Crash Loop" : "FinBowl: Server Error";
                Notification failNotif = buildNotification(title, err, err, "Error", false, false, true);
                promoteToForeground(failNotif);
                com.finbowl.app.widget.FinBowlWidgetProvider.updateAllWidgets(getApplicationContext());
            } else if (hasStarted) {
                serviceStartTimeMs = 0;
                hasStarted = false;
                releaseLocks();
                com.finbowl.app.widget.FinBowlWidgetProvider.updateAllWidgets(getApplicationContext());
                stopForegroundCompat();
                stopSelf();
            }
        });
    }

    private void stopForegroundCompat() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE);
            } else {
                stopForeground(true);
            }
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.cancel(NOTIFICATION_ID);
            }
        } catch (Throwable ignored) {}
    }

    private void promoteToForeground(Notification notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try {
                    startForeground(NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
                    return;
                } catch (Throwable t) {
                    Log.w(TAG, "startForeground mediaPlayback failed, falling back: " + t.getMessage());
                }
            }
            startForeground(NOTIFICATION_ID, notification);
        } catch (Throwable e) {
            Log.e(TAG, "startForeground error: " + e.getMessage(), e);
        }
    }

    private synchronized void acquireLocks() {
        if (wakeLock == null) {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FinBowl:ServerWakeLock");
                wakeLock.setReferenceCounted(false);
            }
        }
        if (wakeLock != null && !wakeLock.isHeld()) {
            wakeLock.acquire(24 * 60 * 60 * 1000L);
            Log.i(TAG, "CPU WakeLock acquired for FinBowl Jellyfin server");
        }
        acquireDiscoveryMulticastLock(DISCOVERY_WINDOW_MS);
    }

    public synchronized void acquireDiscoveryMulticastLock(long durationMs) {
        if (multicastLock == null) {
            try {
                android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
                if (wm != null) {
                    multicastLock = wm.createMulticastLock("FinBowl:SmartTvMulticastLock");
                    multicastLock.setReferenceCounted(false);
                }
            } catch (Exception e) {
                Log.w(TAG, "Could not initialize Wi-Fi MulticastLock: " + e.getMessage());
            }
        }
        if (multicastLock != null) {
            try {
                if (!multicastLock.isHeld()) {
                    multicastLock.acquire();
                    Log.i(TAG, "Wi-Fi MulticastLock acquired for " + (durationMs / 1000) + "s discovery window");
                }
                lockHandler.removeCallbacks(multicastReleaseRunnable);
                lockHandler.postDelayed(multicastReleaseRunnable, durationMs);
            } catch (Exception e) {
                Log.w(TAG, "Failed to acquire MulticastLock: " + e.getMessage());
            }
        }
    }

    private synchronized void releaseLocks() {
        lockHandler.removeCallbacks(multicastReleaseRunnable);
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
            Log.i(TAG, "CPU WakeLock released");
        }
        if (multicastLock != null && multicastLock.isHeld()) {
            try {
                multicastLock.release();
                Log.i(TAG, "Wi-Fi MulticastLock released");
            } catch (Exception e) {
                Log.w(TAG, "Failed to release MulticastLock: " + e.getMessage());
            }
        }
    }

    private Notification buildNotification(String title, String shortText, String expandedText, String subText,
                                           boolean isJfRunning, boolean isInitializing, boolean isFailed) {
        Intent openIntent = new Intent(this, FinBowlActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(
                this, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stopIntent = new Intent(this, JellyfinServerService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(
                this, 1, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(title)
                .setContentText(shortText)
                .setSmallIcon(R.drawable.ic_notification_jellyfin)
                .setContentIntent(openPi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT);

        if (subText != null && !subText.isEmpty()) {
            builder.setSubText(subText);
        }

        if (isJfRunning) {
            builder.setColor(Color.parseColor("#10B981"));
            if (serviceStartTimeMs > 0) {
                builder.setWhen(serviceStartTimeMs);
                builder.setUsesChronometer(true);
            }
        } else if (isInitializing) {
            builder.setColor(Color.parseColor("#38BDF8"));
            int pct = controller != null ? controller.getBootstrapProgressPercent() : 0;
            builder.setProgress(100, Math.max(5, pct), false);
        } else if (isFailed) {
            builder.setColor(Color.parseColor("#EF4444"));
        } else {
            builder.setColor(Color.parseColor("#F59E0B"));
        }

        if (expandedText != null && !expandedText.isEmpty()) {
            builder.setStyle(new NotificationCompat.BigTextStyle()
                    .setBigContentTitle(title)
                    .bigText(expandedText));
        }

        if (isJfRunning) {
            Intent webIntent = new Intent(this, JellyfinWebActivity.class);
            webIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent webPi = PendingIntent.getActivity(
                    this, 2, webIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            builder.addAction(R.drawable.ic_open_in_browser, "Open", webPi);
            builder.addAction(R.drawable.ic_stop, "Stop", stopPi);
        } else if (isFailed) {
            Intent retryIntent = new Intent(this, JellyfinServerService.class);
            retryIntent.setAction(ACTION_START);
            PendingIntent retryPi = PendingIntent.getService(
                    this, 3, retryIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            builder.addAction(R.drawable.ic_restart, "Retry", retryPi);
            builder.addAction(R.drawable.ic_finbowl_logo, "Dashboard", openPi);
        } else {
            builder.addAction(R.drawable.ic_stop, "Stop", stopPi);
        }

        return builder.build();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                try {
                    nm.deleteNotificationChannel("jellyfin_server");
                } catch (Throwable ignored) {}
                NotificationChannel channel = new NotificationChannel(
                        CHANNEL_ID,
                        "FinBowl Jellyfin Server",
                        NotificationManager.IMPORTANCE_DEFAULT
                );
                channel.setDescription("Standalone Jellyfin media server background supervision");
                channel.setShowBadge(false);
                channel.enableVibration(false);
                channel.setSound(null, null);
                channel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
                nm.createNotificationChannel(channel);
            }
        }
    }
}
