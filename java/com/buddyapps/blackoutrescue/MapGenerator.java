package com.buddyapps.blackoutrescue;

import android.graphics.Color;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * Deterministic generator for 240 distinct, guaranteed-solvable offline tactical hostage rescue maps.
 */
public class MapGenerator {
    public static final int TOTAL_MAPS = 240;
    public static final int MAPS_PER_OP = 40;

    public static final String[] OPERATION_NAMES = {
            "BLACKOUT PRISON",
            "MIDNIGHT DOCKYARD",
            "SCORCHED OUTPOST",
            "ARCTIC BUNKER",
            "CYBER REFINERY",
            "OMEGA CITADEL"
    };

    private static final String[] CODE_ADJECTIVES = {
            "BLACKOUT", "SILENT", "IRON", "SHADOW", "NIGHTFALL", "PHANTOM", "CRIMSON", "VANGUARD",
            "GHOST", "STEALTH", "APEX", "VIPER", "COBALT", "FROST", "NOVA", "TITAN",
            "ZERO", "EMBER", "DELTA", "FALCON", "RAVEN", "BREACH", "PULSE", "OMEGA"
    };

    private static final String[] CODE_NOUNS = {
            "RESCUE", "SECTOR", "COMPOUND", "BLOCK", "GATE", "WING", "YARD", "VAULT",
            "ANNEX", "BUNKER", "LOCKDOWN", "DEPOT", "CORRIDOR", "TOWER", "PERIMETER", "CORE",
            "WARD", "STRIKE", "OUTPOST", "CITADEL", "TERMINAL", "STRONGHOLD", "CELLS", "EXTRACTION"
    };

    private static class Room {
        int x1, y1, x2, y2; // interior walkable bounds (inclusive)
        int id;
        Room(int id, int x1, int y1, int x2, int y2) {
            this.id = id;
            this.x1 = x1;
            this.y1 = y1;
            this.x2 = x2;
            this.y2 = y2;
        }
        int cx() { return (x1 + x2) / 2; }
        int cy() { return (y1 + y2) / 2; }
        int area() { return (x2 - x1 + 1) * (y2 - y1 + 1); }
    }

    public static int getOperationIndex(int level) {
        int idx = (Math.max(1, Math.min(TOTAL_MAPS, level)) - 1) / MAPS_PER_OP;
        return Math.max(0, Math.min(OPERATION_NAMES.length - 1, idx));
    }

    public static String getOperationName(int level) {
        return OPERATION_NAMES[getOperationIndex(level)];
    }

    public static String getMissionCodeName(int level) {
        if (level == 1) return "BLACKOUT - HOSTAGE RESCUE";
        Random r = new Random(level * 104729L + 31L);
        String adj = CODE_ADJECTIVES[r.nextInt(CODE_ADJECTIVES.length)];
        String noun = CODE_NOUNS[r.nextInt(CODE_NOUNS.length)];
        return adj + " " + noun;
    }

    public static int getHostageCountForLevel(int level) {
        if (level == 1) return 6;
        if (level <= 20) return 5 + (level % 3); // 5..7
        if (level <= 80) return 6 + (level % 3); // 6..8
        if (level <= 160) return 7 + (level % 3); // 7..9
        return 8 + (level % 3); // 8..10
    }

    public static LevelData generate(int level) {
        level = Math.max(1, Math.min(TOTAL_MAPS, level));
        Random rng = new Random(level * 7919L + 987654321L);

        LevelData ld = new LevelData();
        ld.levelNumber = level;
        ld.operationIndex = getOperationIndex(level);
        ld.operationName = OPERATION_NAMES[ld.operationIndex];
        ld.missionTitle = "MISSION " + String.format("%03d", level) + ": " + getMissionCodeName(level);

        applyThemePalette(ld, ld.operationIndex);

        // Large tactical compounds (28x28 up to 42x42) for deep 5-10 minute missions
        int sizeBoost = (level - 1) / 18; // 0..13
        int w = 28 + Math.min(14, sizeBoost) + (level % 2);
        int h = 28 + Math.min(14, sizeBoost) + ((level / 2) % 2);
        if (w > 42) w = 42;
        if (h > 42) h = 42;
        ld.width = w;
        ld.height = h;
        ld.tiles = new int[h][w];
        ld.roomIds = new int[h][w];
        ld.extractionPath = new boolean[h][w];
        ld.explored = new boolean[h][w];
        ld.tileLight = new float[h][w];

        for (int y = 0; y < h; y++) {
            Arrays.fill(ld.tiles[y], LevelData.TILE_FLOOR);
            Arrays.fill(ld.roomIds[y], -1);
        }

        // 1. Outer perimeter: 1-tile outdoor strip, then fence at ring 1
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (x == 0 || y == 0 || x == w - 1 || y == h - 1) {
                    ld.tiles[y][x] = LevelData.TILE_OUTDOOR;
                } else if (x == 1 || y == 1 || x == w - 2 || y == h - 2) {
                    ld.tiles[y][x] = LevelData.TILE_FENCE;
                }
            }
        }

        // Corner watchtowers at fence corners
        int[][] towers = {{1, 1}, {w - 2, 1}, {1, h - 2}, {w - 2, h - 2}};
        float[] baseAngles = {(float) (Math.PI * 0.25), (float) (Math.PI * 0.75), (float) (-Math.PI * 0.25), (float) (-Math.PI * 0.75)};
        for (int i = 0; i < 4; i++) {
            int tx = towers[i][0];
            int ty = towers[i][1];
            ld.tiles[ty][tx] = LevelData.TILE_WATCHTOWER;
            ld.watchtowers.add(new LevelData.Watchtower(tx + 0.5f, ty + 0.5f, baseAngles[i], 0.55f + (i % 2) * 0.2f));
        }

        // Interior compound courtyard & building bounds: [3..w-4] x [3..h-4], with ring 2 as courtyard outdoor strip
        for (int y = 2; y <= h - 3; y++) {
            for (int x = 2; x <= w - 3; x++) {
                if (x == 2 || y == 2 || x == w - 3 || y == h - 3) {
                    ld.tiles[y][x] = LevelData.TILE_OUTDOOR;
                }
            }
        }

        // Compound outer concrete wall at ring 3..w-4
        int bx1 = 3, by1 = 3, bx2 = w - 4, by2 = h - 4;
        for (int x = bx1; x <= bx2; x++) {
            ld.tiles[by1][x] = LevelData.TILE_WALL;
            ld.tiles[by2][x] = LevelData.TILE_WALL;
        }
        for (int y = by1; y <= by2; y++) {
            ld.tiles[y][bx1] = LevelData.TILE_WALL;
            ld.tiles[y][bx2] = LevelData.TILE_WALL;
        }

        // 2. Partition interior [bx1+1..bx2-1] x [by1+1..by2-1] via BSP into tactical rooms
        List<Room> rooms = new ArrayList<>();
        Room root = new Room(0, bx1 + 1, by1 + 1, bx2 - 1, by2 - 1);
        splitRoom(root, rooms, rng, ld, 0);

        for (Room rm : rooms) {
            for (int y = rm.y1; y <= rm.y2; y++) {
                for (int x = rm.x1; x <= rm.x2; x++) {
                    ld.roomIds[y][x] = rm.id;
                }
            }
        }

        // 3. Pick Entrance Gate & Rescue Point along one of the 4 sides (varied per level!)
        int gateSide = level % 4; // 0=bottom, 1=left, 2=top, 3=right
        int gateX, gateY, fenceGateX, fenceGateY;
        if (gateSide == 0) {
            gateX = bx1 + 2 + rng.nextInt(Math.max(1, bx2 - bx1 - 3));
            gateY = by2;
            fenceGateX = gateX;
            fenceGateY = h - 2;
            ld.playerSpawnX = gateX + 0.5f;
            ld.playerSpawnY = gateY + 1.5f;
            ld.rescueX = gateX + 0.5f;
            ld.rescueY = gateY + 1.5f;
        } else if (gateSide == 1) {
            gateX = bx1;
            gateY = by1 + 2 + rng.nextInt(Math.max(1, by2 - by1 - 3));
            fenceGateX = 1;
            fenceGateY = gateY;
            ld.playerSpawnX = gateX - 0.5f;
            ld.playerSpawnY = gateY + 0.5f;
            ld.rescueX = gateX - 0.5f;
            ld.rescueY = gateY + 0.5f;
        } else if (gateSide == 2) {
            gateX = bx1 + 2 + rng.nextInt(Math.max(1, bx2 - bx1 - 3));
            gateY = by1;
            fenceGateX = gateX;
            fenceGateY = 1;
            ld.playerSpawnX = gateX + 0.5f;
            ld.playerSpawnY = gateY - 0.5f;
            ld.rescueX = gateX + 0.5f;
            ld.rescueY = gateY - 0.5f;
        } else {
            gateX = bx2;
            gateY = by1 + 2 + rng.nextInt(Math.max(1, by2 - by1 - 3));
            fenceGateX = w - 2;
            fenceGateY = gateY;
            ld.playerSpawnX = gateX + 1.5f;
            ld.playerSpawnY = gateY + 0.5f;
            ld.rescueX = gateX + 1.5f;
            ld.rescueY = gateY + 0.5f;
        }

        ld.tiles[gateY][gateX] = LevelData.TILE_BREACH;
        ld.tiles[fenceGateY][fenceGateX] = LevelData.TILE_GATE;
        // Also open a secondary breach on another side of the building for flanking!
        int secSide = (gateSide + 2) % 4;
        if (secSide == 0) ld.tiles[by2][(bx1 + bx2) / 2] = LevelData.TILE_BREACH;
        else if (secSide == 1) ld.tiles[(by1 + by2) / 2][bx1] = LevelData.TILE_BREACH;
        else if (secSide == 2) ld.tiles[by1][(bx1 + bx2) / 2] = LevelData.TILE_BREACH;
        else ld.tiles[(by1 + by2) / 2][bx2] = LevelData.TILE_BREACH;

        // Place green tactical light at Rescue Point & warm lights at outer gate
        ld.lights.add(new LevelData.TacticalLight(ld.rescueX, ld.rescueY, Color.rgb(40, 255, 130), 3.6f));
        ld.lights.add(new LevelData.TacticalLight(fenceGateX + 0.5f, fenceGateY + 0.5f, Color.rgb(255, 130, 50), 2.8f));

        // 4. Carve doors & breaches between adjacent rooms + ensure 100% BFS connectivity!
        ensureFullConnectivity(ld, (int) ld.rescueX, (int) ld.rescueY, rng);

        // 5. Place Hostages in distinct farthest/interior rooms
        int targetHostages = Math.min(rooms.size(), getHostageCountForLevel(level));
        if (targetHostages < 1) targetHostages = 1;

        // Sort rooms by distance from rescue point (descending) so hostages sit deep inside zones
        List<Room> sortedRooms = new ArrayList<>(rooms);
        sortedRooms.sort((a, b) -> {
            double da = Math.hypot(a.cx() - ld.rescueX, a.cy() - ld.rescueY);
            double db = Math.hypot(b.cx() - ld.rescueX, b.cy() - ld.rescueY);
            return Double.compare(db, da);
        });

        char zoneChar = 'A';
        for (int i = 0; i < targetHostages; i++) {
            Room rm = sortedRooms.get(i % sortedRooms.size());
            int hx = rm.cx();
            int hy = rm.cy();
            // Ensure tile is clear floor
            ld.tiles[hy][hx] = LevelData.TILE_FLOOR;
            String label = "ZONE " + (char) (zoneChar + i) + ": HOSTAGE";
            ld.hostages.add(new LevelData.Hostage(i, label, hx + 0.5f, hy + 0.5f));
            // Red alert tactical light in hostage room
            ld.lights.add(new LevelData.TacticalLight(hx + 0.5f, hy + 0.5f, Color.rgb(255, 55, 55), 3.0f));
        }

        // 6. Place tactical cover (crates, shelves, barrels) inside rooms without blocking doorways or hostages
        placeTacticalProps(ld, rooms, rng);

        // 7. Re-verify connectivity after prop placement (just in case!) and trace extraction paths
        ensureFullConnectivity(ld, (int) ld.rescueX, (int) ld.rescueY, rng);
        buildExtractionPaths(ld);

        // 8. Spawn Enemy Guards with patrol routes
        spawnEnemies(ld, rooms, rng, level);

        // 9. Spawn tactical pickups (Ammo & Medkits)
        spawnPickups(ld, rooms, rng);

        return ld;
    }

    private static void applyThemePalette(LevelData ld, int op) {
        switch (op) {
            case 0: // BLACKOUT PRISON (matches reference image)
                ld.bgColor = Color.rgb(12, 20, 30);
                ld.outdoorColor = Color.rgb(34, 42, 52);
                ld.floorColorA = Color.rgb(58, 66, 76);
                ld.floorColorB = Color.rgb(50, 58, 68);
                ld.wallTopColor = Color.rgb(112, 122, 134);
                ld.wallLeftColor = Color.rgb(74, 82, 92);
                ld.wallRightColor = Color.rgb(52, 59, 68);
                ld.accentColor = Color.rgb(53, 215, 255);
                break;
            case 1: // MIDNIGHT DOCKYARD
                ld.bgColor = Color.rgb(8, 19, 28);
                ld.outdoorColor = Color.rgb(24, 39, 52);
                ld.floorColorA = Color.rgb(45, 64, 78);
                ld.floorColorB = Color.rgb(38, 56, 70);
                ld.wallTopColor = Color.rgb(86, 118, 138);
                ld.wallLeftColor = Color.rgb(52, 80, 98);
                ld.wallRightColor = Color.rgb(36, 58, 74);
                ld.accentColor = Color.rgb(45, 240, 215);
                break;
            case 2: // SCORCHED OUTPOST
                ld.bgColor = Color.rgb(22, 17, 14);
                ld.outdoorColor = Color.rgb(56, 46, 36);
                ld.floorColorA = Color.rgb(82, 70, 56);
                ld.floorColorB = Color.rgb(72, 61, 48);
                ld.wallTopColor = Color.rgb(138, 118, 94);
                ld.wallLeftColor = Color.rgb(98, 82, 64);
                ld.wallRightColor = Color.rgb(70, 58, 44);
                ld.accentColor = Color.rgb(255, 175, 60);
                break;
            case 3: // ARCTIC BUNKER
                ld.bgColor = Color.rgb(14, 24, 36);
                ld.outdoorColor = Color.rgb(66, 82, 98);
                ld.floorColorA = Color.rgb(78, 92, 108);
                ld.floorColorB = Color.rgb(68, 82, 96);
                ld.wallTopColor = Color.rgb(146, 166, 184);
                ld.wallLeftColor = Color.rgb(94, 112, 130);
                ld.wallRightColor = Color.rgb(66, 80, 96);
                ld.accentColor = Color.rgb(110, 230, 255);
                break;
            case 4: // CYBER REFINERY
                ld.bgColor = Color.rgb(12, 16, 22);
                ld.outdoorColor = Color.rgb(28, 34, 42);
                ld.floorColorA = Color.rgb(46, 56, 62);
                ld.floorColorB = Color.rgb(38, 48, 54);
                ld.wallTopColor = Color.rgb(90, 106, 114);
                ld.wallLeftColor = Color.rgb(56, 68, 76);
                ld.wallRightColor = Color.rgb(40, 48, 54);
                ld.accentColor = Color.rgb(70, 255, 150);
                break;
            default: // OMEGA CITADEL
                ld.bgColor = Color.rgb(18, 12, 24);
                ld.outdoorColor = Color.rgb(38, 30, 48);
                ld.floorColorA = Color.rgb(56, 48, 68);
                ld.floorColorB = Color.rgb(48, 40, 60);
                ld.wallTopColor = Color.rgb(112, 96, 132);
                ld.wallLeftColor = Color.rgb(74, 60, 92);
                ld.wallRightColor = Color.rgb(52, 42, 66);
                ld.accentColor = Color.rgb(255, 85, 145);
                break;
        }
    }

    private static void splitRoom(Room r, List<Room> out, Random rng, LevelData ld, int depth) {
        int rw = r.x2 - r.x1 + 1;
        int rh = r.y2 - r.y1 + 1;
        boolean canSplitH = rh >= 7;
        boolean canSplitV = rw >= 7;

        if ((!canSplitH && !canSplitV) || depth >= 5 || (rw * rh <= 20 && depth >= 3)) {
            r.id = out.size();
            out.add(r);
            return;
        }

        boolean splitVert;
        if (canSplitV && canSplitH) {
            splitVert = rw > rh ? true : (rh > rw ? false : rng.nextBoolean());
        } else {
            splitVert = canSplitV;
        }

        if (splitVert) {
            int minX = r.x1 + 3;
            int maxX = r.x2 - 3;
            if (minX > maxX) {
                r.id = out.size();
                out.add(r);
                return;
            }
            int wx = minX + rng.nextInt(maxX - minX + 1);
            for (int y = r.y1; y <= r.y2; y++) {
                ld.tiles[y][wx] = LevelData.TILE_WALL;
            }
            // Carve 1 or 2 doorways/breaches in this wall
            int doorY = r.y1 + 1 + rng.nextInt(Math.max(1, rh - 2));
            ld.tiles[doorY][wx] = rng.nextBoolean() ? LevelData.TILE_DOORWAY : LevelData.TILE_BREACH;
            if (rh >= 7 && rng.nextInt(3) == 0) {
                int doorY2 = r.y1 + rng.nextInt(rh);
                ld.tiles[doorY2][wx] = LevelData.TILE_BREACH;
            }
            splitRoom(new Room(0, r.x1, r.y1, wx - 1, r.y2), out, rng, ld, depth + 1);
            splitRoom(new Room(0, wx + 1, r.y1, r.x2, r.y2), out, rng, ld, depth + 1);
        } else {
            int minY = r.y1 + 3;
            int maxY = r.y2 - 3;
            if (minY > maxY) {
                r.id = out.size();
                out.add(r);
                return;
            }
            int wy = minY + rng.nextInt(maxY - minY + 1);
            for (int x = r.x1; x <= r.x2; x++) {
                ld.tiles[wy][x] = LevelData.TILE_WALL;
            }
            int doorX = r.x1 + 1 + rng.nextInt(Math.max(1, rw - 2));
            ld.tiles[wy][doorX] = rng.nextBoolean() ? LevelData.TILE_DOORWAY : LevelData.TILE_BREACH;
            if (rw >= 7 && rng.nextInt(3) == 0) {
                int doorX2 = r.x1 + rng.nextInt(rw);
                ld.tiles[wy][doorX2] = LevelData.TILE_BREACH;
            }
            splitRoom(new Room(0, r.x1, r.y1, r.x2, wy - 1), out, rng, ld, depth + 1);
            splitRoom(new Room(0, r.x1, wy + 1, r.x2, r.y2), out, rng, ld, depth + 1);
        }
    }

    private static void ensureFullConnectivity(LevelData ld, int startX, int startY, Random rng) {
        int w = ld.width, h = ld.height;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int attempt = 0; attempt < 80; attempt++) {
            boolean[][] vis = new boolean[h][w];
            ArrayDeque<int[]> q = new ArrayDeque<>();
            if (ld.isWalkable(startX, startY)) {
                vis[startY][startX] = true;
                q.add(new int[]{startX, startY});
            }
            while (!q.isEmpty()) {
                int[] cur = q.poll();
                for (int[] d : dirs) {
                    int nx = cur[0] + d[0];
                    int ny = cur[1] + d[1];
                    if (nx >= 0 && ny >= 0 && nx < w && ny < h && !vis[ny][nx] && ld.isWalkable(nx, ny)) {
                        vis[ny][nx] = true;
                        q.add(new int[]{nx, ny});
                    }
                }
            }

            // Find any unvisited floor tile inside compound
            int targetX = -1, targetY = -1;
            for (int y = 3; y <= h - 4 && targetX == -1; y++) {
                for (int x = 3; x <= w - 4; x++) {
                    if (ld.tiles[y][x] == LevelData.TILE_FLOOR && !vis[y][x]) {
                        targetX = x;
                        targetY = y;
                        break;
                    }
                }
            }
            if (targetX == -1) return; // Everything connected!

            // Find a wall between a visited tile and an unvisited floor tile and breach it
            boolean breached = false;
            for (int y = 3; y <= h - 4 && !breached; y++) {
                for (int x = 3; x <= w - 4 && !breached; x++) {
                    if (ld.tiles[y][x] == LevelData.TILE_WALL) {
                        boolean lr = (vis[y][x - 1] && ld.isWalkable(x + 1, y) && !vis[y][x + 1])
                                || (vis[y][x + 1] && ld.isWalkable(x - 1, y) && !vis[y][x - 1]);
                        boolean ud = (vis[y - 1][x] && ld.isWalkable(x, y + 1) && !vis[y + 1][x])
                                || (vis[y + 1][x] && ld.isWalkable(x, y - 1) && !vis[y - 1][x]);
                        if (lr || ud) {
                            ld.tiles[y][x] = LevelData.TILE_BREACH;
                            breached = true;
                        }
                    }
                }
            }
            if (!breached) {
                // Force clear a path step from target toward start
                ld.tiles[targetY][targetX] = LevelData.TILE_FLOOR;
                if (targetX > 3 && ld.tiles[targetY][targetX - 1] == LevelData.TILE_WALL) {
                    ld.tiles[targetY][targetX - 1] = LevelData.TILE_BREACH;
                } else if (targetY > 3 && ld.tiles[targetY - 1][targetX] == LevelData.TILE_WALL) {
                    ld.tiles[targetY - 1][targetX] = LevelData.TILE_BREACH;
                }
            }
        }
    }

    private static void placeTacticalProps(LevelData ld, List<Room> rooms, Random rng) {
        // Place corner crates/barrels/shelves inside rooms (never on doorways or hostage tiles)
        for (Room rm : rooms) {
            if (rm.area() < 9) continue;
            int props = 1 + rng.nextInt(Math.min(4, rm.area() / 5));
            for (int p = 0; p < props; p++) {
                int px = rm.x1 + rng.nextInt(rm.x2 - rm.x1 + 1);
                int py = rm.y1 + rng.nextInt(rm.y2 - rm.y1 + 1);
                if (ld.tiles[py][px] != LevelData.TILE_FLOOR) continue;
                if (isNearHostageOrDoor(ld, px, py)) continue;
                int roll = rng.nextInt(10);
                if (roll < 4) ld.tiles[py][px] = LevelData.TILE_CRATE;
                else if (roll < 6) ld.tiles[py][px] = LevelData.TILE_SHELF;
                else if (roll < 8) ld.tiles[py][px] = LevelData.TILE_BARREL_BLUE;
                else ld.tiles[py][px] = LevelData.TILE_BARREL_RED;
            }
            // Add occasional green or amber tactical wall light in corridors/rooms
            if (rng.nextInt(3) == 0) {
                int col = rng.nextBoolean() ? Color.rgb(60, 235, 130) : Color.rgb(255, 195, 80);
                ld.lights.add(new LevelData.TacticalLight(rm.cx() + 0.5f, rm.cy() + 0.5f, col, 2.5f));
            }
        }

        // Outdoor courtyard crates near fence corners
        for (int i = 0; i < 4 + rng.nextInt(5); i++) {
            int cx = 2 + rng.nextInt(ld.width - 4);
            int cy = 2 + rng.nextInt(ld.height - 4);
            if (ld.tiles[cy][cx] == LevelData.TILE_OUTDOOR
                    && Math.hypot(cx + 0.5f - ld.rescueX, cy + 0.5f - ld.rescueY) > 2.5) {
                ld.tiles[cy][cx] = rng.nextInt(3) == 0 ? LevelData.TILE_BARREL_RED : LevelData.TILE_CRATE;
            }
        }
    }

    private static boolean isNearHostageOrDoor(LevelData ld, int px, int py) {
        for (LevelData.Hostage h : ld.hostages) {
            if (Math.abs((int) h.x - px) <= 1 && Math.abs((int) h.y - py) <= 1) return true;
        }
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : dirs) {
            int t = ld.tiles[py + d[1]][px + d[0]];
            if (t == LevelData.TILE_DOORWAY || t == LevelData.TILE_BREACH || t == LevelData.TILE_GATE) {
                return true;
            }
        }
        return false;
    }

    private static void buildExtractionPaths(LevelData ld) {
        int w = ld.width, h = ld.height;
        int rx = (int) ld.rescueX;
        int ry = (int) ld.rescueY;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

        for (LevelData.Hostage host : ld.hostages) {
            int sx = (int) host.x;
            int sy = (int) host.y;
            int[][] prevX = new int[h][w];
            int[][] prevY = new int[h][w];
            for (int y = 0; y < h; y++) {
                Arrays.fill(prevX[y], -1);
                Arrays.fill(prevY[y], -1);
            }
            boolean[][] vis = new boolean[h][w];
            ArrayDeque<int[]> q = new ArrayDeque<>();
            vis[sy][sx] = true;
            q.add(new int[]{sx, sy});

            boolean found = false;
            while (!q.isEmpty() && !found) {
                int[] cur = q.poll();
                if (cur[0] == rx && cur[1] == ry) {
                    found = true;
                    break;
                }
                for (int[] d : dirs) {
                    int nx = cur[0] + d[0];
                    int ny = cur[1] + d[1];
                    if (nx >= 0 && ny >= 0 && nx < w && ny < h && !vis[ny][nx] && ld.isWalkable(nx, ny)) {
                        vis[ny][nx] = true;
                        prevX[ny][nx] = cur[0];
                        prevY[ny][nx] = cur[1];
                        q.add(new int[]{nx, ny});
                    }
                }
            }
            if (found) {
                int cx = rx, cy = ry;
                while (cx != -1 && cy != -1) {
                    ld.extractionPath[cy][cx] = true;
                    int px = prevX[cy][cx];
                    int py = prevY[cy][cx];
                    cx = px;
                    cy = py;
                }
            }
        }
    }

    private static void spawnEnemies(LevelData ld, List<Room> rooms, Random rng, int level) {
        // Heavy defender presence (24 to 58 defenders) for deep 5-10 min tactical combat
        int desired = 24 + (level / 7) + rng.nextInt(5);
        if (desired > 58) desired = 58;

        int placed = 0;
        // 1. Guarantee dedicated defenders guarding every hostage zone
        for (LevelData.Hostage host : ld.hostages) {
            int hx = (int) host.x;
            int hy = (int) host.y;
            for (int g = 0; g < 2 && placed < desired; g++) {
                int gx = Math.max(4, Math.min(ld.width - 5, hx + rng.nextInt(5) - 2));
                int gy = Math.max(4, Math.min(ld.height - 5, hy + rng.nextInt(5) - 2));
                if (!ld.isWalkable(gx, gy)) continue;
                if (Math.hypot(gx + 0.5f - ld.playerSpawnX, gy + 0.5f - ld.playerSpawnY) < 5.0f) continue;
                int type = (g == 1 && level >= 5) ? LevelData.Enemy.TYPE_HEAVY : LevelData.Enemy.TYPE_GUARD;
                ld.enemies.add(makeEnemy(type, gx + 0.5f, gy + 0.5f, hx + 0.5f, hy + 0.5f, level));
                placed++;
            }
        }

        // 2. Fill remaining rooms & courtyard perimeter patrols
        for (int attempt = 0; attempt < desired * 8 && placed < desired; attempt++) {
            Room rm = rooms.get(rng.nextInt(rooms.size()));
            int gx = rm.x1 + rng.nextInt(rm.x2 - rm.x1 + 1);
            int gy = rm.y1 + rng.nextInt(rm.y2 - rm.y1 + 1);
            if (!ld.isWalkable(gx, gy)) continue;
            if (Math.hypot(gx + 0.5f - ld.playerSpawnX, gy + 0.5f - ld.playerSpawnY) < 5.5f) continue;

            int px = rm.x1 + rng.nextInt(rm.x2 - rm.x1 + 1);
            int py = rm.y1 + rng.nextInt(rm.y2 - rm.y1 + 1);
            if (!ld.isWalkable(px, py)) {
                px = gx;
                py = gy;
            }

            int type = LevelData.Enemy.TYPE_GUARD;
            int roll = rng.nextInt(100);
            if (level >= 3 && roll < 26) type = LevelData.Enemy.TYPE_SCOUT;
            if (level >= 8 && roll >= 72) type = LevelData.Enemy.TYPE_HEAVY;
            if (level >= 25 && roll >= 90) type = LevelData.Enemy.TYPE_COMMANDER;

            ld.enemies.add(makeEnemy(type, gx + 0.5f, gy + 0.5f, px + 0.5f, py + 0.5f, level));
            placed++;
        }
    }

    private static LevelData.Enemy makeEnemy(int type, float x, float y, float px, float py, int level) {
        int hp = 52 + (level / 7);
        float spd = 2.0f;
        float sight = 6.5f;
        int dmg = 8 + (level / 40);
        if (type == LevelData.Enemy.TYPE_SCOUT) {
            hp = (int) (hp * 0.85f);
            spd = 2.85f;
            sight = 7.4f;
        } else if (type == LevelData.Enemy.TYPE_HEAVY) {
            hp = (int) (hp * 1.85f);
            spd = 1.55f;
            dmg += 4;
        } else if (type == LevelData.Enemy.TYPE_COMMANDER) {
            hp = (int) (hp * 2.25f);
            spd = 2.15f;
            sight = 7.8f;
            dmg += 6;
        }
        return new LevelData.Enemy(type, x, y, px, py, hp, spd, sight, dmg);
    }

    private static void spawnPickups(LevelData ld, List<Room> rooms, Random rng) {
        // Generous health boxes (medkits), bullet crates (ammo), and flashbangs scattered across the compound
        int ammoCount = 12 + rng.nextInt(7);   // 12..18 ammo crates
        int medCount = 10 + rng.nextInt(7);    // 10..16 health boxes
        int flashCount = 4 + rng.nextInt(3);   // 4..6 flashbangs

        int total = ammoCount + medCount + flashCount;
        for (int i = 0; i < total; i++) {
            Room rm = rooms.get(rng.nextInt(rooms.size()));
            int px = rm.x1 + rng.nextInt(rm.x2 - rm.x1 + 1);
            int py = rm.y1 + rng.nextInt(rm.y2 - rm.y1 + 1);
            if (!ld.isWalkable(px, py)) continue;
            int type = i < ammoCount ? LevelData.Pickup.TYPE_AMMO
                    : (i < ammoCount + medCount ? LevelData.Pickup.TYPE_MEDKIT : LevelData.Pickup.TYPE_FLASH);
            ld.pickups.add(new LevelData.Pickup(type, px + 0.5f, py + 0.5f));
        }

        // Also drop 2 medkits & 2 ammo crates near the outer entrance/courtyard so player sees supplies right away
        for (int i = 0; i < 4; i++) {
            int cx = 2 + rng.nextInt(ld.width - 4);
            int cy = 2 + rng.nextInt(ld.height - 4);
            if (ld.tiles[cy][cx] == LevelData.TILE_OUTDOOR && ld.isWalkable(cx, cy)) {
                int type = (i % 2 == 0) ? LevelData.Pickup.TYPE_MEDKIT : LevelData.Pickup.TYPE_AMMO;
                ld.pickups.add(new LevelData.Pickup(type, cx + 0.5f, cy + 0.5f));
            }
        }
    }
}
