package com.finbowl.app;

import android.app.ActivityManager;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.util.Log;

import com.termux.app.TermuxApplication;

/**
 * Native Android Application class for FinBowl Media Server.
 *
 * Coordinates standalone Jellyfin lifecycle, external media storage initialization
 * (/storage/emulated/0/FinBowlMedia), and aggressive UI memory trimming so low-RAM
 * Android devices preserve physical memory for the .NET Jellyfin daemon.
 */
public class FinBowlApplication extends TermuxApplication {

    private static final String TAG = "FinBowlApplication";
    private static FinBowlApplication sInstance;

    public static FinBowlApplication getInstance() {
        return sInstance;
    }

    @Override
    public void onCreate() {
        sInstance = this;
        super.onCreate();

        Context context = getApplicationContext();
        Log.i(TAG, "Initializing FinBowl standalone Jellyfin server application");

        try {
            MediaStorageManager.getInstance(context).initializeOnLaunch(context);
        } catch (Exception e) {
            Log.e(TAG, "Failed to initialize FinBowlMedia storage directories", e);
        }
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
                || level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            Log.i(TAG, "Trimming FinBowl UI memory (level=" + level + ") to protect Jellyfin daemon");
            System.gc();
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        Log.w(TAG, "System reported onLowMemory() - hinting UI GC to preserve Jellyfin process");
        System.gc();
    }

    public boolean isLowRamDevice() {
        try {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            return am != null && am.isLowRamDevice();
        } catch (Throwable ignored) {
            return false;
        }
    }
}
