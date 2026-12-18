package com.buddyapps.blackoutrescue;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RectF;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * 60 FPS SurfaceView running isometric tactical gameplay, AI, combat, physics, and touch controls.
 */
public class GameSurfaceView extends SurfaceView implements SurfaceHolder.Callback, Runnable {

    public interface GameListener {
        void onPauseRequested();
        void onMissionVictory(int levelNumber, int stars, int timeSec, int kills, int hpRemaining);
        void onMissionFailed(int levelNumber, String reason);
    }

    private final SettingsManager settings;
    private final SoundEngine sound;
    private final IsoRenderer renderer = new IsoRenderer();
    private final Random rng = new Random();
    private final Vibrator vibrator;
    private GameListener listener;

    private Thread loopThread;
    private volatile boolean running = false;
    private volatile boolean paused = false;
    private volatile boolean previewMode = false;

    private LevelData level;
    private float camX, camY;
    private float shakeTimer = 0f;
    private float timeSec = 0f;
    private float missionElapsed = 0f;

    // Player state
    private float playerX, playerY;
    private float playerAngle = 0f;
    private float playerWalk = 0f;
    private int playerHp = 100, playerMaxHp = 100;
    private int currentWeaponIdx = 0;
    private final int[] weaponMagAmmo = new int[LevelData.WEAPONS.length];
    private int reserveAmmo = 240;
    private boolean reloading = false;
    private float reloadTimer = 0f;
    private float fireCooldown = 0f;
    private float playerHitFlash = 0f;
    private float muzzleFlashTimer = 0f;
    private int flashCharges = 3;
    private int kills = 0;
    private boolean gameEnded = false;

    // Active projectiles & VFX
    private static class Bullet {
        float x, y, prevX, prevY, vx, vy, life;
        boolean fromPlayer;
        int damage;
        int tracerColor;
    }

    private final List<Bullet> bullets = new ArrayList<>();
    private final List<IsoRenderer.BulletVis> bulletVis = new ArrayList<>();
    private final List<IsoRenderer.ParticleVis> particles = new ArrayList<>();
    private final List<IsoRenderer.PopupText> popups = new ArrayList<>();

    // Touch controls state
    private int leftPointerId = -1;
    private float leftBaseX, leftBaseY, leftKnobX, leftKnobY;
    private float moveDirX, moveDirY;

    private int rightPointerId = -1;
    private float rightBaseX, rightBaseY, rightKnobX, rightKnobY;
    private boolean firing = false;

    private float tapTargetX, tapTargetY, tapTargetAlpha = 0f;
    private boolean hasTapTarget = false;

    private final RectF btnFireRect = new RectF();
    private final RectF btnReloadRect = new RectF();
    private final RectF btnFlashRect = new RectF();
    private final RectF btnWeaponRect = new RectF();
    private final RectF btnPauseRect = new RectF();
    private final RectF btnViewRect = new RectF();
    private final RectF btnZoomOutRect = new RectF();
    private final RectF btnZoomInRect = new RectF();

    private final ScaleGestureDetector scaleDetector;
    private float liveZoom = 1.0f;

    public GameSurfaceView(Context context, SettingsManager settings, SoundEngine sound) {
        super(context);
        this.settings = settings;
        this.sound = sound;
        this.liveZoom = settings.getCameraZoom();
        this.vibrator = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
        this.scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                float cur = settings.getCameraZoom();
                float next = Math.max(0.55f, Math.min(2.20f, cur * detector.getScaleFactor()));
                settings.setCameraZoomPercent(Math.round(next * 100f));
                return true;
            }
        });
        getHolder().addCallback(this);
        setFocusable(true);
    }

    public void setListener(GameListener listener) {
        this.listener = listener;
    }

    public void startPreview(int levelNum) {
        previewMode = true;
        paused = false;
        loadLevelInternal(levelNum);
    }

    public void startMission(int levelNum) {
        previewMode = false;
        paused = false;
        loadLevelInternal(levelNum);
    }

    public void setPaused(boolean p) {
        this.paused = p;
    }

    public boolean isPaused() {
        return paused;
    }

    public int getCurrentLevelNumber() {
        return level != null ? level.levelNumber : 1;
    }

    private synchronized void loadLevelInternal(int levelNum) {
        level = MapGenerator.generate(levelNum);
        playerX = level.playerSpawnX;
        playerY = level.playerSpawnY;
        camX = playerX;
        camY = playerY;
        playerAngle = (float) Math.atan2(level.height * 0.5f - playerY, level.width * 0.5f - playerX);
        playerHp = 100;
        playerMaxHp = 100;
        currentWeaponIdx = 0;
        for (int i = 0; i < LevelData.WEAPONS.length; i++) {
            weaponMagAmmo[i] = LevelData.WEAPONS[i].magSize;
        }
        reserveAmmo = 240;
        reloading = false;
        reloadTimer = 0f;
        fireCooldown = 0f;
        playerHitFlash = 0f;
        muzzleFlashTimer = 0f;
        flashCharges = 3;
        liveZoom = settings.getCameraZoom();
        kills = 0;
        missionElapsed = 0f;
        gameEnded = false;
        hasTapTarget = false;
        tapTargetAlpha = 0f;
        bullets.clear();
        bulletVis.clear();
        particles.clear();
        popups.clear();
        leftPointerId = -1;
        rightPointerId = -1;
        firing = false;
        moveDirX = 0f;
        moveDirY = 0f;
        if (!previewMode) {
            updateVisibilityLight(1.0f);
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        running = true;
        loopThread = new Thread(this, "GameLoop");
        loopThread.start();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        layoutHudButtons(width, height);
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        running = false;
        if (loopThread != null) {
            try {
                loopThread.join(600);
            } catch (InterruptedException ignored) {
            }
            loopThread = null;
        }
    }

    private void layoutHudButtons(int w, int h) {
        float btnSize = Math.max(82f, Math.min(w, h) * 0.16f);
        float smallBtn = btnSize * 0.66f;
        float rightMargin = 26f;
        float bottomY = h - Math.max(48f, h * 0.085f) - 28f;

        btnFireRect.set(w - btnSize - rightMargin, bottomY - btnSize, w - rightMargin, bottomY);
        btnReloadRect.set(btnFireRect.left - smallBtn - 18f, bottomY - smallBtn,
                btnFireRect.left - 18f, bottomY);
        btnFlashRect.set(w - smallBtn - rightMargin - 8f, btnFireRect.top - smallBtn - 16f,
                w - rightMargin - 8f, btnFireRect.top - 16f);
        btnWeaponRect.set(btnReloadRect.left - smallBtn - 14f, bottomY - smallBtn,
                btnReloadRect.left - 14f, bottomY);
        btnPauseRect.set(w - 76f, 16f, w - 18f, 70f);
        btnViewRect.set(20f, 44f, 194f, 80f);
        btnZoomOutRect.set(20f, 86f, 66f, 120f);
        btnZoomInRect.set(148f, 86f, 194f, 120f);
    }

    @Override
    public void run() {
        long lastNs = System.nanoTime();
        while (running) {
            long now = System.nanoTime();
            float dt = (now - lastNs) / 1_000_000_000f;
            lastNs = now;
            if (dt > 0.05f) dt = 0.05f;

            synchronized (this) {
                if (level != null) {
                    if (previewMode) {
                        timeSec += dt;
                        camX = level.width * 0.5f + (float) Math.cos(timeSec * 0.25f) * 2.5f;
                        camY = level.height * 0.5f + (float) Math.sin(timeSec * 0.20f) * 2.5f;
                    } else if (!paused && !gameEnded) {
                        updateGame(dt);
                    }
                }
            }

            Canvas c = null;
            try {
                c = getHolder().lockCanvas();
                if (c != null) {
                    synchronized (this) {
                        drawFrame(c);
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                if (c != null) {
                    try {
                        getHolder().unlockCanvasAndPost(c);
                    } catch (Throwable ignored) {
                    }
                }
            }

            // Cap ~60fps
            long frameMs = (System.nanoTime() - now) / 1_000_000L;
            if (frameMs < 16L) {
                try {
                    Thread.sleep(16L - frameMs);
                } catch (InterruptedException ignored) {
                }
            }
        }
    }

    private void drawFrame(Canvas c) {
        if (level == null) {
            c.drawColor(Color.rgb(12, 20, 30));
            return;
        }
        int w = c.getWidth();
        int h = c.getHeight();
        if (btnFireRect.isEmpty()) layoutHudButtons(w, h);

        float sx = 0f, sy = 0f;
        if (shakeTimer > 0) {
            sx = (rng.nextFloat() - 0.5f) * 0.14f;
            sy = (rng.nextFloat() - 0.5f) * 0.14f;
        }

        bulletVis.clear();
        for (int i = 0; i < bullets.size(); i++) {
            Bullet b = bullets.get(i);
            bulletVis.add(new IsoRenderer.BulletVis(b.x, b.y, b.prevX, b.prevY, b.fromPlayer, b.tracerColor));
        }

        boolean fogActive = !previewMode && settings.isFogOfWarEnabled();
        int viewType = settings.getViewType();
        LevelData.WeaponSpec wSpec = LevelData.WEAPONS[currentWeaponIdx];

        renderer.renderWorld(
                c, w, h, level,
                camX + sx, camY + sy,
                liveZoom,
                viewType,
                settings.getGraphicsQuality(),
                fogActive,
                timeSec,
                playerX, playerY, playerAngle, currentWeaponIdx, playerWalk, playerHitFlash, muzzleFlashTimer,
                bulletVis, particles, popups,
                tapTargetX, tapTargetY, tapTargetAlpha
        );

        if (previewMode) {
            c.drawColor(Color.argb(125, 6, 12, 20));
            return;
        }

        int saved = 0;
        for (LevelData.Hostage host : level.hostages) {
            if (host.saved) saved++;
        }
        int aliveEnemies = 0;
        for (LevelData.Enemy e : level.enemies) {
            if (e.alive) aliveEnemies++;
        }

        renderer.renderHud(
                c, w, h, level,
                playerHp, playerMaxHp, weaponMagAmmo[currentWeaponIdx], reserveAmmo,
                reloading, Math.min(1f, reloadTimer / wSpec.reloadDuration),
                flashCharges, wSpec, saved, level.hostages.size(), aliveEnemies, missionElapsed,
                playerX, playerY, settings.isShowMinimap(), fogActive,
                viewType, liveZoom, settings.getControlMode(),
                leftPointerId != -1, leftBaseX, leftBaseY, leftKnobX, leftKnobY,
                rightPointerId != -1, rightBaseX, rightBaseY, rightKnobX, rightKnobY,
                btnFireRect, btnReloadRect, btnFlashRect, btnWeaponRect, btnPauseRect,
                btnViewRect, btnZoomOutRect, btnZoomInRect
        );
    }

    private void updateGame(float dt) {
        timeSec += dt;
        missionElapsed += dt;
        if (shakeTimer > 0) shakeTimer = Math.max(0f, shakeTimer - dt);
        if (playerHitFlash > 0) playerHitFlash = Math.max(0f, playerHitFlash - dt);
        if (muzzleFlashTimer > 0) muzzleFlashTimer = Math.max(0f, muzzleFlashTimer - dt);
        if (fireCooldown > 0) fireCooldown = Math.max(0f, fireCooldown - dt);
        if (tapTargetAlpha > 0) tapTargetAlpha = Math.max(0f, tapTargetAlpha - dt * 0.7f);

        // Reload timer
        if (reloading) {
            LevelData.WeaponSpec wSpec = LevelData.WEAPONS[currentWeaponIdx];
            reloadTimer += dt;
            if (reloadTimer >= wSpec.reloadDuration) {
                int need = wSpec.magSize - weaponMagAmmo[currentWeaponIdx];
                int take = Math.min(need, reserveAmmo);
                weaponMagAmmo[currentWeaponIdx] += take;
                reserveAmmo -= take;
                reloading = false;
                reloadTimer = 0f;
            }
        }

        // Player Movement
        float vx = 0f, vy = 0f;
        int ctrlMode = settings.getControlMode();
        if (ctrlMode == SettingsManager.CTRL_TAP_MOVE) {
            if (hasTapTarget) {
                float dx = tapTargetX - playerX;
                float dy = tapTargetY - playerY;
                float dist = (float) Math.hypot(dx, dy);
                if (dist < 0.18f) {
                    hasTapTarget = false;
                } else {
                    vx = dx / dist;
                    vy = dy / dist;
                }
            }
        } else {
            vx = moveDirX;
            vy = moveDirY;
        }

        float moveMag = (float) Math.hypot(vx, vy);
        if (moveMag > 0.05f) {
            float speed = 3.85f;
            float nx = playerX + (vx / moveMag) * speed * Math.min(1f, moveMag) * dt;
            float ny = playerY + (vy / moveMag) * speed * Math.min(1f, moveMag) * dt;
            if (canStand(nx, playerY, 0.27f)) playerX = nx;
            if (canStand(playerX, ny, 0.27f)) playerY = ny;
            playerWalk += dt * 14f;
            if (!firing && rightPointerId == -1) {
                playerAngle = (float) Math.atan2(vy, vx);
            }
        }

        // Smooth camera follow & 3D zoom interpolation
        camX += (playerX - camX) * Math.min(1f, dt * 8f);
        camY += (playerY - camY) * Math.min(1f, dt * 8f);
        liveZoom += (settings.getCameraZoom() - liveZoom) * Math.min(1f, dt * 12f);

        // Update Blackout Fog-of-War & light reveal around soldier
        if (settings.isFogOfWarEnabled()) {
            updateVisibilityLight(dt);
        }

        // Player Firing / Auto-Aim
        if (firing) {
            if (ctrlMode != SettingsManager.CTRL_TWIN_MANUAL) {
                LevelData.Enemy target = findNearestVisibleEnemy(playerX, playerY, 9.5f);
                if (target != null) {
                    playerAngle = (float) Math.atan2(target.y - playerY, target.x - playerX);
                }
            }
            if (!reloading && fireCooldown <= 0f) {
                if (weaponMagAmmo[currentWeaponIdx] > 0) {
                    firePlayerBullet();
                } else if (settings.isAutoReload() && reserveAmmo > 0) {
                    startReload();
                }
            }
        }

        // Pickups check
        for (LevelData.Pickup pk : level.pickups) {
            if (pk.collected) continue;
            if (Math.hypot(pk.x - playerX, pk.y - playerY) < 0.85f) {
                pk.collected = true;
                sound.playRescue();
                if (pk.type == LevelData.Pickup.TYPE_AMMO) {
                    reserveAmmo += 45;
                    popups.add(new IsoRenderer.PopupText(pk.x, pk.y, 1.0f, "+45 AMMO", Color.rgb(255, 215, 70)));
                } else if (pk.type == LevelData.Pickup.TYPE_MEDKIT) {
                    int heal = Math.min(playerMaxHp - playerHp, 40);
                    playerHp += heal;
                    popups.add(new IsoRenderer.PopupText(pk.x, pk.y, 1.0f, "+" + heal + " HP", Color.rgb(80, 255, 145)));
                } else {
                    flashCharges++;
                    popups.add(new IsoRenderer.PopupText(pk.x, pk.y, 1.0f, "+1 FLASH", Color.rgb(80, 225, 255)));
                }
            }
        }

        // Hostage freeing & following & extraction
        int freedIdx = 0;
        int savedTotal = 0;
        for (LevelData.Hostage host : level.hostages) {
            if (host.saved) {
                savedTotal++;
                continue;
            }
            if (!host.freed) {
                if (Math.hypot(host.x - playerX, host.y - playerY) < 1.25f) {
                    host.freed = true;
                    sound.playRescue();
                    vibrate(35);
                    popups.add(new IsoRenderer.PopupText(host.x, host.y, 1.2f, "HOSTAGE FREED!", Color.rgb(80, 255, 145)));
                }
            } else {
                // Follow slightly behind player (with spacing per hostage)
                float followDist = 0.78f + freedIdx * 0.45f;
                freedIdx++;
                float dx = playerX - host.x;
                float dy = playerY - host.y;
                float d = (float) Math.hypot(dx, dy);
                if (d > followDist) {
                    float hSpd = 3.55f;
                    float nx = host.x + (dx / d) * hSpd * dt;
                    float ny = host.y + (dy / d) * hSpd * dt;
                    if (canStand(nx, host.y, 0.20f)) host.x = nx;
                    if (canStand(host.x, ny, 0.20f)) host.y = ny;
                }
                // Check extraction at Rescue Point
                if (Math.hypot(host.x - level.rescueX, host.y - level.rescueY) < 1.5f
                        || Math.hypot(playerX - level.rescueX, playerY - level.rescueY) < 1.45f && d < 2.6f) {
                    host.saved = true;
                    savedTotal++;
                    sound.playRescue();
                    vibrate(45);
                    popups.add(new IsoRenderer.PopupText(level.rescueX, level.rescueY, 1.3f, "EXTRACTED!", Color.rgb(65, 255, 165)));
                }
            }
        }

        if (savedTotal == level.hostages.size() && !gameEnded) {
            gameEnded = true;
            sound.playVictory();
            int stars = 1;
            if (playerHp >= 55) stars++;
            if (missionElapsed <= 300f + level.hostages.size() * 25f) stars++;
            final int fStars = stars;
            final int fTime = Math.max(1, (int) missionElapsed);
            post(() -> {
                if (listener != null) listener.onMissionVictory(level.levelNumber, fStars, fTime, kills, playerHp);
            });
            return;
        }

        // Update Enemies AI
        updateEnemies(dt);

        // Update Bullets
        updateBullets(dt);

        // Update Particles & Popups
        Iterator<IsoRenderer.ParticleVis> pit = particles.iterator();
        while (pit.hasNext()) {
            IsoRenderer.ParticleVis p = pit.next();
            p.x += p.vx * dt;
            p.y += p.vy * dt;
            p.z = Math.max(0f, p.z + p.vz * dt);
            p.vz -= 2.4f * dt;
            p.life -= dt;
            if (p.life <= 0f) pit.remove();
        }
        Iterator<IsoRenderer.PopupText> tit = popups.iterator();
        while (tit.hasNext()) {
            IsoRenderer.PopupText pt = tit.next();
            pt.z += dt * 0.7f;
            pt.life -= dt;
            if (pt.life <= 0f) tit.remove();
        }
    }

    private void updateEnemies(float dt) {
        for (LevelData.Enemy e : level.enemies) {
            if (!e.alive) continue;
            if (e.hitFlash > 0) e.hitFlash = Math.max(0f, e.hitFlash - dt);
            if (e.fireCooldown > 0) e.fireCooldown = Math.max(0f, e.fireCooldown - dt);

            if (e.stunnedTimer > 0) {
                e.stunnedTimer = Math.max(0f, e.stunnedTimer - dt);
                continue;
            }

            float dx = playerX - e.x;
            float dy = playerY - e.y;
            float dist = (float) Math.hypot(dx, dy);
            boolean canSee = false;
            if (dist <= e.sightRange && hasLineOfSight(e.x, e.y, playerX, playerY)) {
                float angleToPlayer = (float) Math.atan2(dy, dx);
                float diff = Math.abs(normalizeAngle(angleToPlayer - e.angle));
                if (diff < 1.15f || e.alertTimer > 0 || dist < 2.2f) {
                    canSee = true;
                }
            }

            if (canSee) {
                e.alertTimer = 4.5f;
                e.angle = (float) Math.atan2(dy, dx);
                if (dist > 3.2f) {
                    float nx = e.x + (dx / dist) * e.speed * dt;
                    float ny = e.y + (dy / dist) * e.speed * dt;
                    if (canStand(nx, e.y, 0.25f)) e.x = nx;
                    if (canStand(e.x, ny, 0.25f)) e.y = ny;
                    e.walkAnim += dt * 10f;
                }
                if (e.fireCooldown <= 0f) {
                    fireEnemyBullet(e);
                    e.fireCooldown = e.type == LevelData.Enemy.TYPE_HEAVY ? 0.55f : 0.88f;
                }
            } else {
                if (e.alertTimer > 0) e.alertTimer = Math.max(0f, e.alertTimer - dt);
                // Patrol route
                float tx = e.goingToPatrol ? e.patrolX : e.homeX;
                float ty = e.goingToPatrol ? e.patrolY : e.homeY;
                float pdx = tx - e.x;
                float pdy = ty - e.y;
                float pd = (float) Math.hypot(pdx, pdy);
                if (pd < 0.25f) {
                    e.goingToPatrol = !e.goingToPatrol;
                } else {
                    e.angle = (float) Math.atan2(pdy, pdx);
                    float nx = e.x + (pdx / pd) * (e.speed * 0.65f) * dt;
                    float ny = e.y + (pdy / pd) * (e.speed * 0.65f) * dt;
                    if (canStand(nx, e.y, 0.25f)) e.x = nx;
                    if (canStand(e.x, ny, 0.25f)) e.y = ny;
                    e.walkAnim += dt * 7f;
                }
            }
        }
    }

    private void firePlayerBullet() {
        LevelData.WeaponSpec w = LevelData.WEAPONS[currentWeaponIdx];
        weaponMagAmmo[currentWeaponIdx]--;
        fireCooldown = w.fireCooldown;
        muzzleFlashTimer = w.id == 1 ? 0.09f : 0.06f;
        sound.playShoot();

        for (int p = 0; p < w.pellets; p++) {
            float spread = (rng.nextFloat() - 0.5f) * w.spread;
            float a = playerAngle + spread;
            Bullet b = new Bullet();
            b.x = playerX + (float) Math.cos(a) * 0.48f;
            b.y = playerY + (float) Math.sin(a) * 0.48f;
            b.prevX = b.x;
            b.prevY = b.y;
            b.vx = (float) Math.cos(a) * w.bulletSpeed;
            b.vy = (float) Math.sin(a) * w.bulletSpeed;
            b.life = w.id == 3 ? 1.15f : (w.id == 1 ? 0.42f : 0.90f);
            b.fromPlayer = true;
            b.damage = w.damage;
            b.tracerColor = w.tracerColor;
            bullets.add(b);
        }

        float alertRange = w.id == 2 ? 4.5f : (w.id == 3 ? 7.5f : 5.8f);
        for (LevelData.Enemy e : level.enemies) {
            if (e.alive && Math.hypot(e.x - playerX, e.y - playerY) < alertRange) {
                e.alertTimer = Math.max(e.alertTimer, 3.5f);
            }
        }

        if (weaponMagAmmo[currentWeaponIdx] == 0 && settings.isAutoReload() && reserveAmmo > 0) {
            startReload();
        }
    }

    private void fireEnemyBullet(LevelData.Enemy e) {
        sound.playEnemyShoot();
        float spread = (rng.nextFloat() - 0.5f) * 0.18f;
        float a = e.angle + spread;
        Bullet b = new Bullet();
        b.x = e.x + (float) Math.cos(a) * 0.45f;
        b.y = e.y + (float) Math.sin(a) * 0.45f;
        b.prevX = b.x;
        b.prevY = b.y;
        b.vx = (float) Math.cos(a) * 12.0f;
        b.vy = (float) Math.sin(a) * 12.0f;
        b.life = 1.0f;
        b.fromPlayer = false;
        b.damage = e.damage;
        b.tracerColor = 0xFFFF4B37;
        bullets.add(b);
    }

    private void updateBullets(float dt) {
        Iterator<Bullet> it = bullets.iterator();
        while (it.hasNext()) {
            Bullet b = it.next();
            b.prevX = b.x;
            b.prevY = b.y;
            b.x += b.vx * dt;
            b.y += b.vy * dt;
            b.life -= dt;

            if (b.life <= 0f) {
                it.remove();
                continue;
            }

            int tx = (int) b.x;
            int ty = (int) b.y;
            if (level.blocksBullets(tx, ty)) {
                spawnSparks(b.x, b.y, 0.5f, 5, Color.rgb(255, 200, 90));
                if (tx >= 0 && ty >= 0 && tx < level.width && ty < level.height
                        && level.tiles[ty][tx] == LevelData.TILE_BARREL_RED) {
                    detonateBarrel(tx, ty);
                }
                it.remove();
                continue;
            }

            if (b.fromPlayer) {
                boolean hitEnemy = false;
                for (LevelData.Enemy e : level.enemies) {
                    if (!e.alive) continue;
                    if (Math.hypot(e.x - b.x, e.y - b.y) < 0.42f) {
                        e.hp -= b.damage;
                        e.hitFlash = 0.1f;
                        e.alertTimer = 5f;
                        sound.playHit();
                        spawnSparks(b.x, b.y, 0.5f, 6, Color.rgb(255, 85, 70));
                        popups.add(new IsoRenderer.PopupText(e.x, e.y, 1.05f, "-" + b.damage, Color.rgb(255, 110, 95)));
                        if (e.hp <= 0) {
                            e.alive = false;
                            kills++;
                            level.decals.add(new LevelData.GroundDecal(e.x, e.y, 0.28f, 1));
                            spawnSparks(e.x, e.y, 0.45f, 12, Color.rgb(255, 160, 60));
                            if (rng.nextInt(100) < 50) {
                                int dropType = rng.nextInt(100) < 58 ? LevelData.Pickup.TYPE_AMMO : LevelData.Pickup.TYPE_MEDKIT;
                                level.pickups.add(new LevelData.Pickup(dropType, e.x, e.y));
                            }
                        }
                        hitEnemy = true;
                        break;
                    }
                }
                if (hitEnemy) {
                    it.remove();
                }
            } else {
                if (Math.hypot(playerX - b.x, playerY - b.y) < 0.36f) {
                    playerHp = Math.max(0, playerHp - b.damage);
                    playerHitFlash = 0.12f;
                    shakeTimer = 0.14f;
                    vibrate(30);
                    sound.playHit();
                    spawnSparks(playerX, playerY, 0.5f, 5, Color.rgb(255, 70, 70));
                    it.remove();
                    if (playerHp <= 0 && !gameEnded) {
                        gameEnded = true;
                        sound.playDefeat();
                        post(() -> {
                            if (listener != null) listener.onMissionFailed(level.levelNumber, "OPERATIVE DOWN");
                        });
                        return;
                    }
                }
            }
        }
    }

    private void detonateBarrel(int tx, int ty) {
        level.tiles[ty][tx] = LevelData.TILE_FLOOR;
        float bx = tx + 0.5f, by = ty + 0.5f;
        level.decals.add(new LevelData.GroundDecal(bx, by, 0.95f, 0));
        sound.playExplosion();
        vibrate(80);
        shakeTimer = 0.32f;
        spawnSparks(bx, by, 0.5f, 24, Color.rgb(255, 130, 35));
        popups.add(new IsoRenderer.PopupText(bx, by, 1.2f, "BOOM!", Color.rgb(255, 165, 45)));
        for (LevelData.Enemy e : level.enemies) {
            if (!e.alive) continue;
            if (Math.hypot(e.x - bx, e.y - by) <= 2.8f) {
                e.hp -= 85;
                e.hitFlash = 0.18f;
                e.alertTimer = 5f;
                if (e.hp <= 0) {
                    e.alive = false;
                    kills++;
                }
            }
        }
    }

    private void startReload() {
        LevelData.WeaponSpec w = LevelData.WEAPONS[currentWeaponIdx];
        if (reloading || weaponMagAmmo[currentWeaponIdx] >= w.magSize || reserveAmmo <= 0) return;
        reloading = true;
        reloadTimer = 0f;
        sound.playReload();
    }

    private void switchWeapon() {
        currentWeaponIdx = (currentWeaponIdx + 1) % LevelData.WEAPONS.length;
        reloading = false;
        reloadTimer = 0f;
        fireCooldown = 0.12f;
        sound.playReload();
        LevelData.WeaponSpec w = LevelData.WEAPONS[currentWeaponIdx];
        popups.add(new IsoRenderer.PopupText(playerX, playerY, 1.35f, w.fullName, Color.rgb(80, 245, 170)));
    }

    private void triggerFlashbang() {
        if (flashCharges <= 0 || gameEnded || paused) return;
        flashCharges--;
        sound.playFlashbang();
        vibrate(45);
        spawnSparks(playerX, playerY, 0.6f, 22, Color.rgb(120, 240, 255));
        popups.add(new IsoRenderer.PopupText(playerX, playerY, 1.3f, "FLASHBANG!", Color.rgb(110, 240, 255)));
        for (LevelData.Enemy e : level.enemies) {
            if (e.alive && Math.hypot(e.x - playerX, e.y - playerY) <= 5.2f) {
                e.stunnedTimer = 4.2f;
            }
        }
    }

    private void spawnSparks(float x, float y, float z, int count, int color) {
        if (settings.getGraphicsQuality() == SettingsManager.GRAPHICS_LOW) count = Math.max(2, count / 3);
        for (int i = 0; i < count; i++) {
            float a = rng.nextFloat() * 6.283f;
            float spd = 1.2f + rng.nextFloat() * 3.0f;
            particles.add(new IsoRenderer.ParticleVis(
                    x, y, z,
                    (float) Math.cos(a) * spd, (float) Math.sin(a) * spd, 1.2f + rng.nextFloat() * 2.0f,
                    0.28f + rng.nextFloat() * 0.25f, 5f + rng.nextFloat() * 5f, color));
        }
    }

    private LevelData.Enemy findNearestVisibleEnemy(float x, float y, float maxDist) {
        LevelData.Enemy best = null;
        float bestD = maxDist;
        for (LevelData.Enemy e : level.enemies) {
            if (!e.alive) continue;
            float d = (float) Math.hypot(e.x - x, e.y - y);
            if (d < bestD && hasLineOfSight(x, y, e.x, e.y)) {
                bestD = d;
                best = e;
            }
        }
        return best;
    }

    private boolean hasLineOfSight(float x1, float y1, float x2, float y2) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float dist = (float) Math.hypot(dx, dy);
        int steps = Math.max(1, (int) (dist / 0.22f));
        for (int i = 1; i < steps; i++) {
            float t = (float) i / steps;
            int tx = (int) (x1 + dx * t);
            int ty = (int) (y1 + dy * t);
            if (level.blocksBullets(tx, ty)) return false;
        }
        return true;
    }

    private void updateVisibilityLight(float dt) {
        if (level == null) return;
        int w = level.width, h = level.height;
        float decay = Math.min(1f, dt * 4.5f);

        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                float target = level.explored[y][x] ? 0.28f : 0.0f;
                level.tileLight[y][x] += (target - level.tileLight[y][x]) * decay;
            }
        }

        // Keep Rescue Point gently lit as extraction beacon
        int rx = (int) level.rescueX;
        int ry = (int) level.rescueY;
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                int nx = rx + dx, ny = ry + dy;
                if (nx >= 0 && ny >= 0 && nx < w && ny < h) {
                    level.explored[ny][nx] = true;
                    level.tileLight[ny][nx] = Math.max(level.tileLight[ny][nx], 0.65f);
                }
            }
        }

        // Raycast 90 rays (every 4 degrees) around the soldier for crisp light reveal ("jahan pahunchega wahan roshni")
        float maxDist = 5.6f;
        for (int i = 0; i < 90; i++) {
            double ang = (i * 4.0) * Math.PI / 180.0;
            float cosA = (float) Math.cos(ang);
            float sinA = (float) Math.sin(ang);
            for (float d = 0f; d <= maxDist; d += 0.24f) {
                int tx = (int) (playerX + cosA * d);
                int ty = (int) (playerY + sinA * d);
                if (tx < 0 || ty < 0 || tx >= w || ty >= h) break;
                float falloff = Math.max(0.45f, 1.0f - (d / 6.2f) * 0.52f);
                level.explored[ty][tx] = true;
                if (falloff > level.tileLight[ty][tx]) {
                    level.tileLight[ty][tx] = falloff;
                }
                if (level.blocksBullets(tx, ty)) {
                    break;
                }
            }
        }
    }

    private boolean canStand(float wx, float wy, float r) {
        return level.isWalkable((int) (wx - r), (int) (wy - r))
                && level.isWalkable((int) (wx + r), (int) (wy - r))
                && level.isWalkable((int) (wx - r), (int) (wy + r))
                && level.isWalkable((int) (wx + r), (int) (wy + r));
    }

    private static float normalizeAngle(float a) {
        while (a > Math.PI) a -= Math.PI * 2;
        while (a < -Math.PI) a += Math.PI * 2;
        return a;
    }

    private void vibrate(long ms) {
        if (!settings.isHapticsEnabled() || vibrator == null || !vibrator.hasVibrator()) return;
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                vibrator.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                vibrator.vibrate(ms);
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (previewMode || paused || gameEnded || level == null) return super.onTouchEvent(event);

        scaleDetector.onTouchEvent(event);
        if (scaleDetector.isInProgress()) {
            return true;
        }

        int action = event.getActionMasked();
        int idx = event.getActionIndex();
        int pid = event.getPointerId(idx);
        float px = event.getX(idx);
        float py = event.getY(idx);
        int w = getWidth();
        int h = getHeight();
        int ctrlMode = settings.getControlMode();

        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                if (btnPauseRect.contains(px, py)) {
                    sound.playClick();
                    if (listener != null) listener.onPauseRequested();
                    return true;
                }
                if (btnViewRect.contains(px, py)) {
                    sound.playClick();
                    int nextView = settings.cycleViewType();
                    popups.add(new IsoRenderer.PopupText(playerX, playerY, 1.35f,
                            "VIEW: " + SettingsManager.getViewTypeName(nextView), Color.rgb(255, 215, 110)));
                    return true;
                }
                if (btnZoomOutRect.contains(px, py)) {
                    sound.playClick();
                    settings.setCameraZoomPercent(settings.getCameraZoomPercent() - 20);
                    return true;
                }
                if (btnZoomInRect.contains(px, py)) {
                    sound.playClick();
                    settings.setCameraZoomPercent(settings.getCameraZoomPercent() + 20);
                    return true;
                }
                if (btnReloadRect.contains(px, py)) {
                    startReload();
                    return true;
                }
                if (btnWeaponRect.contains(px, py)) {
                    switchWeapon();
                    return true;
                }
                if (btnFlashRect.contains(px, py)) {
                    triggerFlashbang();
                    return true;
                }
                if (ctrlMode != SettingsManager.CTRL_TWIN_MANUAL && btnFireRect.contains(px, py)) {
                    rightPointerId = pid;
                    firing = true;
                    return true;
                }
                if (ctrlMode == SettingsManager.CTRL_TAP_MOVE) {
                    float[] world = renderer.screenToWorld(px, py, camX, camY, w, h, settings.getCameraZoom(), settings.getViewType());
                    tapTargetX = world[0];
                    tapTargetY = world[1];
                    hasTapTarget = true;
                    tapTargetAlpha = 1.0f;
                    return true;
                }
                if (px < w * 0.48f && leftPointerId == -1) {
                    leftPointerId = pid;
                    leftBaseX = px;
                    leftBaseY = py;
                    leftKnobX = px;
                    leftKnobY = py;
                } else if (ctrlMode == SettingsManager.CTRL_TWIN_MANUAL && px >= w * 0.48f && rightPointerId == -1) {
                    rightPointerId = pid;
                    rightBaseX = px;
                    rightBaseY = py;
                    rightKnobX = px;
                    rightKnobY = py;
                    firing = true;
                }
                break;
            }
            case MotionEvent.ACTION_MOVE: {
                float maxR = Math.min(w, h) * 0.11f;
                for (int i = 0; i < event.getPointerCount(); i++) {
                    int id = event.getPointerId(i);
                    float x = event.getX(i);
                    float y = event.getY(i);
                    if (id == leftPointerId) {
                        float dx = x - leftBaseX;
                        float dy = y - leftBaseY;
                        float d = (float) Math.hypot(dx, dy);
                        if (d > maxR) {
                            dx = dx / d * maxR;
                            dy = dy / d * maxR;
                        }
                        leftKnobX = leftBaseX + dx;
                        leftKnobY = leftBaseY + dy;
                        // Map screen joystick (dx, dy) using active camera view matrix
                        float[] wv = renderer.screenVecToWorldVec(dx, dy);
                        float wx = wv[0];
                        float wy = wv[1];
                        float wm = (float) Math.hypot(wx, wy);
                        if (wm > 0.01f) {
                            float mag = Math.min(1f, d / maxR);
                            moveDirX = (wx / wm) * mag;
                            moveDirY = (wy / wm) * mag;
                        } else {
                            moveDirX = 0f;
                            moveDirY = 0f;
                        }
                    } else if (id == rightPointerId && ctrlMode == SettingsManager.CTRL_TWIN_MANUAL) {
                        float dx = x - rightBaseX;
                        float dy = y - rightBaseY;
                        float d = (float) Math.hypot(dx, dy);
                        if (d > maxR) {
                            dx = dx / d * maxR;
                            dy = dy / d * maxR;
                        }
                        rightKnobX = rightBaseX + dx;
                        rightKnobY = rightBaseY + dy;
                        if (d > maxR * 0.18f) {
                            float[] wv = renderer.screenVecToWorldVec(dx, dy);
                            playerAngle = (float) Math.atan2(wv[1], wv[0]);
                            firing = true;
                        }
                    }
                }
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (pid == leftPointerId) {
                    leftPointerId = -1;
                    moveDirX = 0f;
                    moveDirY = 0f;
                }
                if (pid == rightPointerId) {
                    rightPointerId = -1;
                    firing = false;
                }
                break;
            }
        }
        return true;
    }
}
