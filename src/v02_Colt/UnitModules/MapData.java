package v02_Colt.UnitModules;

import battlecode.common.GameActionException;
import battlecode.common.MapInfo;
import battlecode.common.MapLocation;
import battlecode.common.RobotInfo;
import v02_Colt.Debug;
import v02_Colt.Fast.FastIntSet;
import v02_Colt.Robot;

/**
 * Centralized map data storage.
 * Handles both persistent data (cheese mines, walls) and turn-specific data (bots, map infos).
 * All sensing should go through this class to avoid redundant bytecode usage.
 */
public class MapData {
    final static int SEEN_BIT = 1;
    final static int CHEESE_MINE_BIT = 2;
    final static int WALL_BIT = 4;
    final static int DIRT_BIT = 8;
    static int[][] persistentMap;
    static MapInfo[] cachedMapInfos;
    static RobotInfo[] cachedAllBots;
    static RobotInfo[] cachedAllyBots;
    static RobotInfo[] cachedEnemyBots;
    static RobotInfo[] cachedEnemyBabyRats;
    static RobotInfo[] cachedEnemyRatKings;
    static RobotInfo[] cachedCats;
    static FastIntSet messages;

    /**
     * Initializes MapData.
     * Should be called once during robot initialization.
     */
    public static void init() {
        persistentMap = new int[Robot.W][Robot.H];
    }

    /**
     * Updates all turn-specific data by sensing once.
     * Should be called at the start of each turn, and optionally again if the unit moved (or an enemy died, and
     * maybe other niche cases?)
     * This is the ONLY place where sensing methods should be called.
     */
    public static void updateTurn() throws GameActionException {
        cachedMapInfos = Robot.rc.senseNearbyMapInfos();
        cachedAllBots = Robot.rc.senseNearbyRobots();

        int allyCount = 0;
        int enemyCount = 0;
        int enemyRatCount = 0;
        int enemyKingCount = 0;
        int catCount = 0;
        for (RobotInfo bot : cachedAllBots) {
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
        for (RobotInfo bot : cachedAllBots) {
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

        for (MapInfo mi : cachedMapInfos) {
            MapLocation mloc = mi.getMapLocation();
            int x = mloc.x;
            int y = mloc.y;

            persistentMap[x][y] |= SEEN_BIT;

            if (mi.hasCheeseMine() && (persistentMap[x][y] & CHEESE_MINE_BIT) == 0) {
                persistentMap[x][y] |= CHEESE_MINE_BIT;
            }

            if (!mi.isPassable() && (persistentMap[x][y] & WALL_BIT) == 0) {
                persistentMap[x][y] |= WALL_BIT;
            }

            if (mi.isDirt() && (persistentMap[x][y] & DIRT_BIT) == 0) {
                persistentMap[x][y] |= DIRT_BIT;
            } else {
                // make sure any cleared dirt is reflected
                persistentMap[x][y] &= ~DIRT_BIT;
            }
        }
    }

    // ============================================================================
    // PERSISTENT DATA QUERIES
    // ============================================================================

    /**
     * Checks if a location has been seen before.
     *
     * @param x The x coordinate
     * @param y The y coordinate
     * @return true if the location has been seen, false otherwise
     */
    public static boolean hasSeen(int x, int y) {
        return (persistentMap[x][y] & SEEN_BIT) == SEEN_BIT;
    }

    /**
     * Checks if a location has been seen before.
     *
     * @param loc The location to check
     * @return true if the location has been seen, false otherwise
     */
    public static boolean hasSeen(MapLocation loc) {
        return hasSeen(loc.x, loc.y);
    }

    /**
     * Checks if a location has a cheese mine.
     *
     * @param x The x coordinate
     * @param y The y coordinate
     * @return true if the location has a cheese mine, false otherwise
     */
    public static boolean hasCheeseMine(int x, int y) {
        return (persistentMap[x][y] & CHEESE_MINE_BIT) == CHEESE_MINE_BIT;
    }

    /**
     * Checks if a location has a cheese mine.
     *
     * @param loc The location to check
     * @return true if the location has a cheese mine, false otherwise
     */
    public static boolean hasCheeseMine(MapLocation loc) {
        return hasCheeseMine(loc.x, loc.y);
    }

    /**
     * Checks if a location is a wall.
     *
     * @param x The x coordinate
     * @param y The y coordinate
     * @return true if the location is a wall, false otherwise
     */
    public static boolean isWall(int x, int y) {
        return (persistentMap[x][y] & WALL_BIT) == WALL_BIT;
    }

    /**
     * Checks if a location is a wall.
     *
     * @param loc The location to check
     * @return true if the location is a wall, false otherwise
     */
    public static boolean isWall(MapLocation loc) {
        return isWall(loc.x, loc.y);
    }

    /**
     * Checks if a location is passable based on wall data.
     *
     * @param x The x coordinate
     * @param y The y coordinate
     * @return true if the location is passable, false otherwise
     */
    public static boolean isPassable(int x, int y) {
        return !isWall(x, y);
    }

    /**
     * Checks if a location is passable based on wall data.
     *
     * @param loc The location to check
     * @return true if the location is passable, false otherwise
     */
    public static boolean isPassable(MapLocation loc) {
        return isPassable(loc.x, loc.y);
    }

    /**
     * Checks if a location is dirt.
     *
     * @param x The x coordinate
     * @param y The y coordinate
     * @return true if the location has dirt, false otherwise
     */
    public static boolean isDirt(int x, int y) {
        return (persistentMap[x][y] & DIRT_BIT) == DIRT_BIT;
    }

    /**
     * Checks if a location is dirt.
     *
     * @param loc The location to check
     * @return true if the location has dirt, false otherwise
     */
    public static boolean isDirt(MapLocation loc) {
        return isDirt(loc.x, loc.y);
    }

    /**
     * Clears the dirt bit for a location (e.g., after removing dirt).
     *
     * @param loc The location to clear dirt for
     */
    public static void clearDirt(MapLocation loc) {
        clearDirt(loc.x, loc.y);
    }

    /**
     * Clears the dirt bit for a location (e.g., after removing dirt).
     *
     * @param x The x coordinate
     * @param y The y coordinate
     */
    public static void clearDirt(int x, int y) {
        persistentMap[x][y] &= ~DIRT_BIT;
    }

    // ============================================================================
    // TURN-SPECIFIC DATA QUERIES
    // ============================================================================

    /**
     * Gets all MapInfos sensed this turn.
     *
     * @return Array of MapInfo from current vision, or empty array if none
     */
    public static MapInfo[] getMapInfos() {
        return cachedMapInfos != null ? cachedMapInfos:new MapInfo[0];
    }

    /**
     * Gets all bots sensed this turn.
     *
     * @return Array of RobotInfo from current vision, or empty array if none
     */
    public static RobotInfo[] getAllBots() {
        return cachedAllBots != null ? cachedAllBots:new RobotInfo[0];
    }

    /**
     * Gets all ally bots sensed this turn.
     *
     * @return Array of ally RobotInfo from current vision, or empty array if none
     */
    public static RobotInfo[] getAllyBots() {
        return cachedAllyBots != null ? cachedAllyBots:new RobotInfo[0];
    }

    /**
     * Gets all enemy bots sensed this turn.
     *
     * @return Array of enemy RobotInfo from current vision, or empty array if none
     */
    public static RobotInfo[] getEnemyBots() {
        return cachedEnemyBots != null ? cachedEnemyBots:new RobotInfo[0];
    }

    /**
     * Gets all enemy baby rats sensed this turn.
     *
     * @return Array of enemy baby rat RobotInfo from current vision, or empty array if none
     */
    public static RobotInfo[] getEnemyBabyRats() {
        return cachedEnemyBabyRats != null ? cachedEnemyBabyRats:new RobotInfo[0];
    }

    /**
     * Gets all enemy rat kings sensed this turn.
     *
     * @return Array of enemy rat king RobotInfo from current vision, or empty array if none
     */
    public static RobotInfo[] getEnemyRatKings() {
        return cachedEnemyRatKings != null ? cachedEnemyRatKings:new RobotInfo[0];
    }

    /**
     * Gets all cats sensed this turn.
     *
     * @return Array of cat RobotInfo from current vision, or empty array if none
     */
    public static RobotInfo[] getCats() {
        return cachedCats != null ? cachedCats:new RobotInfo[0];
    }

    /**
     * Debug method to print bit flags for a location.
     *
     * @param x The x coordinate
     * @param y The y coordinate
     */
    public static void debugBits(int x, int y) {
        int value = persistentMap[x][y];

        Debug.println("Debug for location (" + x + ", " + y + "):");
        Debug.println("Raw Value: " + value);
        Debug.println("Seen Bit: " + ((value & SEEN_BIT) == SEEN_BIT ? "TRUE":"FALSE"));
        Debug.println("Cheese Mine Bit: " + ((value & CHEESE_MINE_BIT) == CHEESE_MINE_BIT ? "TRUE":"FALSE"));
        Debug.println("Wall Bit: " + ((value & WALL_BIT) == WALL_BIT ? "TRUE":"FALSE"));
    }
}
