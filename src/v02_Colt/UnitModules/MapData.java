package v02_Colt.UnitModules;

import battlecode.common.*;
import v02_Colt.Constants;
import v02_Colt.Debug;
import v02_Colt.Fast.FastIntSet;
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
 * staleness is considered invalid.
 * <p>
 * STALENESS GUARANTEE: All public query methods for semi-persistent data perform
 * staleness validation. Expired data returns -1 or false. Callers don't need to
 * manually check staleness - it's built into every query method.
 * <p>
 * UPDATE POLICY: Semi-persistent data is only modified when:
 * 1. We sense a robot - stored immediately with current round
 * 2. We sense a tile with dirt - stored immediately with current round
 * 3. We sense an empty tile (no robot, no dirt) - slot is cleared
 * Tiles OUTSIDE our current vision are NEVER touched - stale data persists until
 * we can see that tile again and confirm/update.
 */
public class MapData {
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

    // Blank RobotInfo for carrying rat (when we only know it's carrying, not the carried rat's details)
    private static final RobotInfo BLANK_CARRYING_RAT = new RobotInfo(-1, Team.NEUTRAL, UnitType.BABY_RAT, 5,
        new MapLocation(0, 0), Direction.NORTH, 1, 0, null);

    static MapInfo[] cachedMapInfos;
    static RobotInfo[] cachedAllBots;
    static RobotInfo[] cachedAllyBots;
    static RobotInfo[] cachedEnemyBots;
    static RobotInfo[] cachedEnemyBabyRats;
    static RobotInfo[] cachedEnemyRatKings;
    static RobotInfo[] cachedCats;

    public static void init() {
        persistentMap = new int[Robot.W][Robot.H];
        semiPersistentMap = new long[Robot.W][Robot.H];
    }

    /**
     * Updates all turn-specific data by sensing once.
     * Should be called at the start of each turn, and optionally again if the unit moved.
     * This is the ONLY place where sensing methods should be called (unless u wanna call it elsewhere for bytecode
     * considerations).
     */
    public static void updateTurn() throws GameActionException {
        cachedMapInfos = Robot.rc.senseNearbyMapInfos();
        cachedAllBots = Robot.rc.senseNearbyRobots();

        int allyCount = 0;
        int enemyCount = 0;
        int enemyRatCount = 0;
        int enemyKingCount = 0;
        int catCount = 0;

        int botCount = cachedAllBots != null ? cachedAllBots.length:0;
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
            int x = loc.x;
            int y = loc.y;

            storeSemiRobot(x, y, bot, currentRound);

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

        int mapInfoCount = cachedMapInfos != null ? cachedMapInfos.length:0;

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

        if (Debug.MAP_DATA) {
            debugSemiPersistentCompact();
        }
    }

    private static void storeSemiRobot(int x, int y, RobotInfo bot, int round) {
        int type = encodeRobotType(bot.type);
        int team = encodeTeam(bot.team);
        int direction = bot.direction.ordinal();
        boolean carrying = (bot.carryingRobot != null);

        int health;
        if (type == TYPE_CAT) {
            health = Math.min(bot.health / CAT_HEALTH_DIVISOR, 511);
        } else {
            health = Math.min(bot.health, 511);
        }

        int cheese = Math.min(bot.cheeseAmount, 1023);

        semiPersistentMap[x][y] = ((long) (round & 0x7FF) << ROUND_SHIFT)
            | ((long) (type & 0x3) << TYPE_SHIFT)
            | ((long) (team & 0x3) << TEAM_SHIFT)
            | ((long) (health & 0x1FF) << HEALTH_SHIFT)
            | ((long) (direction & 0x7) << DIR_SHIFT)
            | ((long) (cheese & 0x3FF) << CHEESE_SHIFT)
            | ((long) (carrying ? 1:0) << CARRYING_SHIFT);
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

    public static int getMaxStaleness(int type, int cheeseAmount) {
        if (type == TYPE_BABY_RAT) {
            return Constants.STALE_BABY_RAT_BASE + (cheeseAmount / Constants.STALE_BABY_RAT_CHEESE_PER_TURN);
        }
        return getMaxStaleness(type);
    }

    public static int getMaxStaleness(int type) {
        switch (type) {
            case TYPE_RAT_KING:
                return Constants.STALE_RAT_KING_MAX;
            case TYPE_CAT:
                return Constants.STALE_CAT_MAX;
            case TYPE_DIRT:
                return Constants.STALE_DIRT_MAX;
            default:
                return Constants.STALE_BABY_RAT_BASE;
        }
    }

    public static boolean hasSeen(int x, int y) {
        return (persistentMap[x][y] & SEEN_BIT) != 0;
    }

    public static boolean hasSeen(MapLocation loc) {
        return hasSeen(loc.x, loc.y);
    }

    public static boolean hasCheeseMine(int x, int y) {
        return (persistentMap[x][y] & CHEESE_MINE_BIT) != 0;
    }

    public static boolean hasCheeseMine(MapLocation loc) {
        return hasCheeseMine(loc.x, loc.y);
    }

    /**
     * Manually marks a location as having a cheese mine (e.g., from comms).
     * Also marks the location as seen.
     *
     * @param x X coordinate
     * @param y Y coordinate
     */
    public static void addCheeseMine(int x, int y) {
        persistentMap[x][y] |= CHEESE_MINE_BIT | SEEN_BIT;
    }

    public static boolean isWall(int x, int y) {
        return (persistentMap[x][y] & WALL_BIT) != 0;
    }

    public static boolean isWall(MapLocation loc) {
        return isWall(loc.x, loc.y);
    }

    public static boolean isPassable(int x, int y) {
        return !isWall(x, y);
    }

    public static boolean isPassable(MapLocation loc) {
        return isPassable(loc.x, loc.y);
    }

    private static int extractRound(long data) {
        return (int) ((data >> ROUND_SHIFT) & ROUND_MASK);
    }

    private static int extractType(long data) {
        return (int) ((data >> TYPE_SHIFT) & TYPE_MASK);
    }

    private static int extractCheese(long data) {
        return (int) ((data >> CHEESE_SHIFT) & CHEESE_MASK);
    }

    public static boolean hasDirt(int x, int y) {
        long data = semiPersistentMap[x][y];
        int round = extractRound(data);
        if (round == 0) return false;
        if (extractType(data) != TYPE_DIRT) return false;
        return (Robot.rc.getRoundNum() - round) <= Constants.STALE_DIRT_MAX;
    }

    public static boolean hasDirt(MapLocation loc) {
        return hasDirt(loc.x, loc.y);
    }

    public static int getDirtStaleness(int x, int y) {
        if (!hasDirt(x, y)) return -1;
        return Robot.rc.getRoundNum() - extractRound(semiPersistentMap[x][y]);
    }

    public static void clearDirt(int x, int y) {
        long data = semiPersistentMap[x][y];
        if (extractRound(data) != 0 && extractType(data) == TYPE_DIRT) {
            semiPersistentMap[x][y] = 0;
        }
    }

    public static void clearDirt(MapLocation loc) {
        clearDirt(loc.x, loc.y);
    }

    public static boolean hasSemiRobot(int x, int y) {
        long data = semiPersistentMap[x][y];
        int round = extractRound(data);
        if (round == 0) return false;

        int type = extractType(data);
        if (type == TYPE_DIRT) return false;

        int staleness = Robot.rc.getRoundNum() - round;
        if (type == TYPE_BABY_RAT) {
            return staleness <= getMaxStaleness(TYPE_BABY_RAT, extractCheese(data));
        }
        return staleness <= getMaxStaleness(type);
    }

    public static boolean hasSemiRobot(MapLocation loc) {
        return hasSemiRobot(loc.x, loc.y);
    }

    public static int getSemiRobotType(int x, int y) {
        if (!hasSemiRobot(x, y)) return -1;
        return extractType(semiPersistentMap[x][y]);
    }

    public static int getSemiRobotType(MapLocation loc) {
        return getSemiRobotType(loc.x, loc.y);
    }

    public static int getSemiRobotTeam(int x, int y) {
        if (!hasSemiRobot(x, y)) return -1;
        return (int) ((semiPersistentMap[x][y] >> TEAM_SHIFT) & TEAM_MASK);
    }

    public static int getSemiRobotTeam(MapLocation loc) {
        return getSemiRobotTeam(loc.x, loc.y);
    }

    public static int getSemiRobotHealth(int x, int y) {
        if (!hasSemiRobot(x, y)) return -1;
        long data = semiPersistentMap[x][y];
        int health = (int) ((data >> HEALTH_SHIFT) & HEALTH_MASK);
        int type = extractType(data);
        if (type == TYPE_CAT) {
            return health * CAT_HEALTH_DIVISOR;
        }
        return health;
    }

    public static int getSemiRobotHealth(MapLocation loc) {
        return getSemiRobotHealth(loc.x, loc.y);
    }

    public static int getSemiRobotDirection(int x, int y) {
        if (!hasSemiRobot(x, y)) return -1;
        return (int) ((semiPersistentMap[x][y] >> DIR_SHIFT) & DIR_MASK);
    }

    public static int getSemiRobotDirection(MapLocation loc) {
        return getSemiRobotDirection(loc.x, loc.y);
    }

    public static int getSemiRobotCheeseAmount(int x, int y) {
        if (!hasSemiRobot(x, y)) return -1;
        return extractCheese(semiPersistentMap[x][y]);
    }

    public static int getSemiRobotCheeseAmount(MapLocation loc) {
        return getSemiRobotCheeseAmount(loc.x, loc.y);
    }

    public static boolean isSemiRobotCarrying(int x, int y) {
        if (!hasSemiRobot(x, y)) return false;
        return ((semiPersistentMap[x][y] >> CARRYING_SHIFT) & CARRYING_MASK) == 1;
    }

    public static boolean isSemiRobotCarrying(MapLocation loc) {
        return isSemiRobotCarrying(loc.x, loc.y);
    }

    public static int getSemiRobotRound(int x, int y) {
        if (!hasSemiRobot(x, y)) return -1;
        return extractRound(semiPersistentMap[x][y]);
    }

    public static int getSemiRobotRound(MapLocation loc) {
        return getSemiRobotRound(loc.x, loc.y);
    }

    public static int getSemiRobotStaleness(int x, int y) {
        if (!hasSemiRobot(x, y)) return -1;
        return Robot.rc.getRoundNum() - extractRound(semiPersistentMap[x][y]);
    }

    public static int getSemiRobotStaleness(MapLocation loc) {
        return getSemiRobotStaleness(loc.x, loc.y);
    }

    public static void clearSemiRobot(int x, int y) {
        long data = semiPersistentMap[x][y];
        if (extractRound(data) != 0 && extractType(data) != TYPE_DIRT) {
            semiPersistentMap[x][y] = 0;
        }
    }

    public static void clearSemiRobot(MapLocation loc) {
        clearSemiRobot(loc.x, loc.y);
    }

    public static boolean isSemiRobotEnemy(int x, int y) {
        int team = getSemiRobotTeam(x, y);
        if (team == -1) return false;
        return (Robot.team == Team.A) ? (team == TEAM_B):(team == TEAM_A);
    }

    public static boolean isSemiRobotEnemy(MapLocation loc) {
        return isSemiRobotEnemy(loc.x, loc.y);
    }

    public static boolean isSemiRobotFriendly(int x, int y) {
        int team = getSemiRobotTeam(x, y);
        if (team == -1) return false;
        return (Robot.team == Team.A) ? (team == TEAM_A):(team == TEAM_B);
    }

    public static boolean isSemiRobotFriendly(MapLocation loc) {
        return isSemiRobotFriendly(loc.x, loc.y);
    }

    /**
     * Gets a RobotInfo object for the robot stored at the given location in semi-persistent data.
     * Returns null if no valid robot data exists at that location.
     * 
     * @return RobotInfo object, or null if no valid robot data
     */
    public static RobotInfo getSemiRobotInfo(int x, int y) {
        if (!hasSemiRobot(x, y)) return null;
        
        long data = semiPersistentMap[x][y];
        int type = extractType(data);
        int teamEncoded = (int) ((data >> TEAM_SHIFT) & TEAM_MASK);
        int health = (int) ((data >> HEALTH_SHIFT) & HEALTH_MASK);
        int directionOrd = (int) ((data >> DIR_SHIFT) & DIR_MASK);
        int cheese = extractCheese(data);
        boolean carrying = ((data >> CARRYING_SHIFT) & CARRYING_MASK) == 1;
        
        UnitType unitType;
        if (type == TYPE_BABY_RAT) {
            unitType = UnitType.BABY_RAT;
        } else if (type == TYPE_RAT_KING) {
            unitType = UnitType.RAT_KING;
        } else if (type == TYPE_CAT) {
            unitType = UnitType.CAT;
        } else {
            return null; // Invalid type
        }
        
        Team team;
        if (teamEncoded == TEAM_A) {
            team = Team.A;
        } else if (teamEncoded == TEAM_B) {
            team = Team.B;
        } else {
            team = Team.NEUTRAL;
        }
        
        // Adjust health for cats
        if (type == TYPE_CAT) {
            health = health * CAT_HEALTH_DIVISOR;
        }
        
        Direction direction = Direction.values()[directionOrd];
        RobotInfo carryingRobot = carrying ? BLANK_CARRYING_RAT : null;
        
        MapLocation loc = new MapLocation(x, y);
        return new RobotInfo(-1, team, unitType, health, loc, direction, 1, cheese, carryingRobot);
    }

    /**
     * Gets a RobotInfo object for the robot stored at the given location in semi-persistent data.
     * 
     * @return RobotInfo object, or null if no valid robot data
     */
    public static RobotInfo getSemiRobotInfo(MapLocation loc) {
        return getSemiRobotInfo(loc.x, loc.y);
    }

    private static final MapLocation[] queryBuffer = new MapLocation[50];

    public static MapLocation[] getSemiEnemyBabyRats(MapLocation center, int radiusSq) {
        int currentRound = Robot.rc.getRoundNum();
        int enemyTeam = (Robot.team == Team.A) ? TEAM_B:TEAM_A;
        int cx = center.x;
        int cy = center.y;

        int minX, maxX, minY, maxY;
        if (radiusSq == 17) {
            minX = cx >= 5 ? cx - 5:0;
            maxX = cx + 5 < Robot.W ? cx + 5:Robot.W - 1;
            minY = cy >= 5 ? cy - 5:0;
            maxY = cy + 5 < Robot.H ? cy + 5:Robot.H - 1;
        } else {
            int linearRadius = radiusSq <= 100 ? (radiusSq / 4 + 1):(radiusSq <= 400 ? 10:20);
            minX = cx >= linearRadius ? cx - linearRadius:0;
            maxX = cx + linearRadius < Robot.W ? cx + linearRadius:Robot.W - 1;
            minY = cy >= linearRadius ? cy - linearRadius:0;
            maxY = cy + linearRadius < Robot.H ? cy + linearRadius:Robot.H - 1;
        }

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
                if (staleness <= maxStale) {
                    queryBuffer[count++] = new MapLocation(x, y);
                }
            }
        }

        MapLocation[] result = new MapLocation[count];
        System.arraycopy(queryBuffer, 0, result, 0, count);
        return result;
    }

    public static MapLocation[] getSemiEnemyRatKings(MapLocation center, int radiusSq) {
        int currentRound = Robot.rc.getRoundNum();
        int enemyTeam = (Robot.team == Team.A) ? TEAM_B:TEAM_A;
        int cx = center.x;
        int cy = center.y;

        int minX, maxX, minY, maxY;
        if (radiusSq == 17) {
            minX = cx >= 5 ? cx - 5:0;
            maxX = cx + 5 < Robot.W ? cx + 5:Robot.W - 1;
            minY = cy >= 5 ? cy - 5:0;
            maxY = cy + 5 < Robot.H ? cy + 5:Robot.H - 1;
        } else {
            int linearRadius = radiusSq <= 100 ? (radiusSq / 4 + 1):(radiusSq <= 400 ? 10:20);
            minX = cx >= linearRadius ? cx - linearRadius:0;
            maxX = cx + linearRadius < Robot.W ? cx + linearRadius:Robot.W - 1;
            minY = cy >= linearRadius ? cy - linearRadius:0;
            maxY = cy + linearRadius < Robot.H ? cy + linearRadius:Robot.H - 1;
        }

        int count = 0;
        int maxStale = Constants.STALE_RAT_KING_MAX;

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
                if (type != TYPE_RAT_KING) continue;

                int team = (int) ((data >> TEAM_SHIFT) & TEAM_MASK);
                if (team != enemyTeam) continue;

                int staleness = currentRound - round;
                if (staleness <= maxStale) {
                    queryBuffer[count++] = new MapLocation(x, y);
                }
            }
        }

        MapLocation[] result = new MapLocation[count];
        System.arraycopy(queryBuffer, 0, result, 0, count);
        return result;
    }

    public static MapLocation[] getSemiEnemyBabyRatsInRing(MapLocation center, int minRadiusSq, int maxRadiusSq) {
        int currentRound = Robot.rc.getRoundNum();
        int enemyTeam = (Robot.team == Team.A) ? TEAM_B:TEAM_A;
        int cx = center.x;
        int cy = center.y;

        int radius;
        if (maxRadiusSq <= 100) radius = 10;
        else if (maxRadiusSq <= 400) radius = 20;
        else if (maxRadiusSq <= 900) radius = 30;
        else radius = 50;
        int minX = cx >= radius ? cx - radius:0;
        int maxX = cx + radius < Robot.W ? cx + radius:Robot.W - 1;
        int minY = cy >= radius ? cy - radius:0;
        int maxY = cy + radius < Robot.H ? cy + radius:Robot.H - 1;

        int count = 0;
        for (int x = minX; x <= maxX && count < 50; x++) {
            for (int y = minY; y <= maxY && count < 50; y++) {
                int dx = x - cx;
                int dy = y - cy;
                int distSq = dx * dx + dy * dy;
                if (distSq < minRadiusSq || distSq > maxRadiusSq) continue;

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
                if (staleness <= maxStale) {
                    queryBuffer[count++] = new MapLocation(x, y);
                }
            }
        }

        MapLocation[] result = new MapLocation[count];
        System.arraycopy(queryBuffer, 0, result, 0, count);
        return result;
    }

    public static MapLocation[] getSemiEnemyRatKingsInRing(MapLocation center, int minRadiusSq, int maxRadiusSq) {
        int currentRound = Robot.rc.getRoundNum();
        int enemyTeam = (Robot.team == Team.A) ? TEAM_B:TEAM_A;
        int cx = center.x;
        int cy = center.y;

        int radius;
        if (maxRadiusSq <= 100) radius = 10;
        else if (maxRadiusSq <= 400) radius = 20;
        else if (maxRadiusSq <= 900) radius = 30;
        else radius = 50;
        int minX = cx >= radius ? cx - radius:0;
        int maxX = cx + radius < Robot.W ? cx + radius:Robot.W - 1;
        int minY = cy >= radius ? cy - radius:0;
        int maxY = cy + radius < Robot.H ? cy + radius:Robot.H - 1;

        int count = 0;
        int maxStale = Constants.STALE_RAT_KING_MAX;

        for (int x = minX; x <= maxX && count < 50; x++) {
            for (int y = minY; y <= maxY && count < 50; y++) {
                int dx = x - cx;
                int dy = y - cy;
                int distSq = dx * dx + dy * dy;
                if (distSq < minRadiusSq || distSq > maxRadiusSq) continue;

                long data = semiPersistentMap[x][y];
                int round = (int) ((data >> ROUND_SHIFT) & ROUND_MASK);
                if (round == 0) continue;

                int type = (int) ((data >> TYPE_SHIFT) & TYPE_MASK);
                if (type != TYPE_RAT_KING) continue;

                int team = (int) ((data >> TEAM_SHIFT) & TEAM_MASK);
                if (team != enemyTeam) continue;

                int staleness = currentRound - round;
                if (staleness <= maxStale) {
                    queryBuffer[count++] = new MapLocation(x, y);
                }
            }
        }

        MapLocation[] result = new MapLocation[count];
        System.arraycopy(queryBuffer, 0, result, 0, count);
        return result;
    }

    public static MapInfo[] getMapInfos() {
        return cachedMapInfos != null ? cachedMapInfos:new MapInfo[0];
    }


    /**
     * Get all semi-persistent cat locations within a radius.
     * Staleness is automatically validated - only returns fresh cat data.
     *
     * @param center The center location
     * @param radiusSq The radius squared to search within
     * @return Array of MapLocations where cats were seen (within staleness threshold)
     */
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
                if (staleness <= maxStale) {
                    queryBuffer[count++] = new MapLocation(x, y);
                }
            }
        }

        MapLocation[] result = new MapLocation[count];
        System.arraycopy(queryBuffer, 0, result, 0, count);
        return result;
    }

    /**
     * Get the closest semi-persistent cat location to a center point.
     * OPTIMIZED: Only searches vision range (20 units) for semi-persistent data.
     *
     * @param center The center location to search from
     * @return The closest cat location, or null if none found
     */
    public static MapLocation getSemiClosestCat(MapLocation center) {
        MapLocation closest = null;
        int minDistSq = Integer.MAX_VALUE;

        // First check cached cats (current vision) - these are always fresh
        RobotInfo[] currentCats = getCats();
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

    /**
     * Lightweight version: Only checks current vision cats.
     * Use this when you don't need persistent data (saves ~100+ bytecode).
     *
     * @param center The center location to search from
     * @return The closest visible cat location, or null if none found
     */
    public static MapLocation getClosestVisibleCat(MapLocation center) {
        RobotInfo[] currentCats = getCats();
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

    /**
     * Get the last known round when a cat was seen at a location.
     * Returns -1 if no cat data or data is stale.
     */
    public static int getSemiCatRound(MapLocation loc) {
        return getSemiCatRound(loc.x, loc.y);
    }

    public static int getSemiCatRound(int x, int y) {
        if (x < 0 || x >= Robot.W || y < 0 || y >= Robot.H) return -1;

        long data = semiPersistentMap[x][y];
        int round = (int) ((data >> ROUND_SHIFT) & ROUND_MASK);
        if (round == 0) return -1;

        int type = (int) ((data >> TYPE_SHIFT) & TYPE_MASK);
        if (type != TYPE_CAT) return -1;

        int currentRound = Robot.rc.getRoundNum();
        int staleness = currentRound - round;
        if (staleness > Constants.STALE_CAT_MAX) return -1;

        return round;
    }


    public static RobotInfo[] getAllBots() {
        return cachedAllBots != null ? cachedAllBots:new RobotInfo[0];
    }

    public static RobotInfo[] getAllyBots() {
        return cachedAllyBots != null ? cachedAllyBots:new RobotInfo[0];
    }

    public static RobotInfo[] getEnemyBots() {
        return cachedEnemyBots != null ? cachedEnemyBots:new RobotInfo[0];
    }

    public static RobotInfo[] getEnemyBabyRats() {
        return cachedEnemyBabyRats != null ? cachedEnemyBabyRats:new RobotInfo[0];
    }

    public static RobotInfo[] getEnemyRatKings() {
        return cachedEnemyRatKings != null ? cachedEnemyRatKings:new RobotInfo[0];
    }

    public static RobotInfo[] getCats() {
        return cachedCats != null ? cachedCats:new RobotInfo[0];
    }

    private static void debugSemiPersistentCompact() {
        MapLocation myLoc = Robot.rc.getLocation();
        int mx = myLoc.x;
        int my = myLoc.y;
        int currentRound = Robot.rc.getRoundNum();
        
        int brCount = 0, rkCount = 0, catCount = 0, dirtCount = 0;
        int radius = 5;
        int minX = mx >= radius ? mx - radius:0;
        int maxX = mx + radius < Robot.W ? mx + radius:Robot.W - 1;
        int minY = my >= radius ? my - radius:0;
        int maxY = my + radius < Robot.H ? my + radius:Robot.H - 1;

        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                long data = semiPersistentMap[x][y];
                int round = (int) ((data >> ROUND_SHIFT) & ROUND_MASK);
                if (round == 0) continue;

                int type = (int) ((data >> TYPE_SHIFT) & TYPE_MASK);
                int staleness = currentRound - round;

                if (type == TYPE_DIRT) {
                    if (staleness <= Constants.STALE_DIRT_MAX) dirtCount++;
                } else {
                    int cheese = (int) ((data >> CHEESE_SHIFT) & CHEESE_MASK);
                    int maxStale = getMaxStaleness(type, cheese);
                    if (staleness <= maxStale) {
                        if (type == TYPE_BABY_RAT) brCount++;
                        else if (type == TYPE_RAT_KING) rkCount++;
                        else catCount++;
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
}
