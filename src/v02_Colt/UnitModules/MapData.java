package v02_Colt.UnitModules;

import battlecode.common.*;
import v02_Colt.Constants;
import v02_Colt.Debug;
import v02_Colt.Robot;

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

    // Blank RobotInfo for carrying rat (not doing anything with carrying rat robotinfo yet, can add tho)
    private static final RobotInfo BLANK_CARRYING_RAT = new RobotInfo(-1, Team.NEUTRAL, UnitType.BABY_RAT, 5,
        new MapLocation(0, 0), Direction.NORTH, 1, 0, null);

    static MapInfo[] cachedMapInfos;
    static RobotInfo[] cachedAllBots;
    static RobotInfo[] cachedAllyBots;
    static RobotInfo[] cachedEnemyBots;
    static RobotInfo[] cachedEnemyBabyRats;
    static RobotInfo[] cachedEnemyRatKings;
    static RobotInfo[] cachedCats;
    
    // Cached Direction array to avoid Direction.values() creating new array each call
    private static final Direction[] DIRECTIONS = Direction.values();

    //endregion

    //region ============= INITIALIZATION =============

    public static void init() {
        persistentMap = new int[Robot.W][Robot.H];
        semiPersistentMap = new long[Robot.W][Robot.H];
    }

    //endregion

    //region ============= UPDATE METHODS =============

    // Empty arrays for when caches are null
    private static final RobotInfo[] EMPTY_ROBOT_ARRAY = new RobotInfo[0];
    private static final MapInfo[] EMPTY_MAPINFO_ARRAY = new MapInfo[0];

    /**
     * Updates all turn-specific data by sensing once.
     * Should be called at the start of each turn.
     * This is the most expensive update - use lighter variants when possible.
     * ~Cost: 2 sense calls + O(bots + mapInfos) iteration
     */
    public static void updateTurn() throws GameActionException {
        Debug.bytecodeBefore("MapData.updateTurn");
        updateRobots();
        updateMapInfos();
        
        if (Debug.MAP_DATA) {
            debugSemiPersistentCompact();
        }
        Debug.bytecodeAfter("MapData.updateTurn");
    }

    /**
     * Updates only robot caches (allies, enemies, cats).
     * Use after movement or when you need fresh robot positions.
     * ~Cost: 1 sense call + O(bots) iteration
     */
    public static void updateRobots() throws GameActionException {
        Debug.bytecodeBefore("MapData.updateRobots");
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
        Debug.bytecodeAfter("MapData.updateRobots");
    }

    /**
     * Updates only the cat cache.
     * Ultra-lightweight for kiting - only senses neutral team (cats).
     * ~Cost: 1 sense call (filtered) + O(cats) iteration
     */
    public static void updateCatsOnly() throws GameActionException {
        // Cats are on Team.NEUTRAL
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
        Debug.bytecodeBefore("MapData.updateMapInfos");
        cachedMapInfos = Robot.rc.senseNearbyMapInfos();
        int currentRound = Robot.rc.getRoundNum();
        int mapInfoCount = cachedMapInfos != null ? cachedMapInfos.length : 0;

        for (int i = 0; i < mapInfoCount; i++) {
            MapInfo mi = cachedMapInfos[i];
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
        Debug.bytecodeAfter("MapData.updateMapInfos");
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

    /**
     * Stores the robot's data in the semi-persistent map. Used by updateTurn() to store the robot's data.
     *
     * @param x     The x coordinate of the robot.
     * @param y     The y coordinate of the robot.
     * @param bot   The robot's info.
     * @param round The round number.
     */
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

    public static void addCheeseMine(MapLocation loc) {
        persistentMap[loc.x][loc.y] |= CHEESE_MINE_BIT | SEEN_BIT;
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

    private static final MapLocation[] queryBuffer = new MapLocation[50];
    private static final RobotInfo[] robotInfoBuffer = new RobotInfo[50];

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

    public static RobotInfo getSemiRobotInfo(MapLocation loc) {
        if (!hasSemiRobot(loc)) return null;

        int x = loc.x;
        int y = loc.y;
        long data = semiPersistentMap[x][y];
        int type = extractType(data);
        int teamEncoded = (int) ((data >> TEAM_SHIFT) & TEAM_MASK);
        int health = (int) ((data >> HEALTH_SHIFT) & HEALTH_MASK);
        int directionOrd = (int) ((data >> DIR_SHIFT) & DIR_MASK);
        int cheese = extractCheese(data);
        boolean carrying = ((data >> CARRYING_SHIFT) & CARRYING_MASK) == 1;

        UnitType unitType = switch (type) {
            case TYPE_BABY_RAT -> UnitType.BABY_RAT;
            case TYPE_RAT_KING -> UnitType.RAT_KING;
            case TYPE_CAT -> UnitType.CAT;
            default -> null;
        };
        if (unitType == null) return null;

        Team team = switch (teamEncoded) {
            case TEAM_A -> Team.A;
            case TEAM_B -> Team.B;
            default -> Team.NEUTRAL;
        };

        if (type == TYPE_CAT) {
            health = health * CAT_HEALTH_DIVISOR;
        }

        Direction direction = DIRECTIONS[directionOrd];
        RobotInfo carryingRobot = carrying ? BLANK_CARRYING_RAT : null;

        return new RobotInfo(-1, team, unitType, health, loc, direction, 1, cheese, carryingRobot);
    }

    /**
     * Check if there are any enemy baby rats.
     */
    public static boolean getSemiIsEnemyRatNearby(MapLocation center, int radiusSq) {
        int currentRound = Robot.rc.getRoundNum();
        int enemyTeam = (Robot.team == Team.A) ? TEAM_B : TEAM_A;
        int[] bounds = new int[4];
        calculateQueryBounds(center, radiusSq, bounds);
        int minX = bounds[0], maxX = bounds[1], minY = bounds[2], maxY = bounds[3];
        int cx = center.x;
        int cy = center.y;

        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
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
                int maxStale = Constants.STALE_BABY_RAT_BASE + (cheese / Constants.STALE_BABY_RAT_CHEESE_PER_TURN);
                if (staleness > maxStale) {
                    semiPersistentMap[x][y] = 0;
                    continue;
                }

                return true;
            }
        }

        return false;
    }

    /**
     * Check if there are any enemy rat kings.
     */
    public static boolean getSemiIsEnemyRatKingNearby(MapLocation center, int radiusSq) {
        int currentRound = Robot.rc.getRoundNum();
        int enemyTeam = (Robot.team == Team.A) ? TEAM_B : TEAM_A;
        int maxStale = Constants.STALE_RAT_KING_MAX;
        int[] bounds = new int[4];
        calculateQueryBounds(center, radiusSq, bounds);
        int minX = bounds[0], maxX = bounds[1], minY = bounds[2], maxY = bounds[3];
        int cx = center.x;
        int cy = center.y;

        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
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

                return true;
            }
        }

        return false;
    }

    /**
     * Check if there are any cats.
     */
    public static boolean getSemiIsCatNearby(MapLocation center, int radiusSq) {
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

        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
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

                return true;
            }
        }

        return false;
    }

    /**
     * Get all locations of enemy baby rats.
     * @return
     */
    public static MapLocation[] getSemiEnemyBabyRats(MapLocation center, int radiusSq) {
        int currentRound = Robot.rc.getRoundNum();
        int enemyTeam = (Robot.team == Team.A) ? TEAM_B : TEAM_A;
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

                int type = (int) ((data >> TYPE_SHIFT) & TYPE_MASK);
                if (type != TYPE_BABY_RAT) continue;

                int team = (int) ((data >> TEAM_SHIFT) & TEAM_MASK);
                if (team != enemyTeam) continue;

                int staleness = currentRound - round;
                int cheese = (int) ((data >> CHEESE_SHIFT) & CHEESE_MASK);
                int maxStale = Constants.STALE_BABY_RAT_BASE + (cheese / Constants.STALE_BABY_RAT_CHEESE_PER_TURN);
                if (staleness > maxStale) {
                    semiPersistentMap[x][y] = 0;
                    continue;
                }

                queryBuffer[count++] = new MapLocation(x, y);
            }
        }

        MapLocation[] result = new MapLocation[count];
        System.arraycopy(queryBuffer, 0, result, 0, count);
        return result;
    }

    public static RobotInfo[] getSemiEnemyBabyRatsInfo(MapLocation center, int radiusSq) {
        int currentRound = Robot.rc.getRoundNum();
        int enemyTeam = (Robot.team == Team.A) ? TEAM_B : TEAM_A;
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

                int type = (int) ((data >> TYPE_SHIFT) & TYPE_MASK);
                if (type != TYPE_BABY_RAT) continue;

                int team = (int) ((data >> TEAM_SHIFT) & TEAM_MASK);
                if (team != enemyTeam) continue;

                int staleness = currentRound - round;
                int cheese = (int) ((data >> CHEESE_SHIFT) & CHEESE_MASK);
                int maxStale = Constants.STALE_BABY_RAT_BASE + (cheese / Constants.STALE_BABY_RAT_CHEESE_PER_TURN);
                if (staleness > maxStale) {
                    semiPersistentMap[x][y] = 0;
                    continue;
                }

                // Build RobotInfo directly
                int health = (int) ((data >> HEALTH_SHIFT) & HEALTH_MASK);
                int directionOrd = (int) ((data >> DIR_SHIFT) & DIR_MASK);
                boolean carrying = ((data >> CARRYING_SHIFT) & CARRYING_MASK) == 1;

                Team teamObj = decodeTeam(team);

                Direction direction = DIRECTIONS[directionOrd];
                RobotInfo carryingRobot = carrying ? BLANK_CARRYING_RAT : null;
                MapLocation loc = new MapLocation(x, y);

                robotInfoBuffer[count++] = new RobotInfo(-1, teamObj, UnitType.BABY_RAT, health, loc, direction, 1, cheese, carryingRobot);
            }
        }

        RobotInfo[] result = new RobotInfo[count];
        System.arraycopy(robotInfoBuffer, 0, result, 0, count);
        return result;
    }

    public static MapLocation[] getSemiEnemyRatKings(MapLocation center, int radiusSq) {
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

                queryBuffer[count++] = new MapLocation(x, y);
            }
        }

        MapLocation[] result = new MapLocation[count];
        System.arraycopy(queryBuffer, 0, result, 0, count);
        return result;
    }

    public static RobotInfo[] getSemiEnemyRatKingsInfo(MapLocation center, int radiusSq) {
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

                // Build RobotInfo directly
                int health = (int) ((data >> HEALTH_SHIFT) & HEALTH_MASK);
                int directionOrd = (int) ((data >> DIR_SHIFT) & DIR_MASK);
                int cheese = extractCheese(data);
                boolean carrying = ((data >> CARRYING_SHIFT) & CARRYING_MASK) == 1;

                Team teamObj = decodeTeam(team);

                Direction direction = DIRECTIONS[directionOrd];
                RobotInfo carryingRobot = carrying ? BLANK_CARRYING_RAT : null;
                MapLocation loc = new MapLocation(x, y);

                robotInfoBuffer[count++] = new RobotInfo(-1, teamObj, UnitType.RAT_KING, health, loc, direction, 1, cheese, carryingRobot);
            }
        }

        RobotInfo[] result = new RobotInfo[count];
        System.arraycopy(robotInfoBuffer, 0, result, 0, count);
        return result;
    }

    public static MapInfo[] getMapInfos() {
        return cachedMapInfos != null ? cachedMapInfos : new MapInfo[0];
    }

    public static MapLocation[] getSemiCats(MapLocation center, int radiusSq) {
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

                queryBuffer[count++] = new MapLocation(x, y);
            }
        }

        MapLocation[] result = new MapLocation[count];
        System.arraycopy(queryBuffer, 0, result, 0, count);
        return result;
    }

    public static MapLocation getSemiClosestCat(MapLocation center) {
        MapLocation closest = null;
        int minDistSq = Integer.MAX_VALUE;

        // First check cached cats (current vision) - these are always fresh
        RobotInfo[] currentCats = getCachedCats();
        for (RobotInfo cat : currentCats) {
            int distSq = center.distanceSquaredTo(cat.getLocation());
            if (distSq < minDistSq) {
                minDistSq = distSq;
                closest = cat.getLocation();
            }
        }

        // If we found a cat in vision, return it (most accurate)
        if (closest != null) {
            return closest;
        }

        // Only check semi-persistent if nothing in vision
        // Use vision range (20) instead of 400 to save bytecode
        MapLocation[] semiCats = getSemiCats(center, 20); // Vision range only
        for (MapLocation catLoc : semiCats) {
            int distSq = center.distanceSquaredTo(catLoc);
            if (distSq < minDistSq) {
                minDistSq = distSq;
                closest = catLoc;
            }
        }

        return closest;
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

    public static int getSemiCatRound(MapLocation loc) {
        int x = loc.x;
        int y = loc.y;
        if (x < 0 || x >= Robot.W || y < 0 || y >= Robot.H) return -1;

        long data = semiPersistentMap[x][y];
        int round = (int) ((data >> ROUND_SHIFT) & ROUND_MASK);
        if (round == 0) return -1;

        int type = (int) ((data >> TYPE_SHIFT) & TYPE_MASK);
        if (type != TYPE_CAT) return -1;

        int currentRound = Robot.rc.getRoundNum();
        int staleness = currentRound - round;
        if (staleness > Constants.STALE_CAT_MAX) {
            semiPersistentMap[x][y] = 0;
            return -1;
        }

        return round;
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
