package v13_DefeatVoldy.UnitModules;

import battlecode.common.*;
import v13_DefeatVoldy.Constants;
import v13_DefeatVoldy.Debug;
import v13_DefeatVoldy.Fast.FastIntSet;
import v13_DefeatVoldy.Fast.FastIterableLocSet;
import v13_DefeatVoldy.Robot;

import java.util.HashMap;

/**
 * Centralized map data storage.
 * <p>
 * Three tiers of data:
 * 1. PERSISTENT: Never changes once set (cheese mines, walls, seen locations)
 * 2. SEMI-PERSISTENT: Can change, tracked with staleness (dirt, robots, cats)
 * 3. CACHED: Refreshed every turn (current vision bots, map infos)
 * <p>
 * Semi-persistent data stores the round number when last confirmed, and staleness
 * is calculated on query as (currentRound - storedRound). Data exceeding max
 * staleness is automatically cleared from the map when queried.
 * <p>
 * STALENESS GUARANTEE: All public query methods for semi-persistent data perform
 * staleness validation and auto-clear stale data. Expired data returns -1 or false
 * and is removed from the map. Callers don't need to manually check staleness.
 */
public class MapData {
    //region ============= CONSTANTS AND STATIC FIELDS =============

    final static int SEEN_BIT = 1;
    final static int CHEESE_MINE_BIT = 2;
    final static int WALL_BIT = 4;

    static int[][] persistentMap;

    /*
     * Bit layout (38 bits used, 26 unused):
     * [0-10]:  Round when seen (11 bits, max 2047; 0 = empty/no data)
     * [11-12]: Type (2 bits: 0=baby_rat, 1=rat_king, 2=cat, 3=dirt)
     * [13-14]: Team (2 bits: 0=A, 1=B, 2=neutral)
     * [15-23]: Health (9 bits, max 511; cats store health/20)
     * [24-26]: Direction (3 bits, 8 directions)
     * [27-36]: Cheese amount (10 bits, max 1023)
     * [37]:    Carrying robot (1 bit, yes/no)
     */
    static long[][] semiPersistentMap;

    private static final int ROUND_SHIFT = 0;
    private static final long ROUND_MASK = 0x7FFL;

    private static final int TYPE_SHIFT = 11;
    private static final long TYPE_MASK = 0x3L;

    private static final int TEAM_SHIFT = 13;
    private static final long TEAM_MASK = 0x3L;

    private static final int HEALTH_SHIFT = 15;
    private static final long HEALTH_MASK = 0x1FFL;

    private static final int DIR_SHIFT = 24;
    private static final long DIR_MASK = 0x7L;

    private static final int CHEESE_SHIFT = 27;
    private static final long CHEESE_MASK = 0x3FFL;

    private static final int CARRYING_SHIFT = 37;
    private static final long CARRYING_MASK = 0x1L;

    public static final int TYPE_BABY_RAT = 0;
    public static final int TYPE_RAT_KING = 1;
    public static final int TYPE_CAT = 2;
    public static final int TYPE_DIRT = 3;

    private static final int CAT_HEALTH_DIVISOR = 20;

    public static final int TEAM_A = 0;
    public static final int TEAM_B = 1;
    public static final int TEAM_NEUTRAL = 2;

    private static final RobotInfo BLANK_CARRYING_RAT = new RobotInfo(-1, Team.NEUTRAL, UnitType.BABY_RAT, 5,
        new MapLocation(0, 0), Direction.NORTH, 1, 0, null);

    static MapInfo[] cachedMapInfos;
    static RobotInfo[] cachedAllBots;
    static RobotInfo[] cachedAllyBots;
    static RobotInfo[] cachedEnemyBots;
    static RobotInfo[] cachedEnemyBabyRats;
    static RobotInfo[] cachedEnemyRatKings;
    static RobotInfo[] cachedCats;

    // Cache of known cheese mines - avoids O(W*H) scan
    // Uses FastIterableLocSet for efficient iteration over MapLocations
    private static final FastIterableLocSet knownCheeseMines = new FastIterableLocSet(100);
    private static boolean knownCheeseMinesNeedsUpdate = false;
    // cheese mines that get blacklisted, so we don't keep trying to explore to them
    private static final HashMap<MapLocation, Integer> exploreBlacklistCheeseMines = new HashMap<MapLocation, Integer>();

    // Cheese mines on "our side" vs "enemy side" of symmetry line
    private static final FastIterableLocSet friendlySidedCheeseMines = new FastIterableLocSet(100);
    private static final FastIterableLocSet enemySidedCheeseMines = new FastIterableLocSet(100);

    // Cache of known cheese locations (semi-persistent data)
    // Uses 2D array for O(1) lookup/update, FastIterableLocSet for efficient iteration
    // Packed long format in cheeseCache[x][y]: [0-10]: round (11 bits), [11-18]: cheese/5 (8 bits)
    // 0 means no cheese/invalid
    // cursed ahh data structure setup idk a good one that handles all use cases
    private static long[][] cheeseCache; // [x][y] -> packed data (round | cheese/5 << 11)
    private static final FastIterableLocSet activeCheeseLocs = new FastIterableLocSet(50); // Sparse list for iteration
    private static boolean activeCheeseLocsNeedsUpdate = false;
    private static final int CHEESE_STALENESS_MAX = 10;

    private static final int CHEESE_AMOUNT_SHIFT = 11;
    private static final long CHEESE_AMOUNT_MASK = 0xFFL; // 8 bits

    //endregion

    //region ============= INITIALIZATION =============

    public static void init() {
        persistentMap = new int[Robot.W][Robot.H];
        semiPersistentMap = new long[Robot.W][Robot.H];
        cheeseCache = new long[Robot.W][Robot.H]; // cheese can exist on locs with robots, so dont think i can store cheese in semi persistent map :(
    }

    //endregion

    //region ============= UPDATE METHODS =============

    private static final RobotInfo[] EMPTY_ROBOT_ARRAY = new RobotInfo[0];
    private static final MapInfo[] EMPTY_MAPINFO_ARRAY = new MapInfo[0];

    /**
     * Updates all turn-specific data by sensing once.
     * Should be called at the start of each turn.
     * This is the most expensive update - use lighter variants when possible.
     * ~Cost: 2 sense calls + O(bots + mapInfos) iteration
     */
    public static void updateTurn() throws GameActionException {
        updateRobots();
        updateMapInfos();

        if (Debug.MAP_DATA) {
            debugSemiPersistentCompact();
        }
    }

    /**
     * Updates only robot caches (allies, enemies, cats).
     * Use after movement or when you need fresh robot positions.
     * ~Cost: 1 sense call + O(bots) iteration
     */
    public static void updateRobots() throws GameActionException {
        cachedAllBots = Robot.rc.senseNearbyRobots();

        int allyCount = 0;
        int enemyCount = 0;
        int enemyRatCount = 0;
        int enemyKingCount = 0;
        int catCount = 0;

        int botCount = cachedAllBots != null ? cachedAllBots.length : 0;
        for (int i = 0; i < botCount; i++) {
            RobotInfo bot = cachedAllBots[i];
            if (bot.getTeam() == Robot.team) {
                allyCount++;
            } else {
                enemyCount++;
                if (bot.getType().isRatKingType()) {
                    enemyKingCount++;
                } else if (bot.getType().isBabyRatType()) {
                    enemyRatCount++;
                } else if (bot.getType().isCatType()) {
                    catCount++;
                }
            }
        }

        cachedAllyBots = new RobotInfo[allyCount];
        cachedEnemyBots = new RobotInfo[enemyCount];
        cachedEnemyBabyRats = new RobotInfo[enemyRatCount];
        cachedEnemyRatKings = new RobotInfo[enemyKingCount];
        cachedCats = new RobotInfo[catCount];

        allyCount = 0;
        enemyCount = 0;
        enemyRatCount = 0;
        enemyKingCount = 0;
        catCount = 0;
        int currentRound = Robot.rc.getRoundNum();

        for (int i = 0; i < botCount; i++) {
            RobotInfo bot = cachedAllBots[i];
            MapLocation loc = bot.getLocation();
            storeSemiRobot(loc.x, loc.y, bot, currentRound);

            if (bot.getTeam() == Robot.team) {
                cachedAllyBots[allyCount++] = bot;
            } else {
                cachedEnemyBots[enemyCount++] = bot;
                if (bot.getType().isRatKingType()) {
                    cachedEnemyRatKings[enemyKingCount++] = bot;
                } else if (bot.getType().isBabyRatType()) {
                    cachedEnemyBabyRats[enemyRatCount++] = bot;
                } else if (bot.getType().isCatType()) {
                    cachedCats[catCount++] = bot;
                }
            }
        }
    }

    /**
     * Updates only the cat cache. Ultra-lightweight for kiting.
     * ~Cost: 1 sense call (filtered) + O(cats) iteration
     */
    public static void updateCatsOnly() throws GameActionException {
        RobotInfo[] nearbyNeutral = Robot.rc.senseNearbyRobots(-1, Team.NEUTRAL);

        int catCount = 0;
        int len = nearbyNeutral != null ? nearbyNeutral.length : 0;
        for (int i = 0; i < len; i++) {
            if (nearbyNeutral[i].getType().isCatType()) {
                catCount++;
            }
        }

        cachedCats = new RobotInfo[catCount];
        catCount = 0;
        int currentRound = Robot.rc.getRoundNum();

        for (int i = 0; i < len; i++) {
            RobotInfo bot = nearbyNeutral[i];
            if (bot.getType().isCatType()) {
                cachedCats[catCount++] = bot;
                MapLocation loc = bot.getLocation();
                storeSemiRobot(loc.x, loc.y, bot, currentRound);
            }
        }
    }

    /**
     * Updates only map info caches (for cheese finding, wall detection, etc).
     * Use after turning when looking for cheese.
     * ~Cost: 1 sense call + O(mapInfos) iteration
     */
    public static void updateMapInfos() throws GameActionException {
        cachedMapInfos = Robot.rc.senseNearbyMapInfos();
        int currentRound = Robot.rc.getRoundNum();
        int mapInfoCount = cachedMapInfos != null ? cachedMapInfos.length : 0;

        for (int i = 0; i < mapInfoCount; i++) {
            MapInfo mi = cachedMapInfos[i];
            MapLocation mloc = mi.getMapLocation();
            int x = mloc.x;
            int y = mloc.y;

            persistentMap[x][y] |= SEEN_BIT;

            if (mi.hasCheeseMine()) {
                if (!hasCheeseMine(mloc)) {
                    addCheeseMineToCache(mloc);

                    MapLocation symLoc = null;
                    // add symmetric loc too if we know symmetry locally
                    if (SymmetryManager.isSymmetryDetermined()) {
                        symLoc = SymmetryManager.getSymmetric(mloc);
                        if (symLoc != null && !hasCheeseMine(symLoc)) {
                            addCheeseMineToCache(symLoc);
                        }
                    }

                    // Populate friendly/enemy sided structures if symmetry is known globally
                    if (SymmetryManager.isSymmetryDetermined() && Comms.isSymmetryGloballyKnown() && Comms.isCheeseMinesRewritten()) {
                        Comms.addToSidedCheeseMines(mloc);
                        if (symLoc != null) {
                            Comms.addToSidedCheeseMines(symLoc);
                        }
                    }

                    Comms.addMineToPendingBuffer(mloc);
                    Comms.addMineToPendingBuffer(symLoc); // TODO: determine if we should do this or not

                    if (Robot.rc.getType().isRatKingType()) {
                        if (SymmetryManager.isSymmetryDetermined() && Comms.isSymmetryGloballyKnown() && !Comms.isCheeseMinesRewritten()) {
                            symLoc = SymmetryManager.getSymmetric(mloc);
                            if (symLoc != null) {
                                if (!Comms.isLocationInSharedArray(mloc)) {
                                    Comms.writeCheeseMineToSharedArray(mloc);
                                }
                                if (!Comms.isLocationInSharedArray(symLoc)) {
                                    Comms.writeCheeseMineToSharedArray(symLoc);
                                }
                            } else {
                                Comms.writeCheeseMineToSharedArray(mloc);
                            }
                        } else {
                            Comms.writeCheeseMineToSharedArray(mloc);
                        }
                    }
                }
                blacklistCheeseMineForExploration(mloc);
            }

            // Update cheese cache: add if present, invalidate if not present but was in cache
            if (mi.getCheeseAmount() > 0) {
                addCheeseToCache(mloc, mi.getCheeseAmount(), currentRound);
            } else {
                // If we see this location and it has no cheese, mark it as invalid
                // (it was either picked up or never had cheese)
                // Invalid entries (round=0) will be cleaned up during staleness checks
                invalidateCheeseInCache(mloc);
            }

            if (!mi.isPassable() && (persistentMap[x][y] & WALL_BIT) == 0) {
                persistentMap[x][y] |= WALL_BIT;
            }

            if (mi.isDirt()) {
                storeSemiDirt(x, y, currentRound);
            } else {
                long data = semiPersistentMap[x][y];
                int storedRound = (int) ((data >> ROUND_SHIFT) & ROUND_MASK);
                if (storedRound != currentRound) {
                    semiPersistentMap[x][y] = 0;
                }
            }
        }
    }

    /**
     * Lightweight cheese-only map scan.
     * Just refreshes cachedMapInfos without updating persistent/semi-persistent.
     * Use when you only need to find cheese after turning.
     * ~Cost: 1 sense call only (no iteration for persistent data)
     */
    public static void updateMapInfosLite() throws GameActionException {
        cachedMapInfos = Robot.rc.senseNearbyMapInfos();
    }

    private static void storeSemiRobot(int x, int y, RobotInfo bot, int round) {
        int type = encodeRobotType(bot.type);
        int team = encodeTeam(bot.team);
        int direction = bot.direction.ordinal();
        boolean carrying = (bot.carryingRobot != null);

        int health = switch (type) {
            case TYPE_CAT -> Math.min(bot.health / CAT_HEALTH_DIVISOR, 511);
            default -> Math.min(bot.health, 511);
        };

        int cheese = Math.min(bot.cheeseAmount, 1023);

        semiPersistentMap[x][y] = ((long) (round & 0x7FF) << ROUND_SHIFT)
            | ((long) (type & 0x3) << TYPE_SHIFT)
            | ((long) (team & 0x3) << TEAM_SHIFT)
            | ((long) (health & 0x1FF) << HEALTH_SHIFT)
            | ((long) (direction & 0x7) << DIR_SHIFT)
            | ((long) (cheese & 0x3FF) << CHEESE_SHIFT)
            | ((long) (carrying ? 1 : 0) << CARRYING_SHIFT);
    }

    private static void storeSemiDirt(int x, int y, int round) {
        semiPersistentMap[x][y] = ((long) (round & 0x7FF) << ROUND_SHIFT)
            | ((long) TYPE_DIRT << TYPE_SHIFT);
    }

    private static int encodeRobotType(UnitType type) {
        if (type.isBabyRatType()) return TYPE_BABY_RAT;
        if (type.isRatKingType()) return TYPE_RAT_KING;
        if (type.isCatType()) return TYPE_CAT;
        return TYPE_BABY_RAT;
    }

    private static int encodeTeam(Team team) {
        if (team == Team.A) return TEAM_A;
        if (team == Team.B) return TEAM_B;
        return TEAM_NEUTRAL;
    }

    //endregion

    //region ============= STALENESS HELPERS =============

    private static int getMaxStaleness(int type, int cheeseAmount) {
        if (type == TYPE_BABY_RAT) {
            return Constants.STALE_BABY_RAT_BASE + (cheeseAmount / Constants.STALE_BABY_RAT_CHEESE_PER_TURN);
        }
        return getMaxStaleness(type);
    }

    private static int getMaxStaleness(int type) {
        return switch (type) {
            case TYPE_RAT_KING -> Constants.STALE_RAT_KING_MAX;
            case TYPE_CAT -> Constants.STALE_CAT_MAX;
            case TYPE_DIRT -> Constants.STALE_DIRT_MAX;
            default -> Constants.STALE_BABY_RAT_BASE;
        };
    }

    //endregion

    //region ============= PERSISTENT MAP QUERIES (PUBLIC) =============

    public static boolean hasSeen(MapLocation loc) {
        return (persistentMap[loc.x][loc.y] & SEEN_BIT) != 0;
    }

    public static boolean hasCheeseMine(MapLocation loc) {
        return (persistentMap[loc.x][loc.y] & CHEESE_MINE_BIT) != 0;
    }

    /**
     * Internal: adds cheese mine to cache if not already known.
     */
    public static void addCheeseMineToCache(MapLocation loc) {
        int x = loc.x;
        int y = loc.y;

        // Bounds check to prevent ArrayIndexOutOfBoundsException
        if (x < 0 || x >= persistentMap.length || y < 0 || y >= persistentMap[0].length) {
            Debug.println("ERROR: Invalid location coordinates: " + loc + " (map size: " + persistentMap.length + "x" + (persistentMap.length > 0 ? persistentMap[0].length : 0) + ")");
            return;
        }

        if ((persistentMap[x][y] & CHEESE_MINE_BIT) == 0) {
            persistentMap[x][y] |= CHEESE_MINE_BIT | SEEN_BIT;
            // Add to FastIterableLocSet cache
            knownCheeseMines.add(loc);
            knownCheeseMinesNeedsUpdate = true; // Mark that array needs updating
            
            // Debug: trace where cheese mines are added
            Debug.println("DEBUG: Added cheese mine to cache: " + loc + " (from vision: " + hasSeen(loc) + ")");
        }
    }

    /**
     * Gets the closest cheesemine from cached cheese mine locations.
     * Uses Chebyshev distance for consistency with RatKing behavior.
     */
    public static MapLocation getClosestCheeseMine(MapLocation from) {
        if (knownCheeseMines.size == 0) return null;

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
            if (mineLoc == null) continue; // Skip null entries

            int dist = Util.chebyshevDistanceTo(from, mineLoc);
            if (dist < minDist) {
                minDist = dist;
                closest = mineLoc;
            }
        }

        return closest;
    }

    /**
     * Gets the closest non-blacklisted cheese mine for exploration.
     * Automatically removes expired blacklist entries.
     */
    public static MapLocation getClosestNonBlacklistedCheeseMine(MapLocation from) {
        if (knownCheeseMines.size == 0) return null;

        if (knownCheeseMinesNeedsUpdate) {
            knownCheeseMines.updateIterable();
            knownCheeseMinesNeedsUpdate = false;
        }

        int currentRound = Robot.rc.getRoundNum();
        MapLocation closest = null;
        int minDist = Integer.MAX_VALUE;

        for (int i = 0; i < knownCheeseMines.size; i++) {
            MapLocation mineLoc = knownCheeseMines.locs[i];
            if (mineLoc == null) continue;

            // DEBUG: Verify this location actually has a cheese mine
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

            int dist = from.distanceSquaredTo(mineLoc);
            if (dist < minDist) {
                minDist = dist;
                closest = mineLoc;
            }
        }

        if (closest != null) {
            // DEBUG: Verify the returned location
            if (!hasCheeseMine(closest)) {
                Debug.println("ERROR: getClosestNonBlacklistedCheeseMine returning " + closest + " but hasCheeseMine() returns false!");
            }
        }

        return closest;
    }

    public static void blacklistCheeseMineForExploration(MapLocation loc) {
        int currentRound = Robot.rc.getRoundNum();
        int blacklistUntilRound = currentRound + Constants.CHEESE_MINE_BLACKLIST_COOLDOWN;
        exploreBlacklistCheeseMines.put(loc, blacklistUntilRound);
    }

    /**
     * Adds a cheese mine to the friendly-sided structure.
     */
    public static void addFriendlySidedCheeseMine(MapLocation loc) {
        if (loc != null) {
            friendlySidedCheeseMines.add(loc);
        }
    }

    /**
     * Adds a cheese mine to the enemy-sided structure.
     */
    public static void addEnemySidedCheeseMine(MapLocation loc) {
        if (loc != null) {
            enemySidedCheeseMines.add(loc);
        }
    }

    /**
     * Clears both friendly and enemy sided cheese mine structures.
     */
    public static void clearSidedCheeseMines() {
        friendlySidedCheeseMines.clear();
        enemySidedCheeseMines.clear();
    }

    /**
     * Internal: adds cheese to cache or updates existing entry.
     * O(1) operation using direct 2D array access.
     */
    private static void addCheeseToCache(MapLocation loc, int amount, int round) {
        int x = loc.x;
        int y = loc.y;

        // Pack round (11 bits) and cheese/5 (8 bits)
        int cheeseDiv5 = amount / 5;
        long packed = ((long) (round & 0x7FF)) | ((long) (cheeseDiv5 & 0xFF) << CHEESE_AMOUNT_SHIFT);

        // Check if this is a new entry (was 0 before)
        boolean wasNew = (cheeseCache[x][y] == 0);
        cheeseCache[x][y] = packed;

        // Add to sparse list if this is a new entry
        if (wasNew) {
            activeCheeseLocs.add(loc);
            activeCheeseLocsNeedsUpdate = true;
        }
    }

    /**
     * Internal: marks cheese as invalid in cache (O(1) operation).
     * Used when we see a location that previously had cheese but no longer does.
     */
    private static void invalidateCheeseInCache(MapLocation loc) {
        int x = loc.x;
        int y = loc.y;

        // Mark as invalid by setting to 0
        cheeseCache[x][y] = 0L;

        // Remove from sparse list
        activeCheeseLocs.remove(loc);
    }

    /**
     * Checks if there is any non-stale cheese in the cache.
     * Cleans up stale entries during the check.
     *
     * @return true if there is at least one non-stale cheese entry
     */
    public static boolean hasCheese() {
        int currentRound = Robot.rc.getRoundNum();

        // Update iterable array if needed
        if (activeCheeseLocsNeedsUpdate) {
            activeCheeseLocs.updateIterable();
            activeCheeseLocsNeedsUpdate = false;
        }

        // Clean up stale entries while checking
        int validCount = 0;
        for (int i = 0; i < activeCheeseLocs.size; i++) {
            MapLocation loc = activeCheeseLocs.locs[i];
            if (loc == null) continue;

            long data = cheeseCache[loc.x][loc.y];
            if (data == 0) {
                // Already invalidated, skip
                continue;
            }

            int storedRound = (int) (data & ROUND_MASK);
            int staleness = currentRound - storedRound;

            if (staleness > CHEESE_STALENESS_MAX) {
                // Stale - remove it
                cheeseCache[loc.x][loc.y] = 0L;
                activeCheeseLocs.remove(loc);
            } else {
                validCount++;
            }
        }

        return validCount > 0;
    }

    /**
     * Gets the best cheese (currently returns closest).
     * Cleans up stale entries during the search.
     *
     * @param from The location to measure distance from
     * @return The location of the closest non-stale cheese, or null if none found
     */
    public static MapLocation getBestCheese(MapLocation from) {
        int currentRound = Robot.rc.getRoundNum();

        // Update iterable array if needed
        if (activeCheeseLocsNeedsUpdate) {
            activeCheeseLocs.updateIterable();
            activeCheeseLocsNeedsUpdate = false;
        }

        // Find closest cheese while cleaning up stale entries
        MapLocation closest = null;
        int minDist = Integer.MAX_VALUE;

        for (int i = 0; i < activeCheeseLocs.size; i++) {
            MapLocation loc = activeCheeseLocs.locs[i];
            if (loc == null) continue;

            long data = cheeseCache[loc.x][loc.y];
            if (data == 0) {
                // Already invalidated, skip
                continue;
            }

            int storedRound = (int) (data & ROUND_MASK);
            int staleness = currentRound - storedRound;

            if (staleness > CHEESE_STALENESS_MAX) {
                // Stale - remove it
                cheeseCache[loc.x][loc.y] = 0L;
                activeCheeseLocs.remove(loc);
                continue;
            }

            // Valid entry - check distance
            int dist = from.distanceSquaredTo(loc);
            if (dist < minDist) {
                minDist = dist;
                closest = loc;
            }
        }

        return closest;
    }


    public static boolean isWall(MapLocation loc) {
        return (persistentMap[loc.x][loc.y] & WALL_BIT) != 0;
    }

    public static void addWall(MapLocation loc) {
        persistentMap[loc.x][loc.y] |= WALL_BIT | SEEN_BIT;
    }

    public static boolean isPassable(MapLocation loc) {
        return !isWall(loc);
    }

    //endregion

    //region ============= SEMI-PERSISTENT DATA EXTRACTION HELPERS =============

    private static int extractRound(long data) {
        return (int) ((data >> ROUND_SHIFT) & ROUND_MASK);
    }

    private static int extractType(long data) {
        return (int) ((data >> TYPE_SHIFT) & TYPE_MASK);
    }

    private static int extractCheese(long data) {
        return (int) ((data >> CHEESE_SHIFT) & CHEESE_MASK);
    }

    //endregion

    //region ============= DIRT QUERIES (PUBLIC) =============

    public static boolean hasDirt(MapLocation loc) {
        int x = loc.x;
        int y = loc.y;
        long data = semiPersistentMap[x][y];
        int round = extractRound(data);
        if (round == 0) return false;
        if (extractType(data) != TYPE_DIRT) return false;

        int currentRound = Robot.rc.getRoundNum();
        int staleness = currentRound - round;
        if (staleness > Constants.STALE_DIRT_MAX) {
            semiPersistentMap[x][y] = 0;
            return false;
        }
        return true;
    }

    public static int getDirtStaleness(MapLocation loc) {
        if (!hasDirt(loc)) return -1;
        return Robot.rc.getRoundNum() - extractRound(semiPersistentMap[loc.x][loc.y]);
    }

    //endregion

    //region ============= SEMI-ROBOT QUERIES (PRIVATE) =============

    private static boolean hasSemiRobot(MapLocation loc) {
        int x = loc.x;
        int y = loc.y;
        long data = semiPersistentMap[x][y];
        int round = extractRound(data);
        if (round == 0) return false;

        int type = extractType(data);
        if (type == TYPE_DIRT) return false;

        int currentRound = Robot.rc.getRoundNum();
        int staleness = currentRound - round;
        int maxStale = switch (type) {
            case TYPE_BABY_RAT -> getMaxStaleness(TYPE_BABY_RAT, extractCheese(data));
            default -> getMaxStaleness(type);
        };

        if (staleness > maxStale) {
            semiPersistentMap[x][y] = 0;
            return false;
        }
        return true;
    }

    //endregion

    //region ============= SEMI-ROBOT QUERIES (PUBLIC) =============

    // Packed query results: one long contains location (x,y) + the semiPersistentMap data for that tile.
    // This avoids MapLocation/RobotInfo allocation during scans and lets callers do "bit hacks" directly.
    private static final long[] semiQueryBuffer = new long[50];
    private static final long[] EMPTY_SEMI_QUERY = new long[0];

    // Packing format for query results:
    // - low 38 bits: semiPersistentMap[x][y] data (bits 0..37 used)
    // - next 13 bits: x
    // - next 13 bits: y
    // (13 bits each supports maps up to 8191x8191, safely above any BC map size.)
    private static final int PACK_DATA_BITS = 38;
    private static final int PACK_COORD_BITS = 13;
    private static final int PACK_X_SHIFT = PACK_DATA_BITS;
    private static final int PACK_Y_SHIFT = PACK_DATA_BITS + PACK_COORD_BITS;
    private static final long PACK_DATA_MASK = (1L << PACK_DATA_BITS) - 1L; // 38 ones
    private static final long PACK_COORD_MASK = (1L << PACK_COORD_BITS) - 1L;

    private static long packSemiEntry(int x, int y, long data) {
        return (data & PACK_DATA_MASK)
            | (((long) x & PACK_COORD_MASK) << PACK_X_SHIFT)
            | (((long) y & PACK_COORD_MASK) << PACK_Y_SHIFT);
    }

    public static int semiEntryX(long entry) {
        return (int) ((entry >> PACK_X_SHIFT) & PACK_COORD_MASK);
    }

    public static int semiEntryY(long entry) {
        return (int) ((entry >> PACK_Y_SHIFT) & PACK_COORD_MASK);
    }

    /**
     * Extract the raw semiPersistentMap data from packed entry.
     */
    public static long semiEntryData(long entry) {
        return entry & PACK_DATA_MASK;
    }

    /**
     * Precomputed offsets for radiusSq=17 (very common query radius).
     * Contains all (dx,dy) integer pairs where dx*dx+dy*dy <= 17.
     * <p>
     * Using this avoids scanning a bounding box + computing distSq per tile.
     */
    private static final byte[] DX_R17 = new byte[]{
        -4, -4, -4, -3, -3, -3, -3, -3, -2, -2, -2, -2, -2, -2, -2, -1, -1, -1, -1, -1, -1, -1, -1, -1, 0, 0, 0, 0, 0
        , 0, 0, 0, 0, 1, 1, 1, 1, 1, 1, 1, 1, 1, 2, 2, 2, 2, 2, 2, 2, 3, 3, 3, 3, 3, 4, 4, 4
    };
    private static final byte[] DY_R17 = new byte[]{
        -1, 0, 1, -2, -1, 0, 1, 2, -3, -2, -1, 0, 1, 2, 3, -4, -3, -2, -1, 0, 1, 2, 3, 4, -4, -3, -2, -1, 0, 1, 2, 3,
        4, -4, -3, -2, -1, 0, 1, 2, 3, 4, -3, -2, -1, 0, 1, 2, 3, -2, -1, 0, 1, 2, -1, 0, 1
    };

    /**
     * Faster than (cheese / 100) in tight loops (cheese is 0..1023).
     * Returns floor(cheese / 100).
     */
    private static int cheeseToExtraStaleTurns(int cheese) {
        // Likely hot values are <100; early returns keep this cheap.
        if (cheese < 100) return 0;
        if (cheese < 200) return 1;
        if (cheese < 300) return 2;
        if (cheese < 400) return 3;
        if (cheese < 500) return 4;
        if (cheese < 600) return 5;
        if (cheese < 700) return 6;
        if (cheese < 800) return 7;
        if (cheese < 900) return 8;
        if (cheese < 1000) return 9;
        return 10;
    }

    private static void calculateQueryBounds(MapLocation center, int radiusSq, int[] bounds) {
        int cx = center.x;
        int cy = center.y;
        if (radiusSq == 17) {
            bounds[0] = cx >= 5 ? cx - 5 : 0;
            bounds[1] = cx + 5 < Robot.W ? cx + 5 : Robot.W - 1;
            bounds[2] = cy >= 5 ? cy - 5 : 0;
            bounds[3] = cy + 5 < Robot.H ? cy + 5 : Robot.H - 1;
        } else {
            int linearRadius = radiusSq <= 100 ? (radiusSq / 4 + 1) : (radiusSq <= 400 ? 10 : 20);
            bounds[0] = cx >= linearRadius ? cx - linearRadius : 0;
            bounds[1] = cx + linearRadius < Robot.W ? cx + linearRadius : Robot.W - 1;
            bounds[2] = cy >= linearRadius ? cy - linearRadius : 0;
            bounds[3] = cy + linearRadius < Robot.H ? cy + linearRadius : Robot.H - 1;
        }
    }

    private static Team decodeTeam(int teamEncoded) {
        return switch (teamEncoded) {
            case TEAM_A -> Team.A;
            case TEAM_B -> Team.B;
            default -> Team.NEUTRAL;
        };
    }


    /**
     * Get all enemy baby rats as packed long entries.
     * Callers should operate on packed longs directly and only materialize MapLocations for final actions.
     */
    public static long[] getSemiEnemyBabyRats(MapLocation center, int radiusSq) {
        int currentRound = Robot.rc.getRoundNum();
        int enemyTeam = (Robot.team == Team.A) ? TEAM_B : TEAM_A;
        int cx = center.x;
        int cy = center.y;

        int count = 0;

        // Fast-path: common radiusSq=17
        if (radiusSq == 17) {
            for (int i = 0; i < DX_R17.length && count < 50; i++) {
                int x = cx + DX_R17[i];
                int y = cy + DY_R17[i];
                if (x < 0 || y < 0 || x >= Robot.W || y >= Robot.H) continue;

                long data = semiPersistentMap[x][y];
                if (data == 0) continue;
                if (((data >> TYPE_SHIFT) & TYPE_MASK) != TYPE_BABY_RAT) continue;
                if (((data >> TEAM_SHIFT) & TEAM_MASK) != enemyTeam) continue;

                int round = (int) (data & ROUND_MASK);
                int staleness = currentRound - round;
                if (staleness > Constants.STALE_BABY_RAT_BASE) {
                    int cheese = (int) ((data >> CHEESE_SHIFT) & CHEESE_MASK);
                    int maxStale = Constants.STALE_BABY_RAT_BASE + cheeseToExtraStaleTurns(cheese);
                    if (staleness > maxStale) {
                        semiPersistentMap[x][y] = 0;
                        continue;
                    }
                }

                semiQueryBuffer[count++] = packSemiEntry(x, y, data);
            }
        } else {
            int[] bounds = new int[4];
            calculateQueryBounds(center, radiusSq, bounds);
            int minX = bounds[0], maxX = bounds[1], minY = bounds[2], maxY = bounds[3];

            for (int x = minX; x <= maxX && count < 50; x++) {
                for (int y = minY; y <= maxY && count < 50; y++) {
                    int dx = x - cx;
                    int dy = y - cy;
                    int distSq = dx * dx + dy * dy;
                    if (distSq > radiusSq) continue;

                    long data = semiPersistentMap[x][y];
                    int round = (int) ((data >> ROUND_SHIFT) & ROUND_MASK);
                    if (round == 0) continue;

                    int type = (int) ((data >> TYPE_SHIFT) & TYPE_MASK);
                    if (type != TYPE_BABY_RAT) continue;

                    int team = (int) ((data >> TEAM_SHIFT) & TEAM_MASK);
                    if (team != enemyTeam) continue;

                    int staleness = currentRound - round;
                    int cheese = (int) ((data >> CHEESE_SHIFT) & CHEESE_MASK);
                    int maxStale = Constants.STALE_BABY_RAT_BASE + cheeseToExtraStaleTurns(cheese);
                    if (staleness > maxStale) {
                        semiPersistentMap[x][y] = 0;
                        continue;
                    }

                    semiQueryBuffer[count++] = packSemiEntry(x, y, data);
                }
            }
        }

        if (count == 0) return EMPTY_SEMI_QUERY;
        long[] result = new long[count];
        System.arraycopy(semiQueryBuffer, 0, result, 0, count);
        return result;
    }

    public static long[] getSemiEnemyRatKings(MapLocation center, int radiusSq) {
        int currentRound = Robot.rc.getRoundNum();
        int enemyTeam = (Robot.team == Team.A) ? TEAM_B : TEAM_A;
        int maxStale = Constants.STALE_RAT_KING_MAX;
        int[] bounds = new int[4];
        calculateQueryBounds(center, radiusSq, bounds);
        int minX = bounds[0], maxX = bounds[1], minY = bounds[2], maxY = bounds[3];
        int cx = center.x;
        int cy = center.y;

        int count = 0;

        for (int x = minX; x <= maxX && count < 50; x++) {
            for (int y = minY; y <= maxY && count < 50; y++) {
                int dx = x - cx;
                int dy = y - cy;
                int distSq = dx * dx + dy * dy;
                if (distSq > radiusSq) continue;

                long data = semiPersistentMap[x][y];
                int round = (int) ((data >> ROUND_SHIFT) & ROUND_MASK);
                if (round == 0) continue;

                int staleness = currentRound - round;
                if (staleness > maxStale) {
                    semiPersistentMap[x][y] = 0;
                    continue;
                }

                int type = (int) ((data >> TYPE_SHIFT) & TYPE_MASK);
                if (type != TYPE_RAT_KING) continue;

                int team = (int) ((data >> TEAM_SHIFT) & TEAM_MASK);
                if (team != enemyTeam) continue;

                semiQueryBuffer[count++] = packSemiEntry(x, y, data);
            }
        }

        if (count == 0) return EMPTY_SEMI_QUERY;
        long[] result = new long[count];
        System.arraycopy(semiQueryBuffer, 0, result, 0, count);
        return result;
    }

    public static MapInfo[] getMapInfos() {
        return cachedMapInfos != null ? cachedMapInfos : new MapInfo[0];
    }

    public static long[] getSemiCats(MapLocation center, int radiusSq) {
        int currentRound = Robot.rc.getRoundNum();
        int maxStale = Constants.STALE_CAT_MAX;
        int cx = center.x;
        int cy = center.y;

        // Optimized: use fixed radius of 5 for vision range (radiusSq=20)
        int linearRadius = 5;
        int minX = cx >= linearRadius ? cx - linearRadius : 0;
        int maxX = cx + linearRadius < Robot.W ? cx + linearRadius : Robot.W - 1;
        int minY = cy >= linearRadius ? cy - linearRadius : 0;
        int maxY = cy + linearRadius < Robot.H ? cy + linearRadius : Robot.H - 1;

        int count = 0;

        for (int x = minX; x <= maxX && count < 50; x++) {
            for (int y = minY; y <= maxY && count < 50; y++) {
                int dx = x - cx;
                int dy = y - cy;
                int distSq = dx * dx + dy * dy;
                if (distSq > radiusSq) continue;

                long data = semiPersistentMap[x][y];
                int round = (int) ((data >> ROUND_SHIFT) & ROUND_MASK);
                if (round == 0) continue;

                int type = (int) ((data >> TYPE_SHIFT) & TYPE_MASK);
                if (type != TYPE_CAT) continue;

                int staleness = currentRound - round;
                if (staleness > maxStale) {
                    semiPersistentMap[x][y] = 0;
                    continue;
                }

                semiQueryBuffer[count++] = packSemiEntry(x, y, data);
            }
        }

        if (count == 0) return EMPTY_SEMI_QUERY;
        long[] result = new long[count];
        System.arraycopy(semiQueryBuffer, 0, result, 0, count);
        return result;
    }

    /**
     * Closest semi-persistent cat (packed entry), or 0 if none.
     */
    public static long getSemiClosestCat(MapLocation center) {
        long[] semiCats = getSemiCats(center, 20);
        if (semiCats.length == 0) return 0L;

        int cx = center.x;
        int cy = center.y;
        long best = 0L;
        int bestDistSq = Integer.MAX_VALUE;

        for (int i = 0; i < semiCats.length; i++) {
            long entry = semiCats[i];
            int x = semiEntryX(entry);
            int y = semiEntryY(entry);
            int dx = x - cx;
            int dy = y - cy;
            int distSq = dx * dx + dy * dy;
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                best = entry;
            }
        }
        return best;
    }

    public static MapLocation getClosestVisibleCat(MapLocation center) {
        RobotInfo[] currentCats = getCachedCats();
        if (currentCats.length == 0) return null;

        MapLocation closest = currentCats[0].getLocation();
        int minDistSq = center.distanceSquaredTo(closest);

        for (int i = 1; i < currentCats.length; i++) {
            int distSq = center.distanceSquaredTo(currentCats[i].getLocation());
            if (distSq < minDistSq) {
                minDistSq = distSq;
                closest = currentCats[i].getLocation();
            }
        }

        return closest;
    }

    //endregion

    //region ============= CACHED DATA GETTERS (PUBLIC) =============

    public static RobotInfo[] getCachedEnemyBots() {
        return cachedAllBots != null ? cachedAllBots : new RobotInfo[0];
    }

    public static RobotInfo[] getCachedAllyBots() {
        return cachedAllyBots != null ? cachedAllyBots : new RobotInfo[0];
    }

    public static RobotInfo[] getEnemyBots() {
        return cachedEnemyBots != null ? cachedEnemyBots : new RobotInfo[0];
    }

    public static RobotInfo[] getCachedEnemyBabyRats() {
        return cachedEnemyBabyRats != null ? cachedEnemyBabyRats : new RobotInfo[0];
    }

    public static RobotInfo[] getCachedEnemyRatKings() {
        return cachedEnemyRatKings != null ? cachedEnemyRatKings : new RobotInfo[0];
    }

    public static RobotInfo[] getCachedCats() {
        return cachedCats != null ? cachedCats : new RobotInfo[0];
    }

    //endregion

    //region ============= DEBUG METHODS =============

    private static void debugSemiPersistentCompact() {
        MapLocation myLoc = Robot.rc.getLocation();
        int mx = myLoc.x;
        int my = myLoc.y;
        int currentRound = Robot.rc.getRoundNum();

        int brCount = 0, rkCount = 0, catCount = 0, dirtCount = 0;
        int radius = 5;
        int minX = mx >= radius ? mx - radius : 0;
        int maxX = mx + radius < Robot.W ? mx + radius : Robot.W - 1;
        int minY = my >= radius ? my - radius : 0;
        int maxY = my + radius < Robot.H ? my + radius : Robot.H - 1;

        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                long data = semiPersistentMap[x][y];
                int round = (int) ((data >> ROUND_SHIFT) & ROUND_MASK);
                if (round == 0) continue;

                int type = (int) ((data >> TYPE_SHIFT) & TYPE_MASK);
                int staleness = currentRound - round;

                switch (type) {
                    case TYPE_DIRT -> {
                        if (staleness <= Constants.STALE_DIRT_MAX) dirtCount++;
                    }
                    default -> {
                        int cheese = (int) ((data >> CHEESE_SHIFT) & CHEESE_MASK);
                        int maxStale = getMaxStaleness(type, cheese);
                        if (staleness <= maxStale) {
                            switch (type) {
                                case TYPE_BABY_RAT -> brCount++;
                                case TYPE_RAT_KING -> rkCount++;
                                default -> catCount++;
                            }
                        }
                    }
                }
            }
        }

        if (brCount + rkCount + catCount + dirtCount > 0) {
            Debug.println("SM:BR" + brCount + " RK" + rkCount + " C" + catCount + " D" + dirtCount);
        }
    }

    public static void debugBits(int x, int y) {
        int value = persistentMap[x][y];
        Debug.println("Persistent @ (" + x + "," + y + "): seen=" + ((value & SEEN_BIT) != 0) +
            " cheese=" + ((value & CHEESE_MINE_BIT) != 0) + " wall=" + ((value & WALL_BIT) != 0));
    }

    //endregion
}
