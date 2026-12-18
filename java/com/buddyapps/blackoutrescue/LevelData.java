package com.buddyapps.blackoutrescue;

import java.util.ArrayList;
import java.util.List;

/**
 * Holds complete level geometry, theme palette, entities, extraction paths, and tactical lights.
 */
public class LevelData {
    public static final int TILE_FLOOR = 0;
    public static final int TILE_OUTDOOR = 1;
    public static final int TILE_WALL = 2;
    public static final int TILE_BREACH = 3;      // Passable breached doorway with rubble edges
    public static final int TILE_FENCE = 4;       // Perimeter security fence
    public static final int TILE_GATE = 5;        // Entrance gate (passable)
    public static final int TILE_CRATE = 6;       // Wooden crate cover
    public static final int TILE_SHELF = 7;       // Metal storage shelf
    public static final int TILE_BARREL_BLUE = 8; // Steel barrel
    public static final int TILE_BARREL_RED = 9;  // Explosive red barrel
    public static final int TILE_WATCHTOWER = 10; // Corner watchtower with searchlight
    public static final int TILE_DOORWAY = 11;    // Interior doorway (passable)

    public int levelNumber; // 1..240
    public int operationIndex; // 0..5
    public String operationName;
    public String missionTitle;
    public int width;
    public int height;
    public int[][] tiles;
    public int[][] roomIds; // -1 = outdoor/wall, 0..N = room id
    public boolean[][] extractionPath; // true where green dashed path is drawn
    public boolean[][] explored;       // true once soldier's light has reached this tile
    public float[][] tileLight;        // 0.0 = blackout, 0.35 = dim explored, 1.0 = lit

    public float playerSpawnX;
    public float playerSpawnY;
    public float rescueX;
    public float rescueY;

    // Theme palette colors
    public int bgColor;
    public int outdoorColor;
    public int floorColorA;
    public int floorColorB;
    public int wallTopColor;
    public int wallLeftColor;
    public int wallRightColor;
    public int accentColor;

    public List<Hostage> hostages = new ArrayList<>();
    public List<Enemy> enemies = new ArrayList<>();
    public List<Pickup> pickups = new ArrayList<>();
    public List<TacticalLight> lights = new ArrayList<>();
    public List<Watchtower> watchtowers = new ArrayList<>();
    public List<GroundDecal> decals = new ArrayList<>(); // scorch/crater marks

    public boolean isWalkable(int tx, int ty) {
        if (tx < 0 || ty < 0 || tx >= width || ty >= height) return false;
        int t = tiles[ty][tx];
        return t == TILE_FLOOR || t == TILE_OUTDOOR || t == TILE_BREACH || t == TILE_GATE || t == TILE_DOORWAY;
    }

    public boolean blocksBullets(int tx, int ty) {
        if (tx < 0 || ty < 0 || tx >= width || ty >= height) return true;
        int t = tiles[ty][tx];
        return t == TILE_WALL || t == TILE_CRATE || t == TILE_SHELF
                || t == TILE_BARREL_BLUE || t == TILE_BARREL_RED || t == TILE_WATCHTOWER;
    }

    public static class Hostage {
        public int id;
        public String zoneLabel;
        public float x, y;
        public float spawnX, spawnY;
        public boolean freed;
        public boolean saved;
        public float animPhase;

        public Hostage(int id, String zoneLabel, float x, float y) {
            this.id = id;
            this.zoneLabel = zoneLabel;
            this.x = x;
            this.y = y;
            this.spawnX = x;
            this.spawnY = y;
        }
    }

    public static class Enemy {
        public static final int TYPE_GUARD = 0;
        public static final int TYPE_SCOUT = 1;
        public static final int TYPE_HEAVY = 2;
        public static final int TYPE_COMMANDER = 3;

        public int type;
        public float x, y;
        public float homeX, homeY;
        public float patrolX, patrolY;
        public boolean goingToPatrol = true;
        public float angle; // facing radians
        public int hp, maxHp;
        public float speed;
        public float fireCooldown;
        public float stunnedTimer;
        public float alertTimer; // > 0 means combat alerted
        public float sightRange;
        public int damage;
        public boolean alive = true;
        public float walkAnim;
        public float hitFlash;

        public Enemy(int type, float x, float y, float patrolX, float patrolY, int hp, float speed, float sightRange, int damage) {
            this.type = type;
            this.x = x;
            this.y = y;
            this.homeX = x;
            this.homeY = y;
            this.patrolX = patrolX;
            this.patrolY = patrolY;
            this.hp = hp;
            this.maxHp = hp;
            this.speed = speed;
            this.sightRange = sightRange;
            this.damage = damage;
            this.angle = (float) Math.atan2(patrolY - y, patrolX - x);
        }
    }

    public static class Pickup {
        public static final int TYPE_AMMO = 0;
        public static final int TYPE_MEDKIT = 1;
        public static final int TYPE_FLASH = 2;

        public int type;
        public float x, y;
        public boolean collected = false;

        public Pickup(int type, float x, float y) {
            this.type = type;
            this.x = x;
            this.y = y;
        }
    }

    public static class TacticalLight {
        public float x, y;
        public int color;
        public float radius;

        public TacticalLight(float x, float y, int color, float radius) {
            this.x = x;
            this.y = y;
            this.color = color;
            this.radius = radius;
        }
    }

    public static class Watchtower {
        public float x, y;
        public float baseAngle;
        public float sweepSpeed;

        public Watchtower(float x, float y, float baseAngle, float sweepSpeed) {
            this.x = x;
            this.y = y;
            this.baseAngle = baseAngle;
            this.sweepSpeed = sweepSpeed;
        }
    }

    public static class GroundDecal {
        public float x, y, radius;
        public int type; // 0=blast scorch crater, 1=blood/dark splatter

        public GroundDecal(float x, float y, float radius, int type) {
            this.x = x;
            this.y = y;
            this.radius = radius;
            this.type = type;
        }
    }

    public static class WeaponSpec {
        public final int id;
        public final String shortName;
        public final String fullName;
        public final int magSize;
        public final int damage;
        public final int pellets;
        public final float fireCooldown;
        public final float spread;
        public final float bulletSpeed;
        public final float reloadDuration;
        public final int tracerColor;

        public WeaponSpec(int id, String shortName, String fullName, int magSize, int damage, int pellets,
                          float fireCooldown, float spread, float bulletSpeed, float reloadDuration, int tracerColor) {
            this.id = id;
            this.shortName = shortName;
            this.fullName = fullName;
            this.magSize = magSize;
            this.damage = damage;
            this.pellets = pellets;
            this.fireCooldown = fireCooldown;
            this.spread = spread;
            this.bulletSpeed = bulletSpeed;
            this.reloadDuration = reloadDuration;
            this.tracerColor = tracerColor;
        }
    }

    public static final WeaponSpec[] WEAPONS = {
            new WeaponSpec(0, "M4A1",  "M4A1 CARBINE", 30, 30, 1, 0.14f, 0.05f, 19.5f, 1.15f, 0xFFFFBE3C),
            new WeaponSpec(1, "M870",  "M870 SHOTGUN",  8, 19, 5, 0.56f, 0.28f, 16.5f, 1.45f, 0xFFFF9028),
            new WeaponSpec(2, "MP5",   "MP5 SMG",      40, 20, 1, 0.08f, 0.09f, 18.0f, 1.05f, 0xFFFFE066),
            new WeaponSpec(3, "SR-25", "SR-25 SNIPER", 10, 92, 1, 0.68f, 0.008f, 28.0f, 1.55f, 0xFF4CE8FF)
    };
}
