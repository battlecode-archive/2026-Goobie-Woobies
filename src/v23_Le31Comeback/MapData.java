package v23_Le31Comeback;

import battlecode.common.*;
import v23_Le31Comeback.Fast.FastIterableLocSet;

import java.util.HashMap;

public class MapData {
    final static int SEEN_BIT = 1;
    final static int CHEESE_MINE_BIT = 2;
    final static int WALL_BIT = 4;
    final static int DIRT_BIT = 8;

    static int[][] map;

    // Cache of known cheese mines - avoids O(W*H) scan
    // Uses FastIterableLocSet for efficient iteration over MapLocations
    static final FastIterableLocSet knownCheeseMines = new FastIterableLocSet(100);
    private static boolean knownCheeseMinesNeedsUpdate = false;
    // cheese mines that get blacklisted, so we don't keep trying to explore to them
    static final HashMap<MapLocation, Integer> exploreBlacklistCheeseMines = new HashMap<MapLocation, Integer>();

    // Cheese mines on "our side" vs "enemy side" of symmetry line
    private static final FastIterableLocSet friendlySidedCheeseMines = new FastIterableLocSet(100);
    private static final FastIterableLocSet enemySidedCheeseMines = new FastIterableLocSet(100);

    public static void init() {
        map = new int[Robot.W][Robot.H];
    }

    public static void updateMapInfos() throws GameActionException {
        MapInfo[] infos = Robot.rc.senseNearbyMapInfos();

        for (MapInfo info : infos) {
            MapLocation loc = info.getMapLocation();
            int x = loc.x;
            int y = loc.y;

            if (info.hasCheeseMine()) {
                // Check seen bit and add to buffer BEFORE setting seen bit
                if (!hasSeen(loc)) {
                    Debug.addIndicatorString("POI: " + info.getMapLocation());
                    CommsSqueak.addMineToPendingBuffer(loc);
                }

                addCheeseMineToCache(loc);

                MapLocation symLoc = null;
                // add symmetric loc too if we know symmetry locally
                if (SymmetryManager.isSymmetryDetermined()) {
                    symLoc = SymmetryManager.getSymmetric(loc);
                    if (symLoc != null && !hasCheeseMine(symLoc)) {
                        addCheeseMineToCache(symLoc);
                    }
                }

                // Populate friendly/enemy sided structures if symmetry is known globally
                if (SymmetryManager.isSymmetryDetermined() && CommsArray.isSymmetryGloballyKnown()
                        && CommsArray.isCheeseMinesRewritten()) {
                    CommsArray.addToSidedCheeseMines(loc);
                    if (symLoc != null) {
                        CommsArray.addToSidedCheeseMines(symLoc);
                    }
                }

                // Add symmetric location to buffer if first time seeing original location
                if (!hasSeen(loc)) {
                    CommsSqueak.addMineToPendingBuffer(symLoc); // TODO: determine if we should do this or not
                }

                // Rat king writes to shared array
                if (Robot.rc.getType().isRatKingType()) {
                    if (SymmetryManager.isSymmetryDetermined() && CommsArray.isSymmetryGloballyKnown()
                            && !CommsArray.isCheeseMinesRewritten()) {
                        if (symLoc != null) {
                            if (!CommsArray.isLocationInSharedArray(loc)) {
                                CommsArray.writeCheeseMineToSharedArray(loc);
                            }
                            if (!CommsArray.isLocationInSharedArray(symLoc)) {
                                CommsArray.writeCheeseMineToSharedArray(symLoc);
                            }
                        } else {
                            if (!CommsArray.isLocationInSharedArray(loc)) {
                                CommsArray.writeCheeseMineToSharedArray(loc);
                            }
                        }
                    } else {
                        if (!CommsArray.isLocationInSharedArray(loc)) {
                            CommsArray.writeCheeseMineToSharedArray(loc);
                        }
                    }
                }
            }

            // Set seen bit AFTER processing cheese mine (so addMineToPendingBuffer can
            // check it)
            map[x][y] |= SEEN_BIT;

            if (info.isWall()) {
                map[x][y] |= WALL_BIT;
            }

            int d = map[x][y] & DIRT_BIT;
            if (info.isDirt()) {
                if (d == 0) {
                    map[x][y] |= DIRT_BIT;
                }
            } else {
                if (d != 0) {
                    map[x][y] &= ~DIRT_BIT;
                }
            }
        }
    }

    public static boolean hasSeen(MapLocation loc) {
        return (map[loc.x][loc.y] & SEEN_BIT) != 0;
    }

    public static boolean hasCheeseMine(MapLocation loc) {
        return (map[loc.x][loc.y] & CHEESE_MINE_BIT) != 0;
    }

    public static int getKnownCheeseMinesCount() {
        return knownCheeseMines.size;
    }

    public static void addCheeseMineToCache(MapLocation loc) {
        int x = loc.x;
        int y = loc.y;

        // Bounds check to prevent ArrayIndexOutOfBoundsException
        if (x < 0 || x >= map.length || y < 0 || y >= map[0].length) {
            Debug.println("ERROR: Invalid location coordinates: " + loc + " (map size: " + map.length + "x"
                    + (map.length > 0 ? map[0].length : 0) + ")");
            return;
        }

        if ((map[x][y] & CHEESE_MINE_BIT) == 0) {
            map[x][y] |= CHEESE_MINE_BIT | SEEN_BIT;
            // Add to FastIterableLocSet cache
            knownCheeseMines.add(loc);
            knownCheeseMinesNeedsUpdate = true; // Mark that array needs updating
        }
    }

    public static MapLocation getClosestCheeseMine(MapLocation from) {
        if (knownCheeseMines.size == 0)
            return null;

        // Update the iterable array if we've added new locations
        if (knownCheeseMinesNeedsUpdate) {
            knownCheeseMines.updateIterable();
            knownCheeseMinesNeedsUpdate = false;
        }

        MapLocation closest = null;
        int minDist = Integer.MAX_VALUE;

        // Iterate through the MapLocation array (fast, no decoding needed)
        for (int i = 0; i < knownCheeseMines.size; i++) {
            MapLocation mineLoc = knownCheeseMines.locs[i];
            if (mineLoc == null)
                continue; // Skip null entries

            int dist = Util.chebyshevDistanceTo(from, mineLoc);
            if (dist < minDist) {
                minDist = dist;
                closest = mineLoc;
            }
        }

        return closest;
    }

    public static MapLocation getCheeseMineRally(MapLocation from) throws GameActionException {
        if (knownCheeseMines.size == 0)
            return null;

        MapLocation[] kings = CommsArray.getRatKings();

        MapLocation closest = null;
        int minDist = Constants.INF;

        knownCheeseMines.updateIterable();
        for (int i = 0; i < knownCheeseMines.size; i++) {
            MapLocation mineLoc = knownCheeseMines.locs[i];
            if (mineLoc == null)
                continue;

            if (hasRatKing(mineLoc, kings))
                continue;

            int dist = Util.chebyshevDistanceTo(from, mineLoc);
            if (dist < minDist) {
                minDist = dist;
                closest = mineLoc;
            }
        }

        return closest;
    }

    static boolean hasRatKing(MapLocation mine, MapLocation[] kings) {
        if (kings == null)
            return false;

        for (int i = 0; i < kings.length; i++) {
            MapLocation king = kings[i];
            if (king == null)
                continue;

            if (king.equals(mine))
                return true;
        }
        return false;
    }

    public static MapLocation getClosestNonBlacklistedCheeseMine(MapLocation from) {
        if (knownCheeseMines.size == 0)
            return null;

        if (knownCheeseMinesNeedsUpdate) {
            knownCheeseMines.updateIterable();
            knownCheeseMinesNeedsUpdate = false;
        }

        int currentRound = Robot.rc.getRoundNum();
        MapLocation closest = null;
        int minDist = Integer.MAX_VALUE;

        for (int i = 0; i < knownCheeseMines.size; i++) {
            MapLocation mineLoc = knownCheeseMines.locs[i];
            if (mineLoc == null)
                continue;

            if (!hasCheeseMine(mineLoc)) {
                Debug.println("ERROR: Location " + mineLoc + " in knownCheeseMines but hasCheeseMine() returns false!");
                continue;
            }

            Integer blacklistUntilRound = exploreBlacklistCheeseMines.get(mineLoc);
            if (blacklistUntilRound != null) {
                if (currentRound >= blacklistUntilRound) {
                    exploreBlacklistCheeseMines.remove(mineLoc);
                } else {
                    continue;
                }
            }

            int dist = Util.chebyshevDistanceTo(from, mineLoc);
            if (dist < minDist) {
                minDist = dist;
                closest = mineLoc;
            }
        }

        // All known mines are blacklisted -> clear blacklist and choose again
        if (closest == null && knownCheeseMines.size > 0 && !exploreBlacklistCheeseMines.isEmpty()) {
            exploreBlacklistCheeseMines.clear();
            closest = null;
            minDist = Integer.MAX_VALUE;
            for (int i = 0; i < knownCheeseMines.size; i++) {
                MapLocation mineLoc = knownCheeseMines.locs[i];
                if (mineLoc == null || !hasCheeseMine(mineLoc))
                    continue;
                int dist = Util.chebyshevDistanceTo(from, mineLoc);
                if (dist < minDist) {
                    minDist = dist;
                    closest = mineLoc;
                }
            }
        }

        if (closest != null) {
            if (!hasCheeseMine(closest)) {
                Debug.println("ERROR: getClosestNonBlacklistedCheeseMine returning " + closest
                        + " but hasCheeseMine() returns false!");
            }
        }

        return closest;
    }

    public static void blacklistCheeseMineForExploration(MapLocation loc) throws GameActionException {
        int baseCooldown = Constants.CHEESE_MINE_BLACKLIST_COOLDOWN;
        int cooldown = baseCooldown;

        MapLocation closestRatKing = CommsArray.getClosestRatKing(loc);
        if (closestRatKing != null) {
            int distance = Util.chebyshevDistanceTo(loc, closestRatKing);

            int maxDistance = Robot.W + Robot.H;
            cooldown = baseCooldown + (baseCooldown * (maxDistance - distance)) / maxDistance;
        }

        int blacklistUntilRound = Robot.rc.getRoundNum() + cooldown;
        exploreBlacklistCheeseMines.put(loc, blacklistUntilRound);
    }

    public static void addFriendlySidedCheeseMine(MapLocation loc) {
        if (loc != null) {
            friendlySidedCheeseMines.add(loc);
        }
    }

    public static void addEnemySidedCheeseMine(MapLocation loc) {
        if (loc != null) {
            enemySidedCheeseMines.add(loc);
        }
    }

    public static void clearSidedCheeseMines() {
        friendlySidedCheeseMines.clear();
        enemySidedCheeseMines.clear();
    }

    public static boolean isWall(MapLocation loc) {
        int x = loc.x, y = loc.y;
        if (x < 0 || x >= map.length || y < 0 || y >= map[0].length) {
            return false;
        }
        return (map[x][y] & WALL_BIT) != 0;
    }

    public static boolean isWall(int x, int y) {
        if (x < 0 || x >= map.length || y < 0 || y >= map[0].length) {
            return false;
        }
        return (map[x][y] & WALL_BIT) != 0;
    }

    public static boolean isDirt(MapLocation loc) {
        int x = loc.x, y = loc.y;
        if (x < 0 || x >= map.length || y < 0 || y >= map[0].length) {
            return false;
        }
        return (map[x][y] & DIRT_BIT) != 0;
    }

    public static boolean isDirt(int x, int y) {
        if (x < 0 || x >= map.length || y < 0 || y >= map[0].length) {
            return false;
        }
        return (map[x][y] & DIRT_BIT) != 0;
    }

    public static boolean isPassable(MapLocation loc) {
        return !isWall(loc) && !isDirt(loc);
    }

    public static boolean isPassable(int x, int y) {
        return !isWall(x, y) && !isDirt(x, y);
    }

    static MapLocation getAnyWall(MapLocation c) {
        int x = c.x;
        int y = c.y;

        if (!isPassable(x - 3, y - 3))
            return new MapLocation(x - 3, y - 3);
        if (!isPassable(x - 2, y - 3))
            return new MapLocation(x - 2, y - 3);
        if (!isPassable(x - 1, y - 3))
            return new MapLocation(x - 1, y - 3);
        if (!isPassable(x, y - 3))
            return new MapLocation(x, y - 3);
        if (!isPassable(x + 1, y - 3))
            return new MapLocation(x + 1, y - 3);
        if (!isPassable(x + 2, y - 3))
            return new MapLocation(x + 2, y - 3);
        if (!isPassable(x + 3, y - 3))
            return new MapLocation(x + 3, y - 3);

        if (!isPassable(x - 3, y - 2))
            return new MapLocation(x - 3, y - 2);
        if (!isPassable(x - 2, y - 2))
            return new MapLocation(x - 2, y - 2);
        if (!isPassable(x - 1, y - 2))
            return new MapLocation(x - 1, y - 2);
        if (!isPassable(x, y - 2))
            return new MapLocation(x, y - 2);
        if (!isPassable(x + 1, y - 2))
            return new MapLocation(x + 1, y - 2);
        if (!isPassable(x + 2, y - 2))
            return new MapLocation(x + 2, y - 2);
        if (!isPassable(x + 3, y - 2))
            return new MapLocation(x + 3, y - 2);

        if (!isPassable(x - 3, y - 1))
            return new MapLocation(x - 3, y - 1);
        if (!isPassable(x - 2, y - 1))
            return new MapLocation(x - 2, y - 1);
        if (!isPassable(x - 1, y - 1))
            return new MapLocation(x - 1, y - 1);
        if (!isPassable(x, y - 1))
            return new MapLocation(x, y - 1);
        if (!isPassable(x + 1, y - 1))
            return new MapLocation(x + 1, y - 1);
        if (!isPassable(x + 2, y - 1))
            return new MapLocation(x + 2, y - 1);
        if (!isPassable(x + 3, y - 1))
            return new MapLocation(x + 3, y - 1);

        if (!isPassable(x - 3, y))
            return new MapLocation(x - 3, y);
        if (!isPassable(x - 2, y))
            return new MapLocation(x - 2, y);
        if (!isPassable(x - 1, y))
            return new MapLocation(x - 1, y);
        if (!isPassable(x, y))
            return new MapLocation(x, y);
        if (!isPassable(x + 1, y))
            return new MapLocation(x + 1, y);
        if (!isPassable(x + 2, y))
            return new MapLocation(x + 2, y);
        if (!isPassable(x + 3, y))
            return new MapLocation(x + 3, y);

        if (!isPassable(x - 3, y + 1))
            return new MapLocation(x - 3, y + 1);
        if (!isPassable(x - 2, y + 1))
            return new MapLocation(x - 2, y + 1);
        if (!isPassable(x - 1, y + 1))
            return new MapLocation(x - 1, y + 1);
        if (!isPassable(x, y + 1))
            return new MapLocation(x, y + 1);
        if (!isPassable(x + 1, y + 1))
            return new MapLocation(x + 1, y + 1);
        if (!isPassable(x + 2, y + 1))
            return new MapLocation(x + 2, y + 1);
        if (!isPassable(x + 3, y + 1))
            return new MapLocation(x + 3, y + 1);

        if (!isPassable(x - 3, y + 2))
            return new MapLocation(x - 3, y + 2);
        if (!isPassable(x - 2, y + 2))
            return new MapLocation(x - 2, y + 2);
        if (!isPassable(x - 1, y + 2))
            return new MapLocation(x - 1, y + 2);
        if (!isPassable(x, y + 2))
            return new MapLocation(x, y + 2);
        if (!isPassable(x + 1, y + 2))
            return new MapLocation(x + 1, y + 2);
        if (!isPassable(x + 2, y + 2))
            return new MapLocation(x + 2, y + 2);
        if (!isPassable(x + 3, y + 2))
            return new MapLocation(x + 3, y + 2);

        if (!isPassable(x - 3, y + 3))
            return new MapLocation(x - 3, y + 3);
        if (!isPassable(x - 2, y + 3))
            return new MapLocation(x - 2, y + 3);
        if (!isPassable(x - 1, y + 3))
            return new MapLocation(x - 1, y + 3);
        if (!isPassable(x, y + 3))
            return new MapLocation(x, y + 3);
        if (!isPassable(x + 1, y + 3))
            return new MapLocation(x + 1, y + 3);
        if (!isPassable(x + 2, y + 3))
            return new MapLocation(x + 2, y + 3);
        if (!isPassable(x + 3, y + 3))
            return new MapLocation(x + 3, y + 3);

        return null;
    }
}
