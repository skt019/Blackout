package com.buddyapps.blackoutrescue;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Main Activity hosting the live 60FPS isometric game view and tactical Sci-Fi UI overlays
 * (Main Menu, 240-Map Selector, Settings, Briefing, Pause, Victory, Defeat).
 */
public class MainActivity extends Activity implements GameSurfaceView.GameListener {

    private static final int COL_BG_PANEL = Color.argb(228, 9, 18, 29);
    private static final int COL_BG_CARD = Color.argb(235, 14, 28, 44);
    private static final int COL_CYAN = Color.rgb(53, 215, 255);
    private static final int COL_GREEN = Color.rgb(55, 245, 145);
    private static final int COL_ORANGE = Color.rgb(255, 155, 45);
    private static final int COL_RED = Color.rgb(255, 78, 72);
    private static final int COL_TEXT = Color.rgb(228, 244, 255);
    private static final int COL_MUTED = Color.rgb(138, 172, 198);

    private SettingsManager settings;
    private SoundEngine sound;
    private GameSurfaceView gameView;
    private FrameLayout rootLayout;
    private FrameLayout overlayContainer;

    private enum ScreenState { MENU, PLAYING, PAUSED, MAP_SELECT, SETTINGS, BRIEFING, RESULT }
    private ScreenState screenState = ScreenState.MENU;
    private ScreenState returnToAfterSettings = ScreenState.MENU;
    private int selectedOpTab = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        enableImmersiveMode();

        settings = new SettingsManager(this);
        sound = new SoundEngine(settings);

        rootLayout = new FrameLayout(this);
        gameView = new GameSurfaceView(this, settings, sound);
        gameView.setListener(this);
        rootLayout.addView(gameView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        overlayContainer = new FrameLayout(this);
        rootLayout.addView(overlayContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(rootLayout);

        selectedOpTab = MapGenerator.getOperationIndex(settings.getCurrentLevel());
        gameView.startPreview(settings.getCurrentLevel());
        showMainMenu();
    }

    private void enableImmersiveMode() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) enableImmersiveMode();
    }

    @Override
    protected void onResume() {
        super.onResume();
        sound.updateMusicState();
    }

    @Override
    protected void onPause() {
        super.onPause();
        sound.stopMusic();
        if (screenState == ScreenState.PLAYING) {
            gameView.setPaused(true);
            showPauseOverlay();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        sound.release();
    }

    @Override
    public void onBackPressed() {
        switch (screenState) {
            case PLAYING:
                gameView.setPaused(true);
                showPauseOverlay();
                break;
            case PAUSED:
                resumeMission();
                break;
            case SETTINGS:
                if (returnToAfterSettings == ScreenState.PAUSED) {
                    showPauseOverlay();
                } else {
                    showMainMenu();
                }
                break;
            case MAP_SELECT:
            case BRIEFING:
            case RESULT:
                showMainMenu();
                break;
            case MENU:
                super.onBackPressed();
                break;
        }
    }

    // ==================== MAIN MENU ====================

    private void showMainMenu() {
        screenState = ScreenState.MENU;
        overlayContainer.removeAllViews();
        overlayContainer.setVisibility(View.VISIBLE);
        gameView.startPreview(settings.getCurrentLevel());

        FrameLayout wrapper = new FrameLayout(this);
        wrapper.setPadding(dp(24), dp(18), dp(24), dp(12));

        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);
        center.setPadding(dp(28), dp(22), dp(28), dp(22));
        center.setBackground(makePanelBg(COL_BG_PANEL, COL_CYAN, dp(14)));

        TextView badge = makeText("TACTICAL 2.5D OFFLINE OPERATION", 11, COL_ORANGE, true);
        badge.setLetterSpacing(0.18f);
        center.addView(badge);

        TextView title = makeText("BLACKOUT", 34, COL_TEXT, true);
        title.setLetterSpacing(0.14f);
        title.setPadding(0, dp(2), 0, dp(2));
        center.addView(title);

        int curLv = settings.getCurrentLevel();
        int completed = settings.getTotalCompletedCount();
        int stars = settings.getTotalStars();
        TextView stats = makeText(
                "240 OFFLINE MAPS  •  COMPLETED: " + completed + "/240  •  ★ " + stars + "/720",
                12, COL_CYAN, true);
        stats.setPadding(0, 0, 0, dp(16));
        center.addView(stats);

        LinearLayout btnRow1 = new LinearLayout(this);
        btnRow1.setOrientation(LinearLayout.HORIZONTAL);
        btnRow1.setGravity(Gravity.CENTER);

        Button playBtn = makeActionBtn("PLAY MISSION #" + String.format("%03d", curLv), COL_GREEN, Color.rgb(10, 26, 18));
        playBtn.setOnClickListener(v -> {
            sound.playClick();
            launchMission(curLv);
        });
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(dp(240), dp(48));
        lp1.setMargins(dp(6), dp(4), dp(6), dp(4));
        btnRow1.addView(playBtn, lp1);

        Button mapBtn = makeActionBtn("240 MAPS SELECT", COL_CYAN, Color.rgb(10, 24, 38));
        mapBtn.setOnClickListener(v -> {
            sound.playClick();
            showMapSelect();
        });
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(dp(210), dp(48));
        lp2.setMargins(dp(6), dp(4), dp(6), dp(4));
        btnRow1.addView(mapBtn, lp2);
        center.addView(btnRow1);

        LinearLayout btnRow2 = new LinearLayout(this);
        btnRow2.setOrientation(LinearLayout.HORIZONTAL);
        btnRow2.setGravity(Gravity.CENTER);

        Button setBtn = makeActionBtn("SETTINGS", Color.rgb(160, 200, 230), Color.rgb(14, 24, 36));
        setBtn.setOnClickListener(v -> {
            sound.playClick();
            returnToAfterSettings = ScreenState.MENU;
            showSettings();
        });
        LinearLayout.LayoutParams lp3 = new LinearLayout.LayoutParams(dp(210), dp(44));
        lp3.setMargins(dp(6), dp(8), dp(6), dp(2));
        btnRow2.addView(setBtn, lp3);

        Button briefBtn = makeActionBtn("HOW TO PLAY", COL_ORANGE, Color.rgb(24, 18, 12));
        briefBtn.setOnClickListener(v -> {
            sound.playClick();
            showBriefing();
        });
        LinearLayout.LayoutParams lp4 = new LinearLayout.LayoutParams(dp(210), dp(44));
        lp4.setMargins(dp(6), dp(8), dp(6), dp(2));
        btnRow2.addView(briefBtn, lp4);
        center.addView(btnRow2);

        FrameLayout.LayoutParams centerLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        wrapper.addView(center, centerLp);

        // Developer credit in very small letters ("ekdam chote aksharo mein")
        TextView devCredit = new TextView(this);
        devCredit.setText("Dev: Santosh Thakur");
        devCredit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
        devCredit.setTextColor(Color.argb(175, 160, 200, 225));
        FrameLayout.LayoutParams devLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        devLp.setMargins(0, 0, dp(8), dp(4));
        wrapper.addView(devCredit, devLp);

        overlayContainer.addView(wrapper, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    // ==================== 240 MAPS SELECTOR ====================

    private void showMapSelect() {
        screenState = ScreenState.MAP_SELECT;
        overlayContainer.removeAllViews();
        overlayContainer.setVisibility(View.VISIBLE);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(Color.argb(238, 8, 16, 26));
        panel.setPadding(dp(18), dp(14), dp(18), dp(12));

        // Top Header Bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);

        Button backBtn = makeSmallBtn("← BACK", COL_CYAN);
        backBtn.setOnClickListener(v -> {
            sound.playClick();
            showMainMenu();
        });
        topBar.addView(backBtn);

        TextView heading = makeText("OPERATIONS & 240 OFFLINE MAPS", 18, COL_TEXT, true);
        heading.setPadding(dp(14), 0, 0, 0);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        topBar.addView(heading, hLp);

        Button jumpBtn = makeSmallBtn("JUMP TO #", COL_ORANGE);
        jumpBtn.setOnClickListener(v -> {
            sound.playClick();
            promptJumpToMap();
        });
        topBar.addView(jumpBtn);

        panel.addView(topBar);

        // 6 Operation Tabs
        HorizontalScrollView tabScroll = new HorizontalScrollView(this);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabScroll.setPadding(0, dp(10), 0, dp(8));
        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int op = 0; op < MapGenerator.OPERATION_NAMES.length; op++) {
            final int opIdx = op;
            int start = op * MapGenerator.MAPS_PER_OP + 1;
            int end = start + MapGenerator.MAPS_PER_OP - 1;
            boolean active = (op == selectedOpTab);
            Button tBtn = makeSmallBtn(
                    "OP " + (op + 1) + ": " + MapGenerator.OPERATION_NAMES[op] + " (" + start + "-" + end + ")",
                    active ? COL_GREEN : COL_MUTED);
            if (active) {
                tBtn.setBackground(makePanelBg(Color.rgb(18, 52, 40), COL_GREEN, dp(8)));
            }
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
            tlp.setMargins(0, 0, dp(8), 0);
            tBtn.setOnClickListener(v -> {
                sound.playClick();
                selectedOpTab = opIdx;
                showMapSelect();
            });
            tabRow.addView(tBtn, tlp);
        }
        tabScroll.addView(tabRow);
        panel.addView(tabScroll);

        // Map Grid (40 maps per operation)
        ScrollView scroll = new ScrollView(this);
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(5);
        grid.setUseDefaultMargins(true);

        int startMap = selectedOpTab * MapGenerator.MAPS_PER_OP + 1;
        int endMap = startMap + MapGenerator.MAPS_PER_OP - 1;
        for (int lv = startMap; lv <= endMap; lv++) {
            final int mapNum = lv;
            boolean playable = settings.isLevelPlayable(lv);
            int stars = settings.getLevelStars(lv);

            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER);
            card.setPadding(dp(6), dp(8), dp(6), dp(8));

            int border = !playable ? Color.rgb(65, 78, 92)
                    : (stars > 0 ? COL_GREEN : COL_CYAN);
            card.setBackground(makePanelBg(COL_BG_CARD, border, dp(8)));

            TextView numTv = makeText(String.format("#%03d", lv), 14,
                    playable ? COL_TEXT : COL_MUTED, true);
            card.addView(numTv);

            TextView codeTv = makeText(MapGenerator.getMissionCodeName(lv), 9, COL_MUTED, false);
            codeTv.setSingleLine(true);
            card.addView(codeTv);

            String starStr;
            if (!playable) {
                starStr = "LOCKED";
            } else if (stars == 0) {
                starStr = MapGenerator.getHostageCountForLevel(lv) + " HOSTAGES";
            } else {
                StringBuilder sb = new StringBuilder();
                for (int s = 0; s < 3; s++) sb.append(s < stars ? "★" : "☆");
                starStr = sb.toString();
            }
            TextView stTv = makeText(starStr, 10,
                    !playable ? Color.rgb(120, 130, 145) : (stars > 0 ? COL_ORANGE : COL_CYAN), true);
            card.addView(stTv);

            card.setOnClickListener(v -> {
                if (!playable) {
                    Toast.makeText(this, "Complete previous map or enable Unlock All Maps in Settings", Toast.LENGTH_SHORT).show();
                    return;
                }
                sound.playClick();
                launchMission(mapNum);
            });

            GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
            glp.width = 0;
            glp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            glp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            glp.setMargins(dp(4), dp(4), dp(4), dp(4));
            grid.addView(card, glp);
        }

        scroll.addView(grid);
        panel.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        overlayContainer.addView(panel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void promptJumpToMap() {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setHint("Enter Map # (1 - 240)");
        new AlertDialog.Builder(this)
                .setTitle("Jump to Map (1 - 240)")
                .setView(input)
                .setPositiveButton("PLAY", (d, w) -> {
                    try {
                        int num = Integer.parseInt(input.getText().toString().trim());
                        if (num < 1 || num > 240) throw new NumberFormatException();
                        if (!settings.isLevelPlayable(num)) {
                            Toast.makeText(this, "Map locked! Turn on Unlock All Maps in Settings.", Toast.LENGTH_SHORT).show();
                        } else {
                            launchMission(num);
                        }
                    } catch (NumberFormatException ex) {
                        Toast.makeText(this, "Enter a number between 1 and 240", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("CANCEL", null)
                .show();
    }

    // ==================== SETTINGS SCREEN ====================

    private void showSettings() {
        screenState = ScreenState.SETTINGS;
        overlayContainer.removeAllViews();
        overlayContainer.setVisibility(View.VISIBLE);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(Color.argb(240, 8, 16, 26));
        panel.setPadding(dp(22), dp(14), dp(22), dp(10));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button backBtn = makeSmallBtn("← BACK", COL_CYAN);
        backBtn.setOnClickListener(v -> {
            sound.playClick();
            if (returnToAfterSettings == ScreenState.PAUSED) {
                showPauseOverlay();
            } else {
                showMainMenu();
            }
        });
        header.addView(backBtn);
        TextView title = makeText("GAME SETTINGS", 19, COL_TEXT, true);
        title.setPadding(dp(16), 0, 0, 0);
        header.addView(title);
        panel.addView(header);

        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, dp(10), 0, dp(10));

        // 1. Camera View Type (4 Views)
        list.addView(makeCycleRow("Camera View Type (Also switchable in-game)",
                new String[]{"ISO 3D (CLASSIC)", "TOP-DOWN (OVERHEAD)", "ACTION 3D (LOW)", "NVG STEALTH (NIGHT)"},
                settings.getViewType(),
                idx -> settings.setViewType(idx)));

        // 2. Blackout Fog-of-War Darkness & Light Reveal
        list.addView(makeSwitchRow("Blackout Darkness (Light Reveals Map & Hostiles)", settings.isFogOfWarEnabled(),
                val -> settings.setFogOfWarEnabled(val)));

        // 3. Graphics Quality
        list.addView(makeCycleRow("Graphics Quality",
                new String[]{"LOW (BATTERY)", "MEDIUM (BALANCED)", "HIGH (ULTRA LIGHTS)"},
                settings.getGraphicsQuality(),
                idx -> settings.setGraphicsQuality(idx)));

        // 2. Control Mode
        list.addView(makeCycleRow("Control Scheme",
                new String[]{"TWIN-STICK + AUTO AIM", "TWIN-STICK MANUAL AIM", "TAP TO MOVE + AUTO AIM"},
                settings.getControlMode(),
                idx -> settings.setControlMode(idx)));

        // 3. Sound Effects Toggle + Volume
        list.addView(makeSwitchRow("Sound Effects (Gunfire & Alerts)", settings.isSfxEnabled(),
                val -> settings.setSfxEnabled(val)));
        list.addView(makeSliderRow("SFX Volume", settings.getSfxVolume(), 0, 100, "%",
                val -> settings.setSfxVolume(val)));

        // 4. Ambience Music Toggle + Volume
        list.addView(makeSwitchRow("Tactical Ambience Music", settings.isMusicEnabled(),
                val -> {
                    settings.setMusicEnabled(val);
                    sound.updateMusicState();
                }));
        list.addView(makeSliderRow("Music Volume", settings.getMusicVolume(), 0, 100, "%",
                val -> settings.setMusicVolume(val)));

        // 5. Camera Zoom
        list.addView(makeSliderRow("Camera 3D Zoom (Also −/+ or Pinch in-game)", settings.getCameraZoomPercent(), 55, 220, "%",
                val -> settings.setCameraZoomPercent(val)));

        // 6. Minimap, Auto-Reload, Haptics, Unlock All Maps
        list.addView(makeSwitchRow("Tactical Minimap", settings.isShowMinimap(),
                val -> settings.setShowMinimap(val)));
        list.addView(makeSwitchRow("Auto-Reload Empty Magazine", settings.isAutoReload(),
                val -> settings.setAutoReload(val)));
        list.addView(makeSwitchRow("Vibration / Haptics", settings.isHapticsEnabled(),
                val -> settings.setHapticsEnabled(val)));
        list.addView(makeSwitchRow("Free Play (Unlock All 240 Maps)", settings.isFreePlayAllMaps(),
                val -> settings.setFreePlayAllMaps(val)));

        // 7. Reset Progress button
        LinearLayout resetRow = new LinearLayout(this);
        resetRow.setOrientation(LinearLayout.HORIZONTAL);
        resetRow.setGravity(Gravity.CENTER_VERTICAL);
        resetRow.setPadding(dp(12), dp(10), dp(12), dp(10));
        resetRow.setBackground(makePanelBg(COL_BG_CARD, COL_RED, dp(8)));
        TextView resetLbl = makeText("Reset Campaign Progress & Stars", 14, COL_TEXT, false);
        resetRow.addView(resetLbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button resetBtn = makeSmallBtn("RESET", COL_RED);
        resetBtn.setOnClickListener(v -> {
            sound.playClick();
            new AlertDialog.Builder(this)
                    .setTitle("Reset Progress?")
                    .setMessage("This will clear stars and best times for all 240 maps.")
                    .setPositiveButton("RESET", (d, w) -> {
                        settings.resetProgress();
                        Toast.makeText(this, "Progress reset", Toast.LENGTH_SHORT).show();
                    })
                    .setNegativeButton("CANCEL", null)
                    .show();
        });
        resetRow.addView(resetBtn);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.setMargins(0, dp(6), 0, dp(6));
        list.addView(resetRow, rlp);

        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Tiny developer credit footer
        TextView devFooter = new TextView(this);
        devFooter.setText("Developer: Santosh Thakur  •  100% Offline Tactical Engine");
        devFooter.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
        devFooter.setTextColor(Color.argb(170, 150, 185, 210));
        devFooter.setGravity(Gravity.END);
        panel.addView(devFooter);

        overlayContainer.addView(panel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    // ==================== BRIEFING SCREEN ====================

    private void showBriefing() {
        screenState = ScreenState.BRIEFING;
        overlayContainer.removeAllViews();
        overlayContainer.setVisibility(View.VISIBLE);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(18), dp(24), dp(18));
        box.setBackground(makePanelBg(COL_BG_PANEL, COL_CYAN, dp(14)));

        box.addView(makeText("MISSION BRIEFING & CONTROLS", 20, COL_CYAN, true));
        String guide = "\n"
                + "• OBJECTIVE: Infiltrate the large compound, rescue every orange-suited HOSTAGE (Zone A..J), and escort them back along the green dashed path to the RESCUE POINT.\n\n"
                + "• WEAPONS & COMBAT: Hold FIRE to eliminate hostiles. Tap the weapon button (M4A1 / M870 / MP5 / SR-25) anytime to switch guns! Tap RLD to reload or FLSH for Flashbang.\n\n"
                + "• SUPPLIES: Look for glowing white Health Boxes (+40 HP), gold-striped Ammo Crates (+45 AMMO), Flashbangs, and enemy loot drops scattered everywhere.\n\n"
                + "• VIEW & 3D ZOOM: Tap VIEW at top-left to switch between 4 views (ISO 3D, TOP-DOWN, ACTION 3D, NVG STEALTH), and use − / + or two-finger pinch to zoom 3D anytime.\n\n"
                + "• BLACKOUT FOG: Unexplored areas & hostiles stay hidden in darkness until your soldier reaches and lights them up.\n\n"
                + "• 240 MAPS: 6 Operations × 40 unique offline maps with dynamic lights, watchtowers, and escalating enemy squads.";
        TextView body = makeText(guide, 13, COL_TEXT, false);
        body.setGravity(Gravity.START);
        box.addView(body);

        Button okBtn = makeActionBtn("GOT IT", COL_GREEN, Color.rgb(12, 32, 22));
        okBtn.setOnClickListener(v -> {
            sound.playClick();
            showMainMenu();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(180), dp(44));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.topMargin = dp(14);
        box.addView(okBtn, lp);

        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                dp(620), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        overlayContainer.addView(box, flp);
    }

    // ==================== GAMEPLAY & OVERLAYS ====================

    private void launchMission(int levelNum) {
        settings.setCurrentLevel(levelNum);
        screenState = ScreenState.PLAYING;
        overlayContainer.removeAllViews();
        overlayContainer.setVisibility(View.GONE);
        gameView.startMission(levelNum);
        sound.updateMusicState();
    }

    private void resumeMission() {
        screenState = ScreenState.PLAYING;
        overlayContainer.removeAllViews();
        overlayContainer.setVisibility(View.GONE);
        gameView.setPaused(false);
    }

    @Override
    public void onPauseRequested() {
        gameView.setPaused(true);
        showPauseOverlay();
    }

    private void showPauseOverlay() {
        screenState = ScreenState.PAUSED;
        overlayContainer.removeAllViews();
        overlayContainer.setVisibility(View.VISIBLE);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(28), dp(22), dp(28), dp(22));
        box.setBackground(makePanelBg(COL_BG_PANEL, COL_CYAN, dp(14)));

        box.addView(makeText("MISSION PAUSED", 22, COL_CYAN, true));
        TextView sub = makeText("MISSION #" + String.format("%03d", gameView.getCurrentLevelNumber())
                + " • " + MapGenerator.getMissionCodeName(gameView.getCurrentLevelNumber()), 12, COL_MUTED, true);
        sub.setPadding(0, dp(4), 0, dp(14));
        box.addView(sub);

        addOverlayBtn(box, "RESUME", COL_GREEN, Color.rgb(12, 32, 22), v -> resumeMission());
        addOverlayBtn(box, "RESTART MISSION", COL_ORANGE, Color.rgb(30, 22, 12),
                v -> launchMission(gameView.getCurrentLevelNumber()));
        addOverlayBtn(box, "SETTINGS", COL_CYAN, Color.rgb(12, 26, 38), v -> {
            returnToAfterSettings = ScreenState.PAUSED;
            showSettings();
        });
        addOverlayBtn(box, "240 MAPS SELECT", COL_MUTED, Color.rgb(18, 24, 34), v -> showMapSelect());
        addOverlayBtn(box, "MAIN MENU", COL_RED, Color.rgb(34, 14, 16), v -> showMainMenu());

        overlayContainer.addView(box, new FrameLayout.LayoutParams(
                dp(340), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
    }

    @Override
    public void onMissionVictory(int levelNumber, int stars, int timeSec, int kills, int hpRemaining) {
        settings.saveLevelResult(levelNumber, stars, timeSec);
        screenState = ScreenState.RESULT;
        overlayContainer.removeAllViews();
        overlayContainer.setVisibility(View.VISIBLE);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(28), dp(22), dp(28), dp(22));
        box.setBackground(makePanelBg(COL_BG_PANEL, COL_GREEN, dp(14)));

        box.addView(makeText("MISSION ACCOMPLISHED!", 22, COL_GREEN, true));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 3; i++) sb.append(i < stars ? "★ " : "☆ ");
        TextView starsTv = makeText(sb.toString().trim(), 28, COL_ORANGE, true);
        starsTv.setPadding(0, dp(6), 0, dp(6));
        box.addView(starsTv);

        TextView stats = makeText(
                "TIME: " + timeSec + "s   •   HOSTILES NEUTRALIZED: " + kills + "   •   HP: " + hpRemaining + "%",
                13, COL_TEXT, true);
        stats.setPadding(0, 0, 0, dp(16));
        box.addView(stats);

        if (levelNumber < MapGenerator.TOTAL_MAPS) {
            addOverlayBtn(box, "NEXT MISSION (#" + String.format("%03d", levelNumber + 1) + ")",
                    COL_GREEN, Color.rgb(12, 32, 22), v -> launchMission(levelNumber + 1));
        }
        addOverlayBtn(box, "REPLAY MISSION", COL_CYAN, Color.rgb(12, 26, 38),
                v -> launchMission(levelNumber));
        addOverlayBtn(box, "240 MAPS SELECT", COL_MUTED, Color.rgb(18, 24, 34), v -> showMapSelect());
        addOverlayBtn(box, "MAIN MENU", COL_ORANGE, Color.rgb(28, 20, 12), v -> showMainMenu());

        overlayContainer.addView(box, new FrameLayout.LayoutParams(
                dp(420), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
    }

    @Override
    public void onMissionFailed(int levelNumber, String reason) {
        screenState = ScreenState.RESULT;
        overlayContainer.removeAllViews();
        overlayContainer.setVisibility(View.VISIBLE);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(28), dp(22), dp(28), dp(22));
        box.setBackground(makePanelBg(COL_BG_PANEL, COL_RED, dp(14)));

        box.addView(makeText("MISSION FAILED", 24, COL_RED, true));
        TextView sub = makeText(reason + "  •  MISSION #" + String.format("%03d", levelNumber), 13, COL_TEXT, true);
        sub.setPadding(0, dp(6), 0, dp(16));
        box.addView(sub);

        addOverlayBtn(box, "RETRY MISSION", COL_GREEN, Color.rgb(12, 32, 22),
                v -> launchMission(levelNumber));
        addOverlayBtn(box, "240 MAPS SELECT", COL_CYAN, Color.rgb(12, 26, 38), v -> showMapSelect());
        addOverlayBtn(box, "MAIN MENU", COL_MUTED, Color.rgb(18, 24, 34), v -> showMainMenu());

        overlayContainer.addView(box, new FrameLayout.LayoutParams(
                dp(360), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
    }

    // ==================== UI HELPERS ====================

    private interface IntCb { void onChanged(int val); }
    private interface BoolCb { void onChanged(boolean val); }

    private LinearLayout makeSwitchRow(String label, boolean initial, BoolCb cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(8), dp(12), dp(8));
        row.setBackground(makePanelBg(COL_BG_CARD, Color.argb(120, 53, 215, 255), dp(8)));

        TextView tv = makeText(label, 14, COL_TEXT, false);
        tv.setGravity(Gravity.START);
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = new Switch(this);
        sw.setChecked(initial);
        sw.setOnCheckedChangeListener((b, isChecked) -> {
            sound.playClick();
            cb.onChanged(isChecked);
        });
        row.addView(sw);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(4), 0, dp(4));
        row.setLayoutParams(lp);
        return row;
    }

    private LinearLayout makeSliderRow(String label, int initial, int min, int max, String unit, IntCb cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(8), dp(12), dp(8));
        row.setBackground(makePanelBg(COL_BG_CARD, Color.argb(120, 53, 215, 255), dp(8)));

        TextView tv = makeText(label, 14, COL_TEXT, false);
        tv.setGravity(Gravity.START);
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.42f));

        TextView valTv = makeText(initial + unit, 13, COL_CYAN, true);
        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(initial - min);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int p, boolean fromUser) {
                int v = min + p;
                valTv.setText(v + unit);
                if (fromUser) cb.onChanged(v);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        row.addView(sb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.46f));
        row.addView(valTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.12f));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(4), 0, dp(4));
        row.setLayoutParams(lp);
        return row;
    }

    private LinearLayout makeCycleRow(String label, String[] options, int initialIdx, IntCb cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(8), dp(12), dp(8));
        row.setBackground(makePanelBg(COL_BG_CARD, Color.argb(120, 53, 215, 255), dp(8)));

        TextView tv = makeText(label, 14, COL_TEXT, false);
        tv.setGravity(Gravity.START);
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final int[] idx = {Math.max(0, Math.min(options.length - 1, initialIdx))};
        Button btn = makeSmallBtn(options[idx[0]], COL_CYAN);
        btn.setOnClickListener(v -> {
            sound.playClick();
            idx[0] = (idx[0] + 1) % options.length;
            btn.setText(options[idx[0]]);
            cb.onChanged(idx[0]);
        });
        row.addView(btn);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(4), 0, dp(4));
        row.setLayoutParams(lp);
        return row;
    }

    private void addOverlayBtn(LinearLayout parent, String text, int borderCol, int fillCol, View.OnClickListener click) {
        Button b = makeActionBtn(text, borderCol, fillCol);
        b.setOnClickListener(v -> {
            sound.playClick();
            click.onClick(v);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        lp.setMargins(0, dp(5), 0, dp(5));
        parent.addView(b, lp);
    }

    private Button makeActionBtn(String text, int borderColor, int fillColor) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(makePanelBg(fillColor, borderColor, dp(10)));
        b.setPadding(dp(14), dp(6), dp(14), dp(6));
        return b;
    }

    private Button makeSmallBtn(String text, int borderColor) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(makePanelBg(COL_BG_CARD, borderColor, dp(8)));
        b.setPadding(dp(12), dp(4), dp(12), dp(4));
        return b;
    }

    private TextView makeText(String text, int sp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setGravity(Gravity.CENTER);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private GradientDrawable makePanelBg(int fillColor, int strokeColor, int radiusPx) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fillColor);
        gd.setCornerRadius(radiusPx);
        gd.setStroke(dp(1.6f), strokeColor);
        return gd;
    }

    private int dp(float val) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, val, getResources().getDisplayMetrics()));
    }
}
