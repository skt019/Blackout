package com.buddyapps.blackoutrescue;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Multi-View 2.5D Voxel Renderer supporting 4 Camera Views (ISO 3D, TOP-DOWN, ACTION 3D, NVG STEALTH),
 * Blackout Fog-of-War dynamic lighting, watchtower spotlights, voxel characters, and cyan sci-fi HUD.
 */
public class IsoRenderer {
    public static class BulletVis {
        public float x, y, prevX, prevY;
        public boolean fromPlayer;
        public int tracerColor;
        public BulletVis(float x, float y, float prevX, float prevY, boolean fromPlayer, int tracerColor) {
            this.x = x; this.y = y; this.prevX = prevX; this.prevY = prevY;
            this.fromPlayer = fromPlayer; this.tracerColor = tracerColor;
        }
    }

    public static class ParticleVis {
        public float x, y, z, vx, vy, vz, life, maxLife, size;
        public int color;
        public ParticleVis(float x, float y, float z, float vx, float vy, float vz, float life, float size, int color) {
            this.x = x; this.y = y; this.z = z;
            this.vx = vx; this.vy = vy; this.vz = vz;
            this.life = life; this.maxLife = life; this.size = size; this.color = color;
        }
    }

    public static class PopupText {
        public float x, y, z, life;
        public String text;
        public int color;
        public PopupText(float x, float y, float z, String text, int color) {
            this.x = x; this.y = y; this.z = z; this.text = text; this.color = color; this.life = 1.1f;
        }
    }

    private static class RenderItem {
        float depth;
        int kind; // 0=tile, 1=player, 2=enemy, 3=hostage, 4=pickup
        int tx, ty;
        float light;
        Object ref;
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dashPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rectF = new RectF();

    private final List<RenderItem> drawList = new ArrayList<>(512);
    private final Comparator<RenderItem> depthCmp = (a, b) -> Float.compare(a.depth, b.depth);

    // Active projection matrix
    private float ax, bx, ay, by, zScale, unitPx;
    private float centerScreenX, centerScreenY, projCamX, projCamY;
    private int activeViewType = SettingsManager.VIEW_ISO_3D;

    public IsoRenderer() {
        strokePaint.setStyle(Paint.Style.STROKE);
        textPaint.setTextAlign(Paint.Align.CENTER);
        dashPaint.setStyle(Paint.Style.STROKE);
        dashPaint.setStrokeCap(Paint.Cap.ROUND);
    }

    public void configureProjection(int viewW, int viewH, float camX, float camY, float zoom, int viewType) {
        this.activeViewType = viewType;
        this.projCamX = camX;
        this.projCamY = camY;
        this.centerScreenX = viewW * 0.5f;
        this.centerScreenY = viewH * 0.52f;

        float u = Math.min(viewW, viewH) * 0.095f * zoom;
        if (viewType == SettingsManager.VIEW_TOP_DOWN) {
            unitPx = u * 0.90f;
            ax = unitPx;
            bx = 0f;
            ay = 0f;
            by = unitPx;
            zScale = unitPx * 0.16f;
        } else if (viewType == SettingsManager.VIEW_ACTION_3D) {
            unitPx = u * 1.18f;
            ax = unitPx * 0.7071f;
            bx = -unitPx * 0.7071f;
            ay = unitPx * 0.255f;
            by = unitPx * 0.255f;
            zScale = unitPx * 0.62f;
        } else if (viewType == SettingsManager.VIEW_NVG_ISO) {
            unitPx = u * 1.02f;
            float cosA = 0.8988f; // 26 deg
            float sinA = 0.4384f;
            float tilt = 0.56f;
            ax = unitPx * cosA;
            bx = -unitPx * sinA;
            ay = unitPx * sinA * tilt;
            by = unitPx * cosA * tilt;
            zScale = unitPx * 0.48f;
        } else {
            // VIEW_ISO_3D (classic 2:1 isometric)
            unitPx = u * 1.04f;
            ax = unitPx * 0.7071f;
            bx = -unitPx * 0.7071f;
            ay = unitPx * 0.3536f;
            by = unitPx * 0.3536f;
            zScale = unitPx * 0.45f;
        }
    }

    public float worldToScreenX(float wx, float wy) {
        return centerScreenX + (wx - projCamX) * ax + (wy - projCamY) * bx;
    }

    public float worldToScreenY(float wx, float wy, float wz) {
        return centerScreenY + (wx - projCamX) * ay + (wy - projCamY) * by - wz * zScale;
    }

    public float[] screenToWorld(float sx, float sy, float camX, float camY, int viewW, int viewH, float zoom, int viewType) {
        configureProjection(viewW, viewH, camX, camY, zoom, viewType);
        float dx = sx - centerScreenX;
        float dy = sy - centerScreenY;
        float det = ax * by - bx * ay;
        if (Math.abs(det) < 1e-4f) return new float[]{camX, camY};
        float wx = camX + (dx * by - bx * dy) / det;
        float wy = camY + (ax * dy - dx * ay) / det;
        return new float[]{wx, wy};
    }

    public float[] screenVecToWorldVec(float jx, float jy) {
        float det = ax * by - bx * ay;
        if (Math.abs(det) < 1e-4f) return new float[]{jx, jy};
        float wx = (jx * by - bx * jy) / det;
        float wy = (ax * jy - jx * ay) / det;
        return new float[]{wx, wy};
    }

    private float getTileLight(LevelData level, int tx, int ty, boolean fogActive) {
        if (!fogActive) return 1.0f;
        if (tx < 0 || ty < 0 || tx >= level.width || ty >= level.height) return 0f;
        float lt = level.tileLight[ty][tx];
        if (!level.explored[ty][tx] && lt <= 0.04f) return 0f;
        return Math.max(0.24f, Math.min(1.0f, lt));
    }

    private float getEntityLight(LevelData level, float wx, float wy, boolean fogActive) {
        if (!fogActive) return 1.0f;
        int tx = Math.max(0, Math.min(level.width - 1, (int) wx));
        int ty = Math.max(0, Math.min(level.height - 1, (int) wy));
        return level.tileLight[ty][tx];
    }

    public void renderWorld(
            Canvas c,
            int viewW,
            int viewH,
            LevelData level,
            float camX,
            float camY,
            float zoom,
            int viewType,
            int graphicsQuality,
            boolean fogActive,
            float timeSec,
            float playerX,
            float playerY,
            float playerAngle,
            int playerWeaponId,
            float playerWalk,
            float playerHitFlash,
            float muzzleFlashTimer,
            List<BulletVis> bullets,
            List<ParticleVis> particles,
            List<PopupText> popups,
            float tapTargetX,
            float tapTargetY,
            float tapTargetAlpha
    ) {
        configureProjection(viewW, viewH, camX, camY, zoom, viewType);
        boolean isNvg = (viewType == SettingsManager.VIEW_NVG_ISO);

        // Pitch black blackout void when fog is active
        c.drawColor(fogActive ? Color.rgb(4, 7, 12) : (isNvg ? Color.rgb(6, 18, 12) : level.bgColor));

        // 1. Floor tiles pass
        int w = level.width, h = level.height;
        for (int ty = 0; ty < h; ty++) {
            for (int tx = 0; tx < w; tx++) {
                float sx = worldToScreenX(tx + 0.5f, ty + 0.5f);
                float sy = worldToScreenY(tx + 0.5f, ty + 0.5f, 0);
                if (sx + unitPx * 2 < -80 || sx - unitPx * 2 > viewW + 80
                        || sy + unitPx * 2 < -80 || sy - unitPx * 2 > viewH + 140) {
                    continue;
                }

                float light = getTileLight(level, tx, ty, fogActive);
                if (light <= 0.01f) {
                    drawDiamond(c, tx, ty, 0, Color.rgb(5, 8, 14));
                    continue;
                }

                int t = level.tiles[ty][tx];
                int col;
                if (t == LevelData.TILE_OUTDOOR || t == LevelData.TILE_FENCE || t == LevelData.TILE_GATE || t == LevelData.TILE_WATCHTOWER) {
                    col = ((tx + ty) & 1) == 0 ? level.outdoorColor : darken(level.outdoorColor, 0.92f);
                } else {
                    col = ((tx + ty) & 1) == 0 ? level.floorColorA : level.floorColorB;
                }
                if (isNvg) col = nvgTint(col);
                col = darken(col, light);
                drawDiamond(c, tx, ty, 0, col);

                if (graphicsQuality >= SettingsManager.GRAPHICS_MEDIUM && light > 0.3f) {
                    strokePaint.setColor(Color.argb(42, 0, 0, 0));
                    strokePaint.setStrokeWidth(1.2f);
                    drawDiamondOutline(c, tx, ty, 0);
                    // Subtle ambient occlusion darkening when adjacent to a wall
                    if (graphicsQuality >= SettingsManager.GRAPHICS_HIGH
                            && ((ty > 0 && level.tiles[ty - 1][tx] == LevelData.TILE_WALL)
                            || (tx > 0 && level.tiles[ty][tx - 1] == LevelData.TILE_WALL))) {
                        drawDiamond(c, tx, ty, 0, Color.argb(48, 0, 0, 0));
                    }
                    // Faint concrete seam / wear grain
                    if ((tx * 7 + ty * 13) % 5 == 0) {
                        paint.setColor(Color.argb(24, 255, 255, 255));
                        c.drawCircle(sx, sy, unitPx * 0.05f, paint);
                    }
                }

                if (t == LevelData.TILE_BREACH) {
                    paint.setColor(Color.argb((int) (135 * light), 24, 26, 30));
                    drawProjectedRingFill(c, sx, sy, unitPx * 0.22f);
                }
            }
        }

        // 1b. Ground decals (blast scorch craters & dark combat marks)
        for (int i = 0; i < level.decals.size(); i++) {
            LevelData.GroundDecal dc = level.decals.get(i);
            float dl = getEntityLight(level, dc.x, dc.y, fogActive);
            if (dl <= 0.05f) continue;
            float dx = worldToScreenX(dc.x, dc.y);
            float dy = worldToScreenY(dc.x, dc.y, 0);
            if (dc.type == 0) {
                paint.setColor(Color.argb((int) (170 * dl), 16, 14, 14));
                drawProjectedRingFill(c, dx, dy, unitPx * dc.radius);
                paint.setColor(Color.argb((int) (110 * dl), 48, 32, 22));
                drawProjectedRingFill(c, dx, dy, unitPx * dc.radius * 0.55f);
            } else {
                paint.setColor(Color.argb((int) (130 * dl), 85, 16, 16));
                drawProjectedRingFill(c, dx, dy, unitPx * dc.radius);
            }
        }

        // 2. Green dashed extraction paths (drawn on explored tiles)
        drawExtractionPaths(c, level, timeSec, fogActive);

        // 3. Rescue Point glowing green reticle on ground
        drawRescuePointFloor(c, level.rescueX, level.rescueY, timeSec);

        // Tap-to-move target ring
        if (tapTargetAlpha > 0.02f) {
            float rx = worldToScreenX(tapTargetX, tapTargetY);
            float ry = worldToScreenY(tapTargetX, tapTargetY, 0);
            strokePaint.setColor(Color.argb((int) (210 * tapTargetAlpha), 53, 215, 255));
            strokePaint.setStrokeWidth(3f);
            drawProjectedRing(c, rx, ry, unitPx * 0.25f);
        }

        // 4. Enemy vision cones (only for currently illuminated/visible enemies!)
        if (graphicsQuality >= SettingsManager.GRAPHICS_MEDIUM) {
            for (LevelData.Enemy e : level.enemies) {
                if (!e.alive || e.stunnedTimer > 0) continue;
                float el = getEntityLight(level, e.x, e.y, fogActive);
                if (el < 0.38f) continue;
                drawVisionCone(c, e);
            }
        }

        // 5. Watchtower sweeping searchlight cones (High graphics, when tower explored or !fog)
        if (graphicsQuality >= SettingsManager.GRAPHICS_HIGH) {
            for (LevelData.Watchtower wt : level.watchtowers) {
                if (fogActive && getEntityLight(level, wt.x, wt.y, true) < 0.2f) continue;
                float sweep = wt.baseAngle + (float) Math.sin(timeSec * wt.sweepSpeed) * 0.65f;
                drawSpotlightCone(c, wt.x, wt.y, sweep, 6.5f);
            }
        }

        // 6. Depth-sorted 3D objects & characters pass
        drawList.clear();
        for (int ty = 0; ty < h; ty++) {
            for (int tx = 0; tx < w; tx++) {
                float light = getTileLight(level, tx, ty, fogActive);
                if (light <= 0.01f) continue; // Keep unexplored tiles in pure blackout!
                int t = level.tiles[ty][tx];
                if (t == LevelData.TILE_WALL || t == LevelData.TILE_BREACH || t == LevelData.TILE_FENCE
                        || t == LevelData.TILE_GATE || t == LevelData.TILE_CRATE || t == LevelData.TILE_SHELF
                        || t == LevelData.TILE_BARREL_BLUE || t == LevelData.TILE_BARREL_RED
                        || t == LevelData.TILE_WATCHTOWER || t == LevelData.TILE_DOORWAY) {
                    float sx = worldToScreenX(tx + 0.5f, ty + 0.5f);
                    float sy = worldToScreenY(tx + 0.5f, ty + 0.5f, 0);
                    if (sx + unitPx * 2 < -80 || sx - unitPx * 2 > viewW + 80
                            || sy + unitPx * 2 < -80 || sy - unitPx * 4 > viewH + 140) {
                        continue;
                    }
                    RenderItem item = new RenderItem();
                    item.kind = 0;
                    item.tx = tx;
                    item.ty = ty;
                    item.light = light;
                    item.depth = (tx + 0.5f) * ay + (ty + 0.5f) * by;
                    drawList.add(item);
                }
            }
        }

        for (LevelData.Pickup pk : level.pickups) {
            if (pk.collected) continue;
            float pl = getEntityLight(level, pk.x, pk.y, fogActive);
            if (fogActive && pl < 0.25f) continue;
            RenderItem item = new RenderItem();
            item.kind = 4;
            item.ref = pk;
            item.light = Math.max(0.35f, pl);
            item.depth = pk.x * ay + pk.y * by;
            drawList.add(item);
        }

        for (LevelData.Hostage host : level.hostages) {
            if (host.saved) continue;
            int hx = Math.max(0, Math.min(w - 1, (int) host.x));
            int hy = Math.max(0, Math.min(h - 1, (int) host.y));
            if (fogActive && !host.freed && !level.explored[hy][hx]) continue;
            RenderItem item = new RenderItem();
            item.kind = 3;
            item.ref = host;
            item.light = fogActive ? Math.max(0.45f, level.tileLight[hy][hx]) : 1.0f;
            item.depth = host.x * ay + host.y * by;
            drawList.add(item);
        }

        // HOSTILES: Completely hidden in darkness unless illuminated by the soldier's light!
        for (LevelData.Enemy e : level.enemies) {
            if (!e.alive) continue;
            float el = getEntityLight(level, e.x, e.y, fogActive);
            if (fogActive && el < 0.36f) continue;
            RenderItem item = new RenderItem();
            item.kind = 2;
            item.ref = e;
            item.light = Math.min(1.0f, el + 0.1f);
            item.depth = e.x * ay + e.y * by;
            drawList.add(item);
        }

        RenderItem pItem = new RenderItem();
        pItem.kind = 1;
        pItem.light = 1.0f;
        pItem.depth = playerX * ay + playerY * by;
        drawList.add(pItem);

        Collections.sort(drawList, depthCmp);

        for (int i = 0; i < drawList.size(); i++) {
            RenderItem it = drawList.get(i);
            switch (it.kind) {
                case 0:
                    drawTileObject(c, level, it.tx, it.ty, graphicsQuality, it.light, isNvg);
                    break;
                case 1:
                    drawSoldier(c, playerX, playerY, playerAngle, playerWalk, playerHitFlash > 0,
                            Color.rgb(54, 78, 52), Color.rgb(34, 46, 34), Color.rgb(53, 215, 255),
                            true, muzzleFlashTimer > 0, 1.0f, 1.0f, isNvg, playerWeaponId, -1);
                    break;
                case 2:
                    LevelData.Enemy e = (LevelData.Enemy) it.ref;
                    // Realistic dark/black tactical hostiles with role silhouettes
                    int bodyCol = e.type == LevelData.Enemy.TYPE_HEAVY ? Color.rgb(38, 40, 48)
                            : (e.type == LevelData.Enemy.TYPE_COMMANDER ? Color.rgb(52, 24, 28)
                            : (e.type == LevelData.Enemy.TYPE_SCOUT ? Color.rgb(34, 38, 44) : Color.rgb(26, 28, 34)));
                    int vestCol = e.type == LevelData.Enemy.TYPE_COMMANDER ? Color.rgb(30, 14, 18) : Color.rgb(16, 18, 22);
                    float scale = e.type == LevelData.Enemy.TYPE_HEAVY ? 1.18f
                            : (e.type == LevelData.Enemy.TYPE_COMMANDER ? 1.12f : 1.0f);
                    int eWep = e.type == LevelData.Enemy.TYPE_SCOUT ? 2
                            : (e.type == LevelData.Enemy.TYPE_HEAVY ? 1 : 0);
                    drawSoldier(c, e.x, e.y, e.angle, e.walkAnim, e.hitFlash > 0,
                            bodyCol, vestCol, Color.rgb(255, 55, 55), false, false, scale, it.light, isNvg, eWep, e.type);
                    drawEnemyOverlay(c, e);
                    break;
                case 3:
                    drawHostage(c, (LevelData.Hostage) it.ref, timeSec, it.light);
                    break;
                case 4:
                    drawPickup(c, (LevelData.Pickup) it.ref, timeSec, it.light);
                    break;
            }
        }

        // 7. Bullets & Tracers
        for (int i = 0; i < bullets.size(); i++) {
            BulletVis b = bullets.get(i);
            if (fogActive && getEntityLight(level, b.x, b.y, true) < 0.25f) continue;
            float sx1 = worldToScreenX(b.prevX, b.prevY);
            float sy1 = worldToScreenY(b.prevX, b.prevY, 0.52f);
            float sx2 = worldToScreenX(b.x, b.y);
            float sy2 = worldToScreenY(b.x, b.y, 0.52f);
            strokePaint.setStrokeCap(Paint.Cap.ROUND);
            strokePaint.setStrokeWidth(b.fromPlayer ? 5.2f : 4.5f);
            int tc = b.tracerColor;
            strokePaint.setColor(Color.argb(190, Color.red(tc), Color.green(tc), Color.blue(tc)));
            c.drawLine(sx1, sy1, sx2, sy2, strokePaint);
            strokePaint.setStrokeWidth(2f);
            strokePaint.setColor(Color.WHITE);
            c.drawLine(sx1, sy1, sx2, sy2, strokePaint);
        }

        // 8. Particles
        for (int i = 0; i < particles.size(); i++) {
            ParticleVis p = particles.get(i);
            float alpha = Math.max(0f, Math.min(1f, p.life / p.maxLife));
            float px = worldToScreenX(p.x, p.y);
            float py = worldToScreenY(p.x, p.y, p.z);
            int a = (int) (Color.alpha(p.color) * alpha);
            paint.setColor(Color.argb(a, Color.red(p.color), Color.green(p.color), Color.blue(p.color)));
            c.drawCircle(px, py, p.size * (unitPx / 76f) * (0.5f + 0.5f * alpha), paint);
        }

        // 9. Soldier Flashlight / Light Aura + Colored Tactical Lights (Medium/High)
        if (fogActive) {
            float px = worldToScreenX(playerX, playerY);
            float py = worldToScreenY(playerX, playerY, 0.45f);
            float rad = unitPx * 4.2f;
            int inner = isNvg ? Color.argb(45, 70, 255, 140) : Color.argb(48, 255, 235, 175);
            int outer = Color.argb(0, 0, 0, 0);
            paint.setShader(new RadialGradient(px, py, rad, inner, outer, Shader.TileMode.CLAMP));
            c.drawCircle(px, py, rad, paint);
            paint.setShader(null);
        }

        if (graphicsQuality >= SettingsManager.GRAPHICS_MEDIUM) {
            int maxLights = graphicsQuality == SettingsManager.GRAPHICS_HIGH ? level.lights.size() : Math.min(6, level.lights.size());
            for (int i = 0; i < maxLights; i++) {
                LevelData.TacticalLight lt = level.lights.get(i);
                if (fogActive && getEntityLight(level, lt.x, lt.y, true) < 0.25f) continue;
                float lx = worldToScreenX(lt.x, lt.y);
                float ly = worldToScreenY(lt.x, lt.y, 0.35f);
                float rad = lt.radius * unitPx * 0.55f;
                if (lx + rad < 0 || lx - rad > viewW || ly + rad < 0 || ly - rad > viewH) continue;
                int c0 = Color.argb(62, Color.red(lt.color), Color.green(lt.color), Color.blue(lt.color));
                int c1 = Color.argb(0, Color.red(lt.color), Color.green(lt.color), Color.blue(lt.color));
                paint.setShader(new RadialGradient(lx, ly, rad, c0, c1, Shader.TileMode.CLAMP));
                c.drawCircle(lx, ly, rad, paint);
                paint.setShader(null);
            }
        }

        // 10. Floating Rescue Point & Discovered Hostage Indicators
        drawRescueLabel(c, level.rescueX, level.rescueY, timeSec);
        for (LevelData.Hostage host : level.hostages) {
            if (host.saved) continue;
            int hx = Math.max(0, Math.min(w - 1, (int) host.x));
            int hy = Math.max(0, Math.min(h - 1, (int) host.y));
            if (fogActive && !host.freed && !level.explored[hy][hx]) continue;
            drawHostageIndicator(c, host, timeSec);
        }

        // 11. Floating popups
        textPaint.setTextSize(Math.max(18f, unitPx * 0.24f));
        textPaint.setFakeBoldText(true);
        for (int i = 0; i < popups.size(); i++) {
            PopupText pt = popups.get(i);
            float px = worldToScreenX(pt.x, pt.y);
            float py = worldToScreenY(pt.x, pt.y, pt.z);
            int alpha = (int) (255 * Math.min(1f, pt.life * 1.3f));
            textPaint.setColor(Color.argb(alpha, 0, 0, 0));
            c.drawText(pt.text, px + 2, py + 2, textPaint);
            textPaint.setColor(Color.argb(alpha, Color.red(pt.color), Color.green(pt.color), Color.blue(pt.color)));
            c.drawText(pt.text, px, py, textPaint);
        }
        textPaint.setFakeBoldText(false);

        // 12. NVG Green Tactical Visor Overlay (for VIEW_NVG_ISO) + subtle cinematic night vignette
        if (isNvg) {
            c.drawColor(Color.argb(36, 30, 220, 100));
            strokePaint.setColor(Color.argb(26, 40, 255, 130));
            strokePaint.setStrokeWidth(1.5f);
            for (int sy = 0; sy < viewH; sy += 8) {
                c.drawLine(0, sy, viewW, sy, strokePaint);
            }
        }
        if (graphicsQuality >= SettingsManager.GRAPHICS_HIGH) {
            float vr = Math.max(viewW, viewH) * 0.68f;
            paint.setShader(new RadialGradient(viewW * 0.5f, viewH * 0.5f, vr,
                    Color.argb(0, 0, 0, 0), Color.argb(115, 2, 5, 10), Shader.TileMode.CLAMP));
            c.drawRect(0, 0, viewW, viewH, paint);
            paint.setShader(null);
        }
    }

    private void drawExtractionPaths(Canvas c, LevelData level, float timeSec, boolean fogActive) {
        int w = level.width, h = level.height;
        int pulse = (int) (135 + 65 * Math.sin(timeSec * 4.0f));
        dashPaint.setColor(Color.argb(pulse, 48, 255, 145));
        dashPaint.setStrokeWidth(Math.max(3f, unitPx * 0.06f));
        float dashLen = Math.max(8f, unitPx * 0.14f);
        dashPaint.setPathEffect(new DashPathEffect(new float[]{dashLen, dashLen * 0.85f}, -timeSec * 36f));

        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (!level.extractionPath[y][x]) continue;
                if (fogActive && !level.explored[y][x]) continue;
                float cx = worldToScreenX(x + 0.5f, y + 0.5f);
                float cy = worldToScreenY(x + 0.5f, y + 0.5f, 0);
                if (x + 1 < w && level.extractionPath[y][x + 1] && (!fogActive || level.explored[y][x + 1])) {
                    c.drawLine(cx, cy, worldToScreenX(x + 1.5f, y + 0.5f), worldToScreenY(x + 1.5f, y + 0.5f, 0), dashPaint);
                }
                if (y + 1 < h && level.extractionPath[y + 1][x] && (!fogActive || level.explored[y + 1][x])) {
                    c.drawLine(cx, cy, worldToScreenX(x + 0.5f, y + 1.5f), worldToScreenY(x + 0.5f, y + 1.5f, 0), dashPaint);
                }
            }
        }
        dashPaint.setPathEffect(null);
    }

    private void drawRescuePointFloor(Canvas c, float rx, float ry, float timeSec) {
        float cx = worldToScreenX(rx, ry);
        float cy = worldToScreenY(rx, ry, 0);
        float pulse = 1.0f + 0.08f * (float) Math.sin(timeSec * 5f);
        float r = unitPx * 0.42f * pulse;

        paint.setColor(Color.argb(65, 40, 255, 130));
        drawProjectedRingFill(c, cx, cy, r);
        strokePaint.setColor(Color.rgb(55, 255, 145));
        strokePaint.setStrokeWidth(3f);
        drawProjectedRing(c, cx, cy, r);
    }

    private void drawRescueLabel(Canvas c, float rx, float ry, float timeSec) {
        float cx = worldToScreenX(rx, ry);
        float cy = worldToScreenY(rx, ry, 0.9f) + (float) Math.sin(timeSec * 3.5f) * 4f;
        float box = unitPx * 0.22f;

        strokePaint.setColor(Color.rgb(55, 255, 145));
        strokePaint.setStrokeWidth(3.2f);
        float b = box * 0.45f;
        c.drawLine(cx - box, cy - box, cx - box + b, cy - box, strokePaint);
        c.drawLine(cx - box, cy - box, cx - box, cy + box, strokePaint);
        c.drawLine(cx - box, cy + box, cx - box + b, cy + box, strokePaint);
        c.drawLine(cx + box, cy - box, cx + box - b, cy - box, strokePaint);
        c.drawLine(cx + box, cy - box, cx + box, cy + box, strokePaint);
        c.drawLine(cx + box, cy + box, cx + box - b, cy + box, strokePaint);

        paint.setColor(Color.rgb(55, 255, 145));
        c.drawCircle(cx, cy - box * 0.28f, box * 0.22f, paint);
        rectF.set(cx - box * 0.28f, cy - box * 0.02f, cx + box * 0.28f, cy + box * 0.55f);
        c.drawRoundRect(rectF, 4f, 4f, paint);

        textPaint.setTextSize(Math.max(15f, unitPx * 0.19f));
        textPaint.setFakeBoldText(true);
        textPaint.setColor(Color.argb(200, 0, 0, 0));
        c.drawText("RESCUE POINT", cx + 1.5f, cy - box - 7f, textPaint);
        textPaint.setColor(Color.rgb(95, 255, 165));
        c.drawText("RESCUE POINT", cx, cy - box - 8.5f, textPaint);
        textPaint.setFakeBoldText(false);
    }

    private void drawVisionCone(Canvas c, LevelData.Enemy e) {
        float ex = worldToScreenX(e.x, e.y);
        float ey = worldToScreenY(e.x, e.y, 0.05f);
        float len = Math.min(4.2f, e.sightRange * 0.65f);
        float spread = e.alertTimer > 0 ? 0.28f : 0.42f;
        float a1 = e.angle - spread;
        float a2 = e.angle + spread;
        float x1 = worldToScreenX(e.x + (float) Math.cos(a1) * len, e.y + (float) Math.sin(a1) * len);
        float y1 = worldToScreenY(e.x + (float) Math.cos(a1) * len, e.y + (float) Math.sin(a1) * len, 0.05f);
        float x2 = worldToScreenX(e.x + (float) Math.cos(a2) * len, e.y + (float) Math.sin(a2) * len);
        float y2 = worldToScreenY(e.x + (float) Math.cos(a2) * len, e.y + (float) Math.sin(a2) * len, 0.05f);

        path.reset();
        path.moveTo(ex, ey);
        path.lineTo(x1, y1);
        path.lineTo(x2, y2);
        path.close();
        paint.setColor(e.alertTimer > 0 ? Color.argb(46, 255, 55, 55) : Color.argb(30, 255, 185, 65));
        c.drawPath(path, paint);
    }

    private void drawSpotlightCone(Canvas c, float wx, float wy, float angle, float len) {
        float ex = worldToScreenX(wx, wy);
        float ey = worldToScreenY(wx, wy, 0.05f);
        float spread = 0.26f;
        float x1 = worldToScreenX(wx + (float) Math.cos(angle - spread) * len, wy + (float) Math.sin(angle - spread) * len);
        float y1 = worldToScreenY(wx + (float) Math.cos(angle - spread) * len, wy + (float) Math.sin(angle - spread) * len, 0.02f);
        float x2 = worldToScreenX(wx + (float) Math.cos(angle + spread) * len, wy + (float) Math.sin(angle + spread) * len);
        float y2 = worldToScreenY(wx + (float) Math.cos(angle + spread) * len, wy + (float) Math.sin(angle + spread) * len, 0.02f);

        path.reset();
        path.moveTo(ex, ey);
        path.lineTo(x1, y1);
        path.lineTo(x2, y2);
        path.close();
        paint.setColor(Color.argb(34, 255, 225, 145));
        c.drawPath(path, paint);
    }

    private void drawTileObject(Canvas c, LevelData ld, int tx, int ty, int quality, float light, boolean isNvg) {
        int t = ld.tiles[ty][tx];
        int wt = darken(isNvg ? nvgTint(ld.wallTopColor) : ld.wallTopColor, light);
        int wl = darken(isNvg ? nvgTint(ld.wallLeftColor) : ld.wallLeftColor, light);
        int wr = darken(isNvg ? nvgTint(ld.wallRightColor) : ld.wallRightColor, light);

        switch (t) {
            case LevelData.TILE_WALL:
                drawVoxelBox(c, tx, ty, 0f, 1.0f, 1.0f, 1.35f, wt, wl, wr);
                if (quality >= SettingsManager.GRAPHICS_MEDIUM && light > 0.35f) {
                    strokePaint.setColor(Color.argb((int) (45 * light), 255, 255, 255));
                    strokePaint.setStrokeWidth(1.2f);
                    drawDiamondOutline(c, tx, ty, 1.35f);
                }
                if ((tx + ty * 3) % 7 == 0 && light > 0.3f) {
                    float lx = worldToScreenX(tx + 0.5f, ty + 1.0f);
                    float ly = worldToScreenY(tx + 0.5f, ty + 1.0f, 0.9f);
                    paint.setColor(((tx + ty) % 2 == 0) ? Color.rgb(255, 55, 55) : Color.rgb(55, 255, 130));
                    c.drawCircle(lx, ly, Math.max(2.5f, unitPx * 0.045f), paint);
                }
                break;

            case LevelData.TILE_BREACH:
                drawVoxelBox(c, tx + 0.02f, ty + 0.02f, 0f, 0.25f, 0.25f, 0.72f, wt, wl, wr);
                drawVoxelBox(c, tx + 0.73f, ty + 0.73f, 0f, 0.25f, 0.25f, 0.58f, wt, wl, wr);
                break;

            case LevelData.TILE_DOORWAY:
                drawVoxelBox(c, tx + 0.04f, ty + 0.04f, 0f, 0.16f, 0.16f, 1.2f, wt, wl, wr);
                drawVoxelBox(c, tx + 0.80f, ty + 0.80f, 0f, 0.16f, 0.16f, 1.2f, wt, wl, wr);
                break;

            case LevelData.TILE_FENCE:
                drawFenceTile(c, tx, ty, light);
                break;

            case LevelData.TILE_GATE:
                drawVoxelBox(c, tx + 0.05f, ty + 0.05f, 0f, 0.22f, 0.22f, 1.4f,
                        darken(Color.rgb(86, 94, 104), light), darken(Color.rgb(54, 60, 68), light), darken(Color.rgb(38, 43, 50), light));
                drawVoxelBox(c, tx + 0.73f, ty + 0.73f, 0f, 0.22f, 0.22f, 1.4f,
                        darken(Color.rgb(86, 94, 104), light), darken(Color.rgb(54, 60, 68), light), darken(Color.rgb(38, 43, 50), light));
                paint.setColor(Color.rgb(255, 110, 40));
                c.drawCircle(worldToScreenX(tx + 0.16f, ty + 0.16f), worldToScreenY(tx + 0.16f, ty + 0.16f, 1.45f), 4f, paint);
                c.drawCircle(worldToScreenX(tx + 0.84f, ty + 0.84f), worldToScreenY(tx + 0.84f, ty + 0.84f, 1.45f), 4f, paint);
                break;

            case LevelData.TILE_WATCHTOWER:
                drawVoxelBox(c, tx + 0.1f, ty + 0.1f, 0f, 0.8f, 0.8f, 1.1f,
                        darken(Color.rgb(75, 82, 92), light), darken(Color.rgb(52, 58, 66), light), darken(Color.rgb(38, 42, 48), light));
                drawVoxelBox(c, tx + 0.04f, ty + 0.04f, 1.1f, 0.92f, 0.92f, 0.85f,
                        darken(Color.rgb(105, 115, 128), light), darken(Color.rgb(68, 76, 86), light), darken(Color.rgb(48, 54, 62), light));
                drawVoxelBox(c, tx + 0.0f, ty + 0.0f, 1.95f, 1.0f, 1.0f, 0.28f,
                        darken(Color.rgb(128, 138, 150), light), darken(Color.rgb(84, 92, 102), light), darken(Color.rgb(60, 66, 74), light));
                if (light > 0.3f) {
                    paint.setColor(Color.rgb(255, 225, 135));
                    c.drawCircle(worldToScreenX(tx + 0.5f, ty + 0.5f), worldToScreenY(tx + 0.5f, ty + 0.5f, 1.75f), unitPx * 0.08f, paint);
                }
                break;

            case LevelData.TILE_CRATE:
                drawVoxelBox(c, tx + 0.16f, ty + 0.16f, 0f, 0.68f, 0.68f, 0.64f,
                        darken(Color.rgb(154, 114, 68), light), darken(Color.rgb(118, 84, 48), light), darken(Color.rgb(86, 60, 34), light));
                strokePaint.setColor(darken(Color.rgb(72, 48, 26), light));
                strokePaint.setStrokeWidth(1.5f);
                drawDiamondOutlineOffset(c, tx + 0.16f, ty + 0.16f, 0.68f, 0.68f, 0.64f);
                break;

            case LevelData.TILE_SHELF:
                drawVoxelBox(c, tx + 0.12f, ty + 0.18f, 0f, 0.76f, 0.64f, 0.95f,
                        darken(Color.rgb(98, 110, 124), light), darken(Color.rgb(68, 78, 90), light), darken(Color.rgb(48, 56, 66), light));
                break;

            case LevelData.TILE_BARREL_BLUE:
                drawVoxelBox(c, tx + 0.24f, ty + 0.24f, 0f, 0.52f, 0.52f, 0.72f,
                        darken(Color.rgb(55, 132, 184), light), darken(Color.rgb(38, 98, 142), light), darken(Color.rgb(26, 70, 104), light));
                break;

            case LevelData.TILE_BARREL_RED:
                drawVoxelBox(c, tx + 0.24f, ty + 0.24f, 0f, 0.52f, 0.52f, 0.72f,
                        darken(Color.rgb(224, 64, 52), light), darken(Color.rgb(174, 42, 34), light), darken(Color.rgb(125, 28, 22), light));
                drawVoxelBox(c, tx + 0.27f, ty + 0.27f, 0.72f, 0.46f, 0.46f, 0.05f,
                        darken(Color.rgb(255, 196, 45), light), darken(Color.rgb(220, 160, 30), light), darken(Color.rgb(180, 130, 20), light));
                break;
        }
    }

    private void drawFenceTile(Canvas c, int tx, int ty, float light) {
        drawVoxelBox(c, tx + 0.42f, ty + 0.42f, 0f, 0.16f, 0.16f, 1.1f,
                darken(Color.rgb(95, 104, 116), light), darken(Color.rgb(68, 76, 86), light), darken(Color.rgb(50, 56, 64), light));
        float x0 = worldToScreenX(tx + 0.1f, ty + 0.5f);
        float y0 = worldToScreenY(tx + 0.1f, ty + 0.5f, 0.95f);
        float x1 = worldToScreenX(tx + 0.9f, ty + 0.5f);
        float y1 = worldToScreenY(tx + 0.9f, ty + 0.5f, 0.95f);
        strokePaint.setColor(Color.argb((int) (180 * light), 120, 134, 150));
        strokePaint.setStrokeWidth(2f);
        c.drawLine(x0, y0, x1, y1, strokePaint);
        float x2 = worldToScreenX(tx + 0.5f, ty + 0.1f);
        float y2 = worldToScreenY(tx + 0.5f, ty + 0.1f, 0.95f);
        float x3 = worldToScreenX(tx + 0.5f, ty + 0.9f);
        float y3 = worldToScreenY(tx + 0.5f, ty + 0.9f, 0.95f);
        c.drawLine(x2, y2, x3, y3, strokePaint);
    }

    private void drawPickup(Canvas c, LevelData.Pickup pk, float timeSec, float light) {
        float bob = 0.09f * (float) Math.sin(timeSec * 4.2f + pk.x);
        float pulse = 1.0f + 0.14f * (float) Math.sin(timeSec * 5.0f + pk.y);
        float sx = worldToScreenX(pk.x, pk.y);
        float sy = worldToScreenY(pk.x, pk.y, 0);
        paint.setColor(Color.argb(120, 0, 0, 0));
        drawProjectedRingFill(c, sx, sy, unitPx * 0.22f);

        if (pk.type == LevelData.Pickup.TYPE_AMMO) {
            strokePaint.setColor(Color.argb((int) (145 * light), 255, 200, 55));
            strokePaint.setStrokeWidth(2.0f);
            drawProjectedRing(c, sx, sy, unitPx * 0.28f * pulse);
            drawVoxelBox(c, pk.x - 0.24f, pk.y - 0.20f, 0.06f + bob, 0.48f, 0.40f, 0.28f,
                    darken(Color.rgb(92, 104, 62), light), darken(Color.rgb(66, 76, 44), light), darken(Color.rgb(48, 56, 32), light));
            // Gold bullet stripe on top
            float tx = worldToScreenX(pk.x, pk.y);
            float ty = worldToScreenY(pk.x, pk.y, 0.35f + bob);
            paint.setColor(darken(Color.rgb(255, 208, 65), light));
            c.drawRect(tx - unitPx * 0.12f, ty - unitPx * 0.04f, tx + unitPx * 0.12f, ty + unitPx * 0.04f, paint);
            paint.setColor(darken(Color.rgb(255, 165, 35), light));
            c.drawCircle(tx - unitPx * 0.07f, ty, Math.max(2f, unitPx * 0.03f), paint);
            c.drawCircle(tx, ty, Math.max(2f, unitPx * 0.03f), paint);
            c.drawCircle(tx + unitPx * 0.07f, ty, Math.max(2f, unitPx * 0.03f), paint);
        } else if (pk.type == LevelData.Pickup.TYPE_MEDKIT) {
            // Glowing Health Box with crisp red medical cross!
            strokePaint.setColor(Color.argb((int) (175 * light), 60, 255, 145));
            strokePaint.setStrokeWidth(2.4f);
            drawProjectedRing(c, sx, sy, unitPx * 0.30f * pulse);
            drawVoxelBox(c, pk.x - 0.24f, pk.y - 0.21f, 0.06f + bob, 0.48f, 0.42f, 0.28f,
                    darken(Color.rgb(245, 250, 255), light), darken(Color.rgb(208, 218, 228), light), darken(Color.rgb(168, 180, 194), light));
            float mx = worldToScreenX(pk.x, pk.y);
            float my = worldToScreenY(pk.x, pk.y, 0.35f + bob);
            float cr = Math.max(4f, unitPx * 0.095f);
            float ct = cr * 0.42f;
            paint.setColor(darken(Color.rgb(235, 46, 52), light));
            c.drawRect(mx - cr, my - ct, mx + cr, my + ct, paint);
            c.drawRect(mx - ct, my - cr, mx + ct, my + cr, paint);
        } else {
            strokePaint.setColor(Color.argb((int) (155 * light), 65, 225, 255));
            strokePaint.setStrokeWidth(2.0f);
            drawProjectedRing(c, sx, sy, unitPx * 0.26f * pulse);
            drawVoxelBox(c, pk.x - 0.16f, pk.y - 0.16f, 0.06f + bob, 0.32f, 0.32f, 0.34f,
                    darken(Color.rgb(120, 232, 255), light), darken(Color.rgb(42, 165, 205), light), darken(Color.rgb(26, 120, 155), light));
        }
    }

    /**
     * Articulated, semi-realistic tactical soldier/hostile renderer with helmet, plate-carrier vest,
     * shoulder pads, boots, backpack, two-handed grip, and distinct weapon silhouettes.
     */
    private void drawSoldier(
            Canvas c, float wx, float wy, float angle, float walkAnim, boolean hitFlash,
            int armorColor, int vestColor, int visorColor, boolean isPlayer, boolean muzzleFlash,
            float scale, float light, boolean isNvg, int weaponId, int enemyType
    ) {
        float gx = worldToScreenX(wx, wy);
        float gy = worldToScreenY(wx, wy, 0);
        float u = unitPx * scale;

        // Soft double-layer shadow
        paint.setColor(Color.argb(95, 0, 0, 0));
        drawProjectedRingFill(c, gx, gy, u * 0.27f);
        paint.setColor(Color.argb(125, 0, 0, 0));
        drawProjectedRingFill(c, gx, gy, u * 0.18f);

        if (isPlayer) {
            strokePaint.setColor(isNvg ? Color.argb(215, 60, 255, 145) : Color.argb(200, 53, 215, 255));
            strokePaint.setStrokeWidth(2.5f);
            drawProjectedRing(c, gx, gy, u * 0.30f);
        }

        float fx = (float) Math.cos(angle);
        float fy = (float) Math.sin(angle);
        float rx = -fy;
        float ry = fx;

        float stride = (float) Math.sin(walkAnim) * 0.10f;
        float bob = (float) Math.abs(Math.sin(walkAnim)) * 0.03f;

        int legCol = hitFlash ? Color.WHITE : darken(armorColor, light * 0.92f);
        int bootCol = hitFlash ? Color.WHITE : darken(Color.rgb(20, 22, 24), light);
        int vestCol = hitFlash ? Color.WHITE : darken(vestColor, light);
        int torsoCol = hitFlash ? Color.WHITE : darken(armorColor, light * 1.08f);
        int helmCol = hitFlash ? Color.WHITE : darken(lighten(vestColor, 1.25f), light);
        int skinCol = hitFlash ? Color.WHITE : darken(isPlayer ? Color.rgb(218, 178, 142) : Color.rgb(24, 26, 30), light);

        // 1. Articulated stride legs + combat boots
        float l1x = wx + rx * 0.10f * scale + fx * stride;
        float l1y = wy + ry * 0.10f * scale + fy * stride;
        float l2x = wx - rx * 0.10f * scale - fx * stride;
        float l2y = wy - ry * 0.10f * scale - fy * stride;
        float hip1x = worldToScreenX(wx + rx * 0.09f * scale, wy + ry * 0.09f * scale);
        float hip1y = worldToScreenY(wx + rx * 0.09f * scale, wy + ry * 0.09f * scale, 0.34f * scale + bob);
        float hip2x = worldToScreenX(wx - rx * 0.09f * scale, wy - ry * 0.09f * scale);
        float hip2y = worldToScreenY(wx - rx * 0.09f * scale, wy - ry * 0.09f * scale, 0.34f * scale + bob);
        float foot1x = worldToScreenX(l1x, l1y);
        float foot1y = worldToScreenY(l1x, l1y, 0.03f);
        float foot2x = worldToScreenX(l2x, l2y);
        float foot2y = worldToScreenY(l2x, l2y, 0.03f);

        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeWidth(Math.max(4f, u * 0.11f));
        strokePaint.setColor(legCol);
        c.drawLine(hip1x, hip1y, foot1x, foot1y, strokePaint);
        c.drawLine(hip2x, hip2y, foot2x, foot2y, strokePaint);
        // Combat boots
        paint.setColor(bootCol);
        c.drawCircle(foot1x, foot1y, Math.max(2.5f, u * 0.065f), paint);
        c.drawCircle(foot2x, foot2y, Math.max(2.5f, u * 0.065f), paint);

        // 2. Tactical Backpack behind torso
        float bpx = worldToScreenX(wx - fx * 0.16f * scale, wy - fy * 0.16f * scale);
        float bpy = worldToScreenY(wx - fx * 0.16f * scale, wy - fy * 0.16f * scale, 0.50f * scale + bob);
        paint.setColor(darken(vestCol, 0.85f));
        rectF.set(bpx - u * 0.11f, bpy - u * 0.13f, bpx + u * 0.11f, bpy + u * 0.11f);
        c.drawRoundRect(rectF, u * 0.04f, u * 0.04f, paint);

        // 3. Sculpted Torso & Plate-Carrier Tactical Vest
        float cx = worldToScreenX(wx, wy);
        float hipY = worldToScreenY(wx, wy, 0.30f * scale + bob);
        float shY = worldToScreenY(wx, wy, 0.62f * scale + bob);
        float chestW = (enemyType == LevelData.Enemy.TYPE_HEAVY) ? u * 0.24f : u * 0.19f;
        paint.setColor(torsoCol);
        rectF.set(cx - chestW, shY, cx + chestW, hipY + u * 0.03f);
        c.drawRoundRect(rectF, u * 0.09f, u * 0.09f, paint);

        // Armor plate-carrier vest + ammo pouch bar
        paint.setColor(vestCol);
        rectF.set(cx - chestW * 0.84f, shY + (hipY - shY) * 0.10f, cx + chestW * 0.84f, hipY - (hipY - shY) * 0.08f);
        c.drawRoundRect(rectF, u * 0.06f, u * 0.06f, paint);
        // Shoulder pauldrons
        paint.setColor(enemyType == LevelData.Enemy.TYPE_COMMANDER
                ? darken(Color.rgb(185, 42, 46), light) : lighten(torsoCol, 1.12f));
        c.drawCircle(cx - chestW * 0.78f, shY + u * 0.04f, u * 0.075f, paint);
        c.drawCircle(cx + chestW * 0.78f, shY + u * 0.04f, u * 0.075f, paint);
        // Chest mag pouch stripe
        paint.setColor(darken(Color.rgb(92, 98, 108), light));
        c.drawRect(cx - chestW * 0.55f, hipY - (hipY - shY) * 0.36f, cx + chestW * 0.55f, hipY - (hipY - shY) * 0.22f, paint);

        // 4. Rounded Sculpted Head + FAST Tactical Helmet + Balaclava/Visor
        float headX = worldToScreenX(wx, wy);
        float headY = worldToScreenY(wx, wy, 0.77f * scale + bob);
        float headR = u * 0.135f;
        paint.setColor(skinCol);
        c.drawCircle(headX, headY, headR, paint);
        // Helmet dome (upper hemisphere arc)
        paint.setColor(helmCol);
        rectF.set(headX - headR * 1.12f, headY - headR * 1.18f, headX + headR * 1.12f, headY + headR * 0.55f);
        c.drawArc(rectF, 180, 180, true, paint);
        if (enemyType == LevelData.Enemy.TYPE_COMMANDER) {
            // Crimson helmet rim for commander
            strokePaint.setColor(darken(Color.rgb(220, 50, 50), light));
            strokePaint.setStrokeWidth(2.4f);
            c.drawArc(rectF, 190, 160, false, strokePaint);
        }

        // Glowing tactical visor / optic goggles oriented along aim direction
        float vx = worldToScreenX(wx + fx * 0.13f * scale, wy + fy * 0.13f * scale);
        float vy = worldToScreenY(wx + fx * 0.13f * scale, wy + fy * 0.13f * scale, 0.76f * scale + bob);
        paint.setColor(visorColor);
        c.drawCircle(vx, vy, Math.max(2.6f, u * 0.044f), paint);
        paint.setColor(Color.WHITE);
        c.drawCircle(vx, vy, Math.max(1.2f, u * 0.018f), paint);

        // 5. Two-handed Arms + Distinct Weapon Silhouette (M4A1 / M870 / MP5 / SR-25)
        float gunLen = weaponId == 3 ? 0.76f : (weaponId == 1 ? 0.60f : (weaponId == 2 ? 0.44f : 0.56f));
        float gunThick = weaponId == 1 ? 0.095f : (weaponId == 3 ? 0.068f : 0.078f);

        float shHandX = worldToScreenX(wx + rx * 0.15f * scale, wy + ry * 0.15f * scale);
        float shHandY = worldToScreenY(wx + rx * 0.15f * scale, wy + ry * 0.15f * scale, 0.52f * scale + bob);
        float gripX = worldToScreenX(wx + fx * 0.24f * scale, wy + fy * 0.24f * scale);
        float gripY = worldToScreenY(wx + fx * 0.24f * scale, wy + fy * 0.24f * scale, 0.49f * scale + bob);
        float shSupportX = worldToScreenX(wx - rx * 0.14f * scale, wy - ry * 0.14f * scale);
        float shSupportY = worldToScreenY(wx - rx * 0.14f * scale, wy - ry * 0.14f * scale, 0.52f * scale + bob);
        float gunStartX = worldToScreenX(wx + fx * 0.08f * scale, wy + fy * 0.08f * scale);
        float gunStartY = worldToScreenY(wx + fx * 0.08f * scale, wy + fy * 0.08f * scale, 0.50f * scale + bob);
        float gunEndX = worldToScreenX(wx + fx * gunLen * scale, wy + fy * gunLen * scale);
        float gunEndY = worldToScreenY(wx + fx * gunLen * scale, wy + fy * gunLen * scale, 0.50f * scale + bob);

        // Sleeved arms holding weapon
        strokePaint.setStrokeWidth(Math.max(3.5f, u * 0.08f));
        strokePaint.setColor(torsoCol);
        c.drawLine(shHandX, shHandY, gripX, gripY, strokePaint);
        c.drawLine(shSupportX, shSupportY, (gripX + gunEndX) * 0.5f, (gripY + gunEndY) * 0.5f, strokePaint);

        // Weapon receiver + barrel
        strokePaint.setColor(Color.rgb(18, 22, 26));
        strokePaint.setStrokeWidth(Math.max(4f, u * gunThick));
        c.drawLine(gunStartX, gunStartY, gunEndX, gunEndY, strokePaint);
        strokePaint.setColor(weaponId == 3 ? Color.rgb(75, 195, 225) : Color.rgb(112, 122, 134));
        strokePaint.setStrokeWidth(Math.max(1.8f, u * 0.028f));
        c.drawLine(gunStartX, gunStartY - 1.5f, (gunStartX + gunEndX) * 0.65f, (gunStartY + gunEndY) * 0.65f - 1.5f, strokePaint);

        if (muzzleFlash) {
            float fr = weaponId == 1 ? u * 0.22f : (weaponId == 3 ? u * 0.18f : u * 0.14f);
            paint.setColor(weaponId == 3 ? Color.argb(220, 85, 230, 255) : Color.argb(230, 255, 185, 55));
            c.drawCircle(gunEndX, gunEndY, fr, paint);
            paint.setColor(Color.WHITE);
            c.drawCircle(gunEndX, gunEndY, fr * 0.45f, paint);
        }
    }

    private void drawHostage(Canvas c, LevelData.Hostage host, float timeSec, float light) {
        float gx = worldToScreenX(host.x, host.y);
        float gy = worldToScreenY(host.x, host.y, 0);
        float u = unitPx;
        paint.setColor(Color.argb(120, 0, 0, 0));
        drawProjectedRingFill(c, gx, gy, u * 0.22f);

        float bob = host.freed ? (float) Math.abs(Math.sin(timeSec * 8f + host.id)) * 0.06f : 0f;
        float crouch = host.freed ? 0f : -0.10f; // kneeling anxious pose before rescue!
        int suitCol = darken(Color.rgb(240, 118, 24), light);
        int suitDark = darken(Color.rgb(185, 82, 14), light);
        int skinCol = darken(Color.rgb(225, 185, 148), light);
        int hairCol = darken(Color.rgb(48, 34, 24), light);

        // Legs
        float hipY = worldToScreenY(host.x, host.y, 0.28f + bob + crouch);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeWidth(Math.max(3.5f, u * 0.095f));
        strokePaint.setColor(suitDark);
        float swing = host.freed ? (float) Math.sin(timeSec * 9f + host.id) * u * 0.07f : 0f;
        c.drawLine(gx - u * 0.07f, hipY, gx - u * 0.08f + swing, gy, strokePaint);
        c.drawLine(gx + u * 0.07f, hipY, gx + u * 0.08f - swing, gy, strokePaint);

        // Orange jumpsuit torso
        float shY = worldToScreenY(host.x, host.y, 0.58f + bob + crouch);
        paint.setColor(suitCol);
        rectF.set(gx - u * 0.16f, shY, gx + u * 0.16f, hipY + u * 0.04f);
        c.drawRoundRect(rectF, u * 0.07f, u * 0.07f, paint);
        // Zipper/collar line
        strokePaint.setColor(darken(Color.rgb(255, 195, 120), light));
        strokePaint.setStrokeWidth(1.6f);
        c.drawLine(gx, shY + 2f, gx, hipY, strokePaint);

        // Head + hair
        float headY = worldToScreenY(host.x, host.y, 0.72f + bob + crouch);
        float hr = u * 0.125f;
        paint.setColor(skinCol);
        c.drawCircle(gx, headY, hr, paint);
        paint.setColor(hairCol);
        rectF.set(gx - hr * 1.04f, headY - hr * 1.08f, gx + hr * 1.04f, headY + hr * 0.15f);
        c.drawArc(rectF, 180, 180, true, paint);
    }

    private void drawHostageIndicator(Canvas c, LevelData.Hostage host, float timeSec) {
        float hx = worldToScreenX(host.x, host.y);
        float bounce = (float) Math.sin(timeSec * 5.0f + host.id) * (unitPx * 0.08f);
        float hy = worldToScreenY(host.x, host.y, 1.05f) + bounce;

        if (!host.freed) {
            float s = Math.max(10f, unitPx * 0.16f);
            path.reset();
            path.moveTo(hx - s * 0.35f, hy - s * 1.1f);
            path.lineTo(hx + s * 0.35f, hy - s * 1.1f);
            path.lineTo(hx + s * 0.35f, hy - s * 0.35f);
            path.lineTo(hx + s * 0.78f, hy - s * 0.35f);
            path.lineTo(hx, hy + s * 0.45f);
            path.lineTo(hx - s * 0.78f, hy - s * 0.35f);
            path.lineTo(hx - s * 0.35f, hy - s * 0.35f);
            path.close();

            paint.setColor(Color.rgb(255, 152, 42));
            c.drawPath(path, paint);
            strokePaint.setColor(Color.rgb(255, 226, 155));
            strokePaint.setStrokeWidth(2f);
            c.drawPath(path, strokePaint);

            textPaint.setTextSize(Math.max(14f, unitPx * 0.18f));
            textPaint.setFakeBoldText(true);
            textPaint.setColor(Color.argb(200, 0, 0, 0));
            c.drawText(host.zoneLabel, hx + 1.5f, hy - s * 1.3f + 1.5f, textPaint);
            textPaint.setColor(Color.rgb(255, 200, 105));
            c.drawText(host.zoneLabel, hx, hy - s * 1.3f, textPaint);
            textPaint.setFakeBoldText(false);
        } else {
            textPaint.setTextSize(Math.max(13f, unitPx * 0.16f));
            textPaint.setFakeBoldText(true);
            textPaint.setColor(Color.rgb(80, 255, 150));
            c.drawText("FOLLOWING", hx, hy - 8f, textPaint);
            textPaint.setFakeBoldText(false);
        }
    }

    private void drawEnemyOverlay(Canvas c, LevelData.Enemy e) {
        float sx = worldToScreenX(e.x, e.y);
        float sy = worldToScreenY(e.x, e.y, 1.05f);
        if (e.hp < e.maxHp) {
            float bw = unitPx * 0.45f;
            float bh = 6f;
            paint.setColor(Color.argb(180, 15, 20, 28));
            c.drawRect(sx - bw * 0.5f, sy - bh, sx + bw * 0.5f, sy, paint);
            paint.setColor(Color.rgb(255, 70, 65));
            c.drawRect(sx - bw * 0.5f, sy - bh, sx - bw * 0.5f + bw * ((float) e.hp / e.maxHp), sy, paint);
        }
        if (e.stunnedTimer > 0) {
            textPaint.setTextSize(Math.max(16f, unitPx * 0.22f));
            textPaint.setFakeBoldText(true);
            textPaint.setColor(Color.rgb(85, 235, 255));
            c.drawText("STUNNED", sx, sy - 10f, textPaint);
            textPaint.setFakeBoldText(false);
        } else if (e.alertTimer > 0) {
            textPaint.setTextSize(Math.max(17f, unitPx * 0.24f));
            textPaint.setFakeBoldText(true);
            textPaint.setColor(Color.rgb(255, 75, 65));
            c.drawText("!", sx, sy - 10f, textPaint);
            textPaint.setFakeBoldText(false);
        }
    }

    private void drawProjectedRing(Canvas c, float cx, float cy, float r) {
        float ry = activeViewType == SettingsManager.VIEW_TOP_DOWN ? r : r * 0.55f;
        rectF.set(cx - r, cy - ry, cx + r, cy + ry);
        c.drawOval(rectF, strokePaint);
    }

    private void drawProjectedRingFill(Canvas c, float cx, float cy, float r) {
        float ry = activeViewType == SettingsManager.VIEW_TOP_DOWN ? r : r * 0.55f;
        rectF.set(cx - r, cy - ry, cx + r, cy + ry);
        c.drawOval(rectF, paint);
    }

    private void drawDiamond(Canvas c, float wx, float wy, float wz, int color) {
        float x0 = worldToScreenX(wx, wy);
        float y0 = worldToScreenY(wx, wy, wz);
        float x1 = worldToScreenX(wx + 1, wy);
        float y1 = worldToScreenY(wx + 1, wy, wz);
        float x2 = worldToScreenX(wx + 1, wy + 1);
        float y2 = worldToScreenY(wx + 1, wy + 1, wz);
        float x3 = worldToScreenX(wx, wy + 1);
        float y3 = worldToScreenY(wx, wy + 1, wz);

        path.reset();
        path.moveTo(x0, y0);
        path.lineTo(x1, y1);
        path.lineTo(x2, y2);
        path.lineTo(x3, y3);
        path.close();
        paint.setColor(color);
        c.drawPath(path, paint);
    }

    private void drawDiamondOutline(Canvas c, float wx, float wy, float wz) {
        drawDiamondOutlineOffset(c, wx, wy, 1f, 1f, wz);
    }

    private void drawDiamondOutlineOffset(Canvas c, float wx, float wy, float sx, float sy, float wz) {
        float x0 = worldToScreenX(wx, wy);
        float y0 = worldToScreenY(wx, wy, wz);
        float x1 = worldToScreenX(wx + sx, wy);
        float y1 = worldToScreenY(wx + sx, wy, wz);
        float x2 = worldToScreenX(wx + sx, wy + sy);
        float y2 = worldToScreenY(wx + sx, wy + sy, wz);
        float x3 = worldToScreenX(wx, wy + sy);
        float y3 = worldToScreenY(wx, wy + sy, wz);

        path.reset();
        path.moveTo(x0, y0);
        path.lineTo(x1, y1);
        path.lineTo(x2, y2);
        path.lineTo(x3, y3);
        path.close();
        c.drawPath(path, strokePaint);
    }

    private void drawVoxelBox(Canvas c, float wx, float wy, float wz, float sx, float sy, float sz,
                              int topCol, int leftCol, int rightCol) {
        float tx0 = worldToScreenX(wx, wy), ty0 = worldToScreenY(wx, wy, wz + sz);
        float tx1 = worldToScreenX(wx + sx, wy), ty1 = worldToScreenY(wx + sx, wy, wz + sz);
        float tx2 = worldToScreenX(wx + sx, wy + sy), ty2 = worldToScreenY(wx + sx, wy + sy, wz + sz);
        float tx3 = worldToScreenX(wx, wy + sy), ty3 = worldToScreenY(wx, wy + sy, wz + sz);

        float bx1 = worldToScreenX(wx + sx, wy), by1 = worldToScreenY(wx + sx, wy, wz);
        float bx2 = worldToScreenX(wx + sx, wy + sy), by2 = worldToScreenY(wx + sx, wy + sy, wz);
        float bx3 = worldToScreenX(wx, wy + sy), by3 = worldToScreenY(wx, wy + sy, wz);

        path.reset();
        path.moveTo(tx3, ty3);
        path.lineTo(tx2, ty2);
        path.lineTo(bx2, by2);
        path.lineTo(bx3, by3);
        path.close();
        paint.setColor(leftCol);
        c.drawPath(path, paint);

        path.reset();
        path.moveTo(tx2, ty2);
        path.lineTo(tx1, ty1);
        path.lineTo(bx1, by1);
        path.lineTo(bx2, by2);
        path.close();
        paint.setColor(rightCol);
        c.drawPath(path, paint);

        path.reset();
        path.moveTo(tx0, ty0);
        path.lineTo(tx1, ty1);
        path.lineTo(tx2, ty2);
        path.lineTo(tx3, ty3);
        path.close();
        paint.setColor(topCol);
        c.drawPath(path, paint);
    }

    public void renderHud(
            Canvas c, int viewW, int viewH,
            LevelData level, int hp, int maxHp, int ammo, int reserveAmmo,
            boolean reloading, float reloadProg, int flashCharges, LevelData.WeaponSpec weapon,
            int savedCount, int totalHostages, int aliveEnemies, float elapsedSec,
            float playerX, float playerY, boolean showMinimap, boolean fogActive,
            int viewType, float zoom, int controlMode,
            boolean leftStickActive, float leftBaseX, float leftBaseY, float leftKnobX, float leftKnobY,
            boolean rightStickActive, float rightBaseX, float rightBaseY, float rightKnobX, float rightKnobY,
            RectF btnFireRect, RectF btnReloadRect, RectF btnFlashRect, RectF btnWeaponRect, RectF btnPauseRect,
            RectF btnViewRect, RectF btnZoomOutRect, RectF btnZoomInRect
    ) {
        // 1. Top Centered Mission Banner
        float bannerW = Math.min(viewW * 0.56f, 700f);
        float bannerH = Math.max(46f, viewH * 0.085f);
        float bx = (viewW - bannerW) * 0.5f;
        float by = 14f;
        float slant = 22f;

        path.reset();
        path.moveTo(bx, by);
        path.lineTo(bx + bannerW, by);
        path.lineTo(bx + bannerW - slant, by + bannerH);
        path.lineTo(bx + slant, by + bannerH);
        path.close();
        paint.setColor(Color.argb(205, 8, 22, 36));
        c.drawPath(path, paint);
        strokePaint.setColor(Color.rgb(65, 220, 255));
        strokePaint.setStrokeWidth(2.6f);
        c.drawPath(path, strokePaint);

        String bannerTxt = "MISSION " + String.format("%03d", level.levelNumber) + ": "
                + MapGenerator.getMissionCodeName(level.levelNumber)
                + " (" + savedCount + "/" + totalHostages + " SAVED)";
        textPaint.setTextSize(Math.max(17f, bannerH * 0.42f));
        textPaint.setFakeBoldText(true);
        textPaint.setColor(Color.rgb(225, 248, 255));
        c.drawText(bannerTxt, viewW * 0.5f, by + bannerH * 0.66f, textPaint);

        // 2. Bottom-Left HP Box
        float boxW = Math.max(180f, viewW * 0.16f);
        float boxH = Math.max(48f, viewH * 0.085f);
        float hpx = 20f;
        float hpy = viewH - boxH - 16f;
        drawSlantedBox(c, hpx, hpy, boxW, boxH, 16f,
                hp > 35 ? Color.rgb(65, 220, 255) : Color.rgb(255, 75, 75));
        float hpPct = Math.max(0f, Math.min(1f, (float) hp / maxHp));
        paint.setColor(hp > 35 ? Color.argb(85, 45, 235, 160) : Color.argb(110, 255, 65, 65));
        c.drawRect(hpx + 14f, hpy + 8f, hpx + 14f + (boxW - 28f) * hpPct, hpy + boxH - 8f, paint);

        textPaint.setTextSize(Math.max(19f, boxH * 0.46f));
        textPaint.setColor(Color.WHITE);
        c.drawText("HP: " + hp + "/" + maxHp, hpx + boxW * 0.5f, hpy + boxH * 0.67f, textPaint);

        // 3. Bottom-Right AMMO Box
        float amx = viewW - boxW - 20f;
        float amy = viewH - boxH - 16f;
        drawSlantedBox(c, amx, amy, boxW, boxH, -16f, Color.rgb(65, 220, 255));
        if (reloading) {
            paint.setColor(Color.argb(95, 255, 195, 45));
            c.drawRect(amx + 14f, amy + 8f, amx + 14f + (boxW - 28f) * reloadProg, amy + boxH - 8f, paint);
            textPaint.setColor(Color.rgb(255, 220, 95));
            c.drawText("RELOAD...", amx + boxW * 0.5f, amy + boxH * 0.67f, textPaint);
        } else {
            textPaint.setColor(ammo <= 6 ? Color.rgb(255, 120, 90) : Color.WHITE);
            c.drawText("AMMO: " + ammo + "/" + reserveAmmo, amx + boxW * 0.5f, amy + boxH * 0.67f, textPaint);
        }

        // 4. Top-Left Timer + Defender Count & Quick VIEW + 3D ZOOM Buttons
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setTextSize(Math.max(13f, viewH * 0.028f));
        textPaint.setColor(Color.rgb(155, 225, 245));
        int mins = ((int) elapsedSec) / 60;
        int secs = ((int) elapsedSec) % 60;
        c.drawText(level.operationName + "  |  " + String.format("%02d:%02d", mins, secs)
                + "  |  DEF: " + aliveEnemies, 20f, 34f, textPaint);
        textPaint.setTextAlign(Paint.Align.CENTER);

        // View Switcher button (top-left below timer)
        paint.setColor(Color.argb(195, 10, 26, 42));
        c.drawRoundRect(btnViewRect, 10f, 10f, paint);
        strokePaint.setColor(Color.rgb(255, 185, 65));
        strokePaint.setStrokeWidth(2.0f);
        c.drawRoundRect(btnViewRect, 10f, 10f, strokePaint);
        textPaint.setTextSize(Math.max(12f, btnViewRect.height() * 0.36f));
        textPaint.setColor(Color.rgb(255, 225, 150));
        c.drawText("VIEW: " + SettingsManager.getViewTypeName(viewType), btnViewRect.centerX(), btnViewRect.centerY() + btnViewRect.height() * 0.14f, textPaint);

        // 3D Zoom Controls (- / 1.0x / +) below View button
        paint.setColor(Color.argb(195, 10, 26, 42));
        c.drawRoundRect(btnZoomOutRect, 8f, 8f, paint);
        c.drawRoundRect(btnZoomInRect, 8f, 8f, paint);
        strokePaint.setColor(Color.rgb(53, 215, 255));
        strokePaint.setStrokeWidth(1.8f);
        c.drawRoundRect(btnZoomOutRect, 8f, 8f, strokePaint);
        c.drawRoundRect(btnZoomInRect, 8f, 8f, strokePaint);
        textPaint.setTextSize(Math.max(15f, btnZoomOutRect.height() * 0.52f));
        textPaint.setColor(Color.WHITE);
        c.drawText("−", btnZoomOutRect.centerX(), btnZoomOutRect.centerY() + btnZoomOutRect.height() * 0.17f, textPaint);
        c.drawText("+", btnZoomInRect.centerX(), btnZoomInRect.centerY() + btnZoomInRect.height() * 0.17f, textPaint);
        textPaint.setTextSize(Math.max(11f, btnZoomOutRect.height() * 0.35f));
        textPaint.setColor(Color.rgb(165, 235, 255));
        float zoomLabelX = (btnZoomOutRect.right + btnZoomInRect.left) * 0.5f;
        c.drawText(String.format("%.1fx", zoom), zoomLabelX, btnZoomOutRect.centerY() + btnZoomOutRect.height() * 0.12f, textPaint);

        // Pause button (top right)
        paint.setColor(Color.argb(190, 12, 28, 44));
        c.drawRoundRect(btnPauseRect, 12f, 12f, paint);
        strokePaint.setColor(Color.rgb(65, 220, 255));
        strokePaint.setStrokeWidth(2f);
        c.drawRoundRect(btnPauseRect, 12f, 12f, strokePaint);
        paint.setColor(Color.WHITE);
        float pmx = btnPauseRect.centerX();
        float pmy = btnPauseRect.centerY();
        c.drawRect(pmx - 8f, pmy - 10f, pmx - 2f, pmy + 10f, paint);
        c.drawRect(pmx + 2f, pmy - 10f, pmx + 8f, pmy + 10f, paint);

        if (showMinimap) {
            float mmSize = Math.max(92f, Math.min(viewW, viewH) * 0.17f);
            float mmX = viewW - mmSize - 18f;
            float mmY = btnPauseRect.bottom + 12f;
            drawMinimap(c, level, mmX, mmY, mmSize, playerX, playerY, fogActive);
        }

        // 5. Virtual Controls
        if (controlMode != SettingsManager.CTRL_TAP_MOVE) {
            float baseR = Math.min(viewW, viewH) * 0.11f;
            float lx = leftStickActive ? leftBaseX : (baseR + 36f);
            float ly = leftStickActive ? leftBaseY : (hpy - baseR - 18f);
            float kx = leftStickActive ? leftKnobX : lx;
            float ky = leftStickActive ? leftKnobY : ly;
            paint.setColor(Color.argb(65, 53, 215, 255));
            c.drawCircle(lx, ly, baseR, paint);
            strokePaint.setColor(Color.argb(155, 53, 215, 255));
            strokePaint.setStrokeWidth(2.4f);
            c.drawCircle(lx, ly, baseR, strokePaint);
            paint.setColor(Color.argb(170, 53, 215, 255));
            c.drawCircle(kx, ky, baseR * 0.42f, paint);
        }

        if (controlMode == SettingsManager.CTRL_TWIN_MANUAL && rightStickActive) {
            float baseR = Math.min(viewW, viewH) * 0.11f;
            paint.setColor(Color.argb(65, 255, 110, 65));
            c.drawCircle(rightBaseX, rightBaseY, baseR, paint);
            strokePaint.setColor(Color.argb(170, 255, 110, 65));
            strokePaint.setStrokeWidth(2.4f);
            c.drawCircle(rightBaseX, rightBaseY, baseR, strokePaint);
            paint.setColor(Color.argb(190, 255, 110, 65));
            c.drawCircle(rightKnobX, rightKnobY, baseR * 0.42f, paint);
        } else {
            drawTacticalBtn(c, btnFireRect, "FIRE", Color.rgb(255, 95, 65));
        }
        drawTacticalBtn(c, btnReloadRect, "RLD", Color.rgb(65, 220, 255));
        drawTacticalBtn(c, btnFlashRect, "FLSH:" + flashCharges,
                flashCharges > 0 ? Color.rgb(255, 195, 55) : Color.rgb(110, 120, 130));
        drawTacticalBtn(c, btnWeaponRect, weapon.shortName, Color.rgb(70, 245, 165));

        textPaint.setFakeBoldText(false);
    }

    private void drawSlantedBox(Canvas c, float x, float y, float w, float h, float slant, int borderCol) {
        path.reset();
        if (slant >= 0) {
            path.moveTo(x, y);
            path.lineTo(x + w - slant, y);
            path.lineTo(x + w, y + h);
            path.lineTo(x, y + h);
        } else {
            float s = -slant;
            path.moveTo(x + s, y);
            path.lineTo(x + w, y);
            path.lineTo(x + w, y + h);
            path.lineTo(x, y + h);
        }
        path.close();
        paint.setColor(Color.argb(200, 8, 22, 36));
        c.drawPath(path, paint);
        strokePaint.setColor(borderCol);
        strokePaint.setStrokeWidth(2.5f);
        c.drawPath(path, strokePaint);
    }

    private void drawTacticalBtn(Canvas c, RectF r, String label, int accent) {
        paint.setColor(Color.argb(165, 12, 24, 38));
        c.drawOval(r, paint);
        strokePaint.setColor(accent);
        strokePaint.setStrokeWidth(2.8f);
        c.drawOval(r, strokePaint);
        textPaint.setTextSize(Math.max(14f, r.height() * 0.25f));
        textPaint.setFakeBoldText(true);
        textPaint.setColor(Color.WHITE);
        c.drawText(label, r.centerX(), r.centerY() + r.height() * 0.09f, textPaint);
    }

    private void drawMinimap(Canvas c, LevelData ld, float x, float y, float size, float px, float py, boolean fogActive) {
        paint.setColor(Color.argb(200, 6, 12, 20));
        c.drawRoundRect(x, y, x + size, y + size, 10f, 10f, paint);
        strokePaint.setColor(Color.argb(170, 53, 215, 255));
        strokePaint.setStrokeWidth(1.8f);
        c.drawRoundRect(x, y, x + size, y + size, 10f, 10f, strokePaint);

        float cell = (size - 8f) / Math.max(ld.width, ld.height);
        float ox = x + 4f;
        float oy = y + 4f;
        for (int ty = 0; ty < ld.height; ty++) {
            for (int tx = 0; tx < ld.width; tx++) {
                if (fogActive && !ld.explored[ty][tx]) continue;
                int t = ld.tiles[ty][tx];
                if (t == LevelData.TILE_WALL || t == LevelData.TILE_WATCHTOWER) {
                    paint.setColor(Color.rgb(120, 134, 150));
                    c.drawRect(ox + tx * cell, oy + ty * cell, ox + (tx + 1) * cell, oy + (ty + 1) * cell, paint);
                } else if (t == LevelData.TILE_FENCE) {
                    paint.setColor(Color.rgb(70, 82, 95));
                    c.drawRect(ox + tx * cell, oy + ty * cell, ox + (tx + 1) * cell, oy + (ty + 1) * cell, paint);
                }
            }
        }
        paint.setColor(Color.rgb(45, 255, 135));
        c.drawCircle(ox + ld.rescueX * cell, oy + ld.rescueY * cell, Math.max(3f, cell * 0.7f), paint);

        paint.setColor(Color.rgb(255, 155, 45));
        for (LevelData.Hostage h : ld.hostages) {
            if (!h.saved) {
                int hx = Math.max(0, Math.min(ld.width - 1, (int) h.x));
                int hy = Math.max(0, Math.min(ld.height - 1, (int) h.y));
                if (fogActive && !h.freed && !ld.explored[hy][hx]) continue;
                c.drawCircle(ox + h.x * cell, oy + h.y * cell, Math.max(2.5f, cell * 0.6f), paint);
            }
        }
        paint.setColor(Color.rgb(255, 65, 65));
        for (LevelData.Enemy e : ld.enemies) {
            if (e.alive) {
                if (fogActive && getEntityLight(ld, e.x, e.y, true) < 0.36f) continue;
                c.drawCircle(ox + e.x * cell, oy + e.y * cell, Math.max(2f, cell * 0.45f), paint);
            }
        }
        paint.setColor(Color.rgb(53, 215, 255));
        c.drawCircle(ox + px * cell, oy + py * cell, Math.max(3f, cell * 0.75f), paint);
    }

    private static int darken(int color, float factor) {
        return Color.rgb(
                (int) Math.max(0, Math.min(255, Color.red(color) * factor)),
                (int) Math.max(0, Math.min(255, Color.green(color) * factor)),
                (int) Math.max(0, Math.min(255, Color.blue(color) * factor)));
    }

    private static int lighten(int color, float factor) {
        return Color.rgb(
                (int) Math.min(255, Color.red(color) * factor),
                (int) Math.min(255, Color.green(color) * factor),
                (int) Math.min(255, Color.blue(color) * factor));
    }

    private static int nvgTint(int color) {
        int lum = (int) (Color.red(color) * 0.25f + Color.green(color) * 0.6f + Color.blue(color) * 0.15f);
        return Color.rgb(
                Math.min(255, (int) (lum * 0.45f)),
                Math.min(255, (int) (lum * 1.25f + 16)),
                Math.min(255, (int) (lum * 0.65f)));
    }
}
