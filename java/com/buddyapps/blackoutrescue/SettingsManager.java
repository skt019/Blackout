package com.buddyapps.blackoutrescue;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Offline persistence for game settings, controls, graphics, and 240-map campaign progress.
 */
public class SettingsManager {
    private static final String PREFS_NAME = "blackout_rescue_prefs";

    public static final int GRAPHICS_LOW = 0;
    public static final int GRAPHICS_MEDIUM = 1;
    public static final int GRAPHICS_HIGH = 2;

    public static final int CTRL_TWIN_AUTO = 0;
    public static final int CTRL_TWIN_MANUAL = 1;
    public static final int CTRL_TAP_MOVE = 2;

    public static final int VIEW_ISO_3D = 0;
    public static final int VIEW_TOP_DOWN = 1;
    public static final int VIEW_ACTION_3D = 2;
    public static final int VIEW_NVG_ISO = 3;

    private final SharedPreferences prefs;

    public SettingsManager(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public boolean isSfxEnabled() {
        return prefs.getBoolean("sfx_enabled", true);
    }

    public void setSfxEnabled(boolean val) {
        prefs.edit().putBoolean("sfx_enabled", val).apply();
    }

    public int getSfxVolume() {
        return prefs.getInt("sfx_volume", 85);
    }

    public void setSfxVolume(int vol) {
        prefs.edit().putInt("sfx_volume", Math.max(0, Math.min(100, vol))).apply();
    }

    public boolean isMusicEnabled() {
        return prefs.getBoolean("music_enabled", true);
    }

    public void setMusicEnabled(boolean val) {
        prefs.edit().putBoolean("music_enabled", val).apply();
    }

    public int getMusicVolume() {
        return prefs.getInt("music_volume", 65);
    }

    public void setMusicVolume(int vol) {
        prefs.edit().putInt("music_volume", Math.max(0, Math.min(100, vol))).apply();
    }

    public int getGraphicsQuality() {
        return prefs.getInt("graphics_quality", GRAPHICS_HIGH);
    }

    public void setGraphicsQuality(int q) {
        prefs.edit().putInt("graphics_quality", Math.max(0, Math.min(2, q))).apply();
    }

    public int getControlMode() {
        return prefs.getInt("control_mode", CTRL_TWIN_AUTO);
    }

    public void setControlMode(int mode) {
        prefs.edit().putInt("control_mode", Math.max(0, Math.min(2, mode))).apply();
    }

    public boolean isHapticsEnabled() {
        return prefs.getBoolean("haptics_enabled", true);
    }

    public void setHapticsEnabled(boolean val) {
        prefs.edit().putBoolean("haptics_enabled", val).apply();
    }

    public boolean isShowMinimap() {
        return prefs.getBoolean("show_minimap", true);
    }

    public void setShowMinimap(boolean val) {
        prefs.edit().putBoolean("show_minimap", val).apply();
    }

    public boolean isAutoReload() {
        return prefs.getBoolean("auto_reload", true);
    }

    public void setAutoReload(boolean val) {
        prefs.edit().putBoolean("auto_reload", val).apply();
    }

    public int getCameraZoomPercent() {
        return prefs.getInt("camera_zoom_pct", 100);
    }

    public void setCameraZoomPercent(int pct) {
        prefs.edit().putInt("camera_zoom_pct", Math.max(55, Math.min(220, pct))).apply();
    }

    public float getCameraZoom() {
        return getCameraZoomPercent() / 100f;
    }

    public boolean isFreePlayAllMaps() {
        return prefs.getBoolean("free_play_all_maps", true);
    }

    public void setFreePlayAllMaps(boolean val) {
        prefs.edit().putBoolean("free_play_all_maps", val).apply();
    }

    public int getViewType() {
        return prefs.getInt("view_type", VIEW_ISO_3D);
    }

    public void setViewType(int viewType) {
        prefs.edit().putInt("view_type", Math.max(0, Math.min(3, viewType))).apply();
    }

    public int cycleViewType() {
        int next = (getViewType() + 1) % 4;
        setViewType(next);
        return next;
    }

    public static String getViewTypeName(int viewType) {
        switch (viewType) {
            case VIEW_TOP_DOWN: return "TOP-DOWN";
            case VIEW_ACTION_3D: return "ACTION 3D";
            case VIEW_NVG_ISO: return "NVG STEALTH";
            default: return "ISO 3D";
        }
    }

    public boolean isFogOfWarEnabled() {
        return prefs.getBoolean("fog_of_war", true);
    }

    public void setFogOfWarEnabled(boolean val) {
        prefs.edit().putBoolean("fog_of_war", val).apply();
    }

    public int getCurrentLevel() {
        return prefs.getInt("current_level", 1);
    }

    public void setCurrentLevel(int level) {
        prefs.edit().putInt("current_level", Math.max(1, Math.min(240, level))).apply();
    }

    public int getHighestUnlockedLevel() {
        return prefs.getInt("highest_unlocked", 1);
    }

    public void unlockUpTo(int level) {
        int cur = getHighestUnlockedLevel();
        if (level > cur) {
            prefs.edit().putInt("highest_unlocked", Math.min(240, level)).apply();
        }
    }

    public boolean isLevelPlayable(int level) {
        return isFreePlayAllMaps() || level <= getHighestUnlockedLevel();
    }

    public int getLevelStars(int level) {
        return prefs.getInt("stars_" + level, 0);
    }

    public int getLevelBestTimeSec(int level) {
        return prefs.getInt("time_" + level, 0);
    }

    public void saveLevelResult(int level, int stars, int timeSec) {
        int prevStars = getLevelStars(level);
        int prevTime = getLevelBestTimeSec(level);
        SharedPreferences.Editor ed = prefs.edit();
        if (stars > prevStars) {
            ed.putInt("stars_" + level, stars);
        }
        if (prevTime == 0 || timeSec < prevTime) {
            ed.putInt("time_" + level, timeSec);
        }
        if (level >= getHighestUnlockedLevel() && level < 240) {
            ed.putInt("highest_unlocked", level + 1);
        }
        ed.putInt("current_level", Math.min(240, level + 1));
        ed.apply();
    }

    public int getTotalCompletedCount() {
        int count = 0;
        for (int i = 1; i <= 240; i++) {
            if (getLevelStars(i) > 0) count++;
        }
        return count;
    }

    public int getTotalStars() {
        int sum = 0;
        for (int i = 1; i <= 240; i++) {
            sum += getLevelStars(i);
        }
        return sum;
    }

    public void resetProgress() {
        SharedPreferences.Editor ed = prefs.edit();
        for (int i = 1; i <= 240; i++) {
            ed.remove("stars_" + i);
            ed.remove("time_" + i);
        }
        ed.putInt("highest_unlocked", 1);
        ed.putInt("current_level", 1);
        ed.apply();
    }
}
