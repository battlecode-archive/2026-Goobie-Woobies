package v49_TheNutcracker;

import battlecode.common.*;
import v49_TheNutcracker.Fast.FastLocIntMap;

public class RatKing extends Robot {
    private static final int[] otherRatKingPreviousAlive = new int[GameConstants.MAX_NUMBER_OF_RAT_KINGS];
    private static final int[] otherRatKingTurnsWithoutFlip = new int[GameConstants.MAX_NUMBER_OF_RAT_KINGS];
    private int flippedAliveBitThisTurn = -1;
    boolean hasMicro = false;
    static int spawnedRats = 0;
    static int cheeseSpentSpawning = 0;
    static boolean spawnedRatKing = false;

    private static MapLocation target;

    static int rallyPointSetTurn = -1;
    static int rallyPointDistance = 0;
    private static final int RALLY_SUCCESS_COOLDOWN_ROUNDS = 10;
    private static final int RALLY_TIMEOUT_BLACKLIST_ROUNDS = 300;
    private static final FastLocIntMap rallyTimeoutBlacklist = new FastLocIntMap();

    private static final int MIN_CHEESE_FOR_RALLY = 1000;

    public static final MapLocation[] cachedRatKingLocs = new MapLocation[GameConstants.MAX_NUMBER_OF_RAT_KINGS];
    public static int cachedLivingRatKingCount = 0;
    private static int cachedRatKingInfoRound = -1;

    public RatKing(RobotController rc) throws GameActionException {
        super(rc);
        RatKingMicroManager.init();
        SpawnManager.doDirs();
    }

    @Override
    void beforeTurn() throws GameActionException {
        Debug.printBytecode("RK beforeTurn start", 13094);
        cacheRatKingInfoIfNeeded();
        Debug.printBytecode("RK after cacheRatKingInfo", 13094);

        if ((turnCount >= 3) || !(CommsArray.ratKingIndex == 0 && SymmetryManager.isSymmetryDetermined()
            && CommsArray.isSymmetryGloballyKnown()
            && !CommsArray.isCheeseMinesRewritten())) {
            MapData.updateMapInfos();
        }
        Debug.printBytecode("RK after MapData.updateMapInfos", 13094);

        if ((turnCount == 0) && !SymmetryManager.isSymmetryDetermined()) {
            SymmetryManager.setBase(Robot.centerLoc);
        }

        MovementManager.update();
        Debug.printBytecode("RK after MovementManager.update", 13094);
        if (turnCount >= 2) {
            CommsArray.syncSymmetryFromGlobalArray();
            CommsSqueak.readSqueaks();
            CommsArray.writeSymmetryToSharedArrayIfKnown();
        }
        Debug.printBytecode("RK after Comms sync/squeak", 13094);

        RatKingMicroManager.computeMicroArray();
        hasMicro = RatKingMicroManager.doMicro();
        Debug.printBytecode("RK after MicroManager", 13094);
        Debug.addIndicatorString("HasMicro: " + hasMicro);

        int sharedArrayCount = CommsArray.getLocationsInSharedArraySize();
        boolean rewritten = CommsArray.isCheeseMinesRewritten();
        String cheeseMineInfo = "CM: " + sharedArrayCount;
        if (rewritten) {
            cheeseMineInfo += " (" + (sharedArrayCount * 2) + ")";
        }
        Debug.addIndicatorString(cheeseMineInfo);
        Debug.addIndicatorString("KCM: " + MapData.knownCheeseMines.size);

//        if (turnCount > 3) {
//            MapData.knownCheeseMines.updateIterable();
//            for (MapLocation l : MapData.knownCheeseMines.locs) {
//                if (l == null)
//                    break;
//                Debug.setIndicatorDot(l, 0, 255, 0);
//            }
//        }
        Debug.printBytecode("RK beforeTurn end", 13094);
    }

    @Override
    public void turn() throws GameActionException {
        Debug.printBytecode("RK turn start", 13094);
        disintegrateIfShould();
        Debug.printBytecode("RK after disintegrateIfShould", 13094);

        MapLocation m = getThreat();
        if (getThreat() != null)
            SpawnManager.spawnDefense(m);
        Debug.printBytecode("RK after getThreat/spawnDefense", 13094);

        tryBuild();
        trySpawn();
        Debug.printBytecode("RK after tryBuild/trySpawn", 13094);
        AttackManager.attack();
        CheeseManager.tryGrabCheese();
        Debug.printBytecode("RK after attack/grabCheese", 13094);

        target = getTarget();
        Debug.printBytecode("RK after getTarget", 13094);
        Debug.addIndicatorString("TARGET: " + target);
        tryDig();
        move();
        tryDig();
        Debug.printBytecode("RK turn end", 13094);
    }

    @Override
    void afterTurn() throws GameActionException {
        Debug.printBytecode("RK afterTurn start", 13094);
        flippedAliveBitThisTurn = CommsArray.writeRatKingLocHealthAndFlipAlive(flippedAliveBitThisTurn, rc.getHealth());
        Debug.printBytecode("RK after writeRatKingLocHealth", 13094);

        if (turnCount > 2)
            trySetFormationRallyPoint();
        Debug.printBytecode("RK after trySetFormationRallyPoint", 13094);

        int spareBytecode = Clock.getBytecodesLeft() - 500;
        if (spareBytecode > 2000) {
            if (CommsArray.isCheeseMinesInitialized()) {
                if (CommsArray.ratKingIndex == 0 && SymmetryManager.isSymmetryDetermined()
                    && CommsArray.isSymmetryGloballyKnown()
                    && !CommsArray.isCheeseMinesRewritten()) {
                    Debug.println("RAT KING: Attempting to rewrite cheese mines. Spare bytecode: " + spareBytecode);
                    CommsArray.rewriteCheeseMines(spareBytecode);
                }
            } else {
                CommsArray.initCheeseMines(spareBytecode);
            }
        }

        if (turnCount > 1) {
            checkOtherRatKingsForDeath();
        }
        Debug.printBytecode("RK afterTurn end", 13094);
    }

    void move() throws GameActionException {
        if (hasMicro || !rc.isMovementReady())
            return;
        BugNav.moveTo(target);
    }

    MapLocation getTarget() throws GameActionException {
        Debug.printBytecode("RK getTarget start", 13094);
        MapLocation myLoc = rc.getLocation();
        boolean hasClaimed = hasClaimedCheeseMine(myLoc);

        // Clear explore blacklist if we don't have a claimed mine
        if (!hasClaimed && !MapData.exploreBlacklistCheeseMines.isEmpty())
            MapData.exploreBlacklistCheeseMines.clear();

        MapLocation result = null;

        // If no claimed cheese mine, find closest available mine not near other kings
        if (!hasClaimed) {
            result = getClosestAvailableCheeseMine(myLoc);
            Debug.addIndicatorString("No claimed mine, exploring: " + result);
        }

        // Default to center if no result
        if (result == null) {
            result = Robot.centerLoc;
        }

        // Check for nearby cheese to grab
        MapLocation cheeseTarget = CheeseManager.findNearestCheese();
        Debug.printBytecode("RK getTarget after findNearestCheese", 13094);
        if (cheeseTarget != null && Util.chebyshevDistanceTo(cheeseTarget, result) >= 2)
            result = cheeseTarget;

        return result;
    }

    private boolean hasClaimedCheeseMine(MapLocation myLoc) {
        for (int i = 0; i < MapData.knownCheeseMines.size; i++) {
            MapLocation mine = MapData.knownCheeseMines.locs[i];
            if (mine == null) continue;
            if (Util.chebyshevDistanceTo(myLoc, mine) <= 3) {
                return true;
            }
        }
        return false;
    }

    /**
     * Get the closest known cheese mine that isn't near any other rat kings.
     */
    private MapLocation getClosestAvailableCheeseMine(MapLocation myLoc) {
        MapLocation closest = null;
        int closestDist = Integer.MAX_VALUE;

        for (int i = 0; i < MapData.knownCheeseMines.size; i++) {
            MapLocation mine = MapData.knownCheeseMines.locs[i];
            if (mine == null) continue;

            // Skip if another king is near this mine (but not us)
            if (isNearOtherRatKing(mine, myLoc))
                continue;

            int dist = Util.chebyshevDistanceTo(myLoc, mine);
            if (dist < closestDist) {
                closestDist = dist;
                closest = mine;
            }
        }

        return closest;
    }

    /**
     * Returns true if there's another rat king (not self) within 3 tiles of this location.
     */
    private boolean isNearOtherRatKing(MapLocation loc, MapLocation myLoc) {
        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            MapLocation kingLoc = cachedRatKingLocs[i];
            if (kingLoc == null) continue;
            // Skip our own location
            if (Util.chebyshevDistanceTo(kingLoc, myLoc) <= 1) continue;
            // Check if this king is near the target location
            if (Util.chebyshevDistanceTo(kingLoc, loc) <= 3) {
                return true;
            }
        }
        return false;
    }

    void disintegrateIfShould() throws GameActionException {
        Debug.printBytecode("RK disintegrateIfShould start", 13094);

        // Need at least 2 rat kings to consider disintegrating
        if (cachedLivingRatKingCount < 2) {
            return;
        }

        int curRound = rc.getRoundNum();
        if (curRound <= 50) {
            return;
        }

        // Check disintegrate cooldown
        int curDecade = curRound / 10;
        int lastDecade = CommsArray.readLastRatKingDisintegratedDecade();
        if ((curDecade - lastDecade) <= 2) {
            int decadesSince = curDecade - lastDecade;
            Debug.addIndicatorString("Disint: Cooldown (decadesSince=" + decadesSince + ")");
            return;
        }

        // Only consider disintegrating if economy is negative
        if (Robot.avgGlobalCheeseDeltaPerTurn40 >= 0) {
            return;
        }

        // Priority 1: King without claimed cheese mine should disintegrate
        // Check if any king lacks a claimed mine
        int kingWithoutClaim = -1;
        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            if (!CommsArray.isRatKingAlive(i)) continue;
            MapLocation kingLoc = cachedRatKingLocs[i];
            if (kingLoc == null) continue;

            if (!hasClaimedCheeseMineForLoc(kingLoc)) {
                kingWithoutClaim = i;
                break;
            }
        }

        if (kingWithoutClaim != -1) {
            if (kingWithoutClaim == CommsArray.ratKingIndex) {
                Debug.addIndicatorString("Disint: No claimed mine, econ=" + Robot.avgGlobalCheeseDeltaPerTurn40);
                CommsArray.writeLastRatKingDisintegratedDecade(curDecade);
                rc.disintegrate();
                return;
            }
            Debug.addIndicatorString("Disint: Another king has no claim");
            return;
        }

        // Priority 2: All have claimed - lowest health disintegrates
        // Priority 3: If same health - furthest from center disintegrates
        int bestIdx = -1;
        int lowestHealth = Integer.MAX_VALUE;
        int furthestDistToCenter = -1;

        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            if (!CommsArray.isRatKingAlive(i)) continue;
            MapLocation loc = cachedRatKingLocs[i];
            if (loc == null) continue;

            int health = CommsArray.readRatKingHealth(i);
            if (health < 0) continue;

            int distToCenter = loc.distanceSquaredTo(Robot.centerLoc);

            // Lower health = should disintegrate
            // Same health, further from center = should disintegrate
            if (health < lowestHealth
                || (health == lowestHealth && distToCenter > furthestDistToCenter)
                || (health == lowestHealth && distToCenter == furthestDistToCenter && (bestIdx == -1 || i > bestIdx))) {
                bestIdx = i;
                lowestHealth = health;
                furthestDistToCenter = distToCenter;
            }
        }

        if (bestIdx == CommsArray.ratKingIndex) {
            Debug.addIndicatorString("Disint: Lowest HP or furthest, econ=" + Robot.avgGlobalCheeseDeltaPerTurn40);
            CommsArray.writeLastRatKingDisintegratedDecade(curDecade);
            rc.disintegrate();
            return;
        }
        Debug.addIndicatorString("Disint: Econ<0 (not me)");
        Debug.printBytecode("RK disintegrateIfShould end", 13094);
    }

    /**
     * Check if a specific location has a claimed cheese mine (within 3 tiles).
     */
    private boolean hasClaimedCheeseMineForLoc(MapLocation loc) {
        for (int i = 0; i < MapData.knownCheeseMines.size; i++) {
            MapLocation mine = MapData.knownCheeseMines.locs[i];
            if (mine == null) continue;
            if (Util.chebyshevDistanceTo(loc, mine) <= 3) {
                return true;
            }
        }
        return false;
    }


    void trySpawn() throws GameActionException {
        int globalCheese = rc.getGlobalCheese();
        // If above 3000 cheese, spawn regardless of limit
        if (globalCheese >= 3000) {
            SpawnManager.spawn();
            return;
        }

        // if (globalCheese < 100)
        // return;

        int maxRats = getMaxRatsForCheese(globalCheese);

        if (estimatedMaxRats > maxRats)
            return;
        SpawnManager.spawn();

        // TODO: if we still have action cooldown, then spawn FAILED, and we need to:
        // - Try spawn on every single spawnable tile
        // - If that fails, then SURELY blocked by dirt, so clear a dirt (any works,
        // maybe just closest to center idk)
    }

    int getMaxRatsForCheese(int globalCheese) {
        // if (globalCheese < 50)
        // return 0;
        // if (globalCheese < 200)
        // return 4;
        if (globalCheese < 400)
            return 8;
        // if (globalCheese < 800)
        // return 12;
        if (globalCheese < 1400)
            return 16;
        // if (globalCheese < 2000) // 55.81%
        // return 20;
        // 2000-2999: continue pattern with 24
        return 20;
    }

    void tryBuild() throws GameActionException {
        MapLocation me = rc.getLocation();
        MapLocation cat = null;
        RobotInfo[] robots = rc.senseNearbyRobots(Robot.visionRadiusSquared);
        for (RobotInfo r : robots) {
            if (r.getType() != UnitType.CAT)
                continue;
            cat = r.getLocation();
            break;
        }
        if (cat == null)
            return;

        Direction dir = me.directionTo(cat);
        MapLocation dirt = me.add(dir).add(dir);
        if (rc.canPlaceDirt(dirt))
            rc.placeDirt(dirt);

        BugNav.moveTo(rc.getLocation().add(dir.opposite()).add(dir.opposite()).add(dir.opposite()));
    }

    private void checkOtherRatKingsForDeath() throws GameActionException {
        Debug.printBytecode("RK checkOtherRatKingsForDeath start", 13094);
        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            if (i == CommsArray.ratKingIndex)
                continue;

            MapLocation ratKingLoc = cachedRatKingLocs[i];
            if (ratKingLoc == null) {
                otherRatKingPreviousAlive[i] = -1;
                otherRatKingTurnsWithoutFlip[i] = 0;
                continue;
            }

            boolean currentAlive = CommsArray.readRatKingAlive(i);
            int currentAliveInt = currentAlive ? 1 : 0;
            int previousAlive = otherRatKingPreviousAlive[i];

            if (previousAlive == -1) {
                otherRatKingPreviousAlive[i] = currentAliveInt;
                otherRatKingTurnsWithoutFlip[i] = 0;
            } else if (currentAliveInt == previousAlive) {
                otherRatKingTurnsWithoutFlip[i]++;
                if (otherRatKingTurnsWithoutFlip[i] >= 2 && Robot.turnCount > 1) {
                    CommsArray.clearRatKingSlot(i);
                    otherRatKingPreviousAlive[i] = -1;
                    otherRatKingTurnsWithoutFlip[i] = 0;
                }
            } else {
                otherRatKingPreviousAlive[i] = currentAliveInt;
                otherRatKingTurnsWithoutFlip[i] = 0;
            }
        }
        Debug.printBytecode("RK checkOtherRatKingsForDeath end", 13094);
    }

    private static void cacheRatKingInfoIfNeeded() throws GameActionException {
        int round = rc.getRoundNum();
        if (cachedRatKingInfoRound == round) {
            return;
        }
        cachedRatKingInfoRound = round;
        cachedLivingRatKingCount = 0;

        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            MapLocation loc = CommsArray.readRatKingLoc(i);
            cachedRatKingLocs[i] = loc;
            if (loc != null && CommsArray.isRatKingAlive(i)) {
                cachedLivingRatKingCount++;
            }
        }
    }

    MapLocation getThreat() throws GameActionException {
        Debug.printBytecode("RK getThreat start", 13094);
        RobotInfo[] enemies = rc.senseNearbyRobots(Robot.visionRadiusSquared, Robot.opponent);
        if (enemies.length == 0)
            return null;

        MapLocation bestAns = null;
        int enemyRats = 0;
        int bestDist = 0;
        for (RobotInfo r : enemies) {
            if (r.getType() != UnitType.BABY_RAT)
                continue;
            ++enemyRats;
            int d = r.getLocation().distanceSquaredTo(rc.getLocation());
            if (bestAns == null || d < bestDist) {
                bestDist = d;
                bestAns = r.getLocation();
            }
        }

        RobotInfo[] allies = rc.senseNearbyRobots(Robot.visionRadiusSquared, Robot.team);
        Debug.printBytecode("RK getThreat end", 13094);
        if (allies.length < enemyRats + 1)
            return bestAns;
        return null;
    }

    void trySetFormationRallyPoint() throws GameActionException {
        Debug.printBytecode("RK trySetFormationRallyPoint start", 13094);
        if (Robot.turnCount < 10 || rc.getRoundNum() < 20) return;
        if (rc.getRoundNum() - CommsArray.readLastRallySuccessRound() < RALLY_SUCCESS_COOLDOWN_ROUNDS) return;

        int ratKingsAlive = cachedLivingRatKingCount;
        boolean noRallyNeeded = ratKingsAlive == GameConstants.MAX_NUMBER_OF_RAT_KINGS
            || (ratKingsAlive >= GameConstants.MAX_NUMBER_OF_RAT_KINGS_AFTER_CUTOFF && rc.getRoundNum() >= GameConstants.RAT_KING_CUTOFF_ROUND)
            || rc.getGlobalCheese() < MIN_CHEESE_FOR_RALLY;

        MapLocation currentRally = CommsArray.readFormationRallyPoint();
        if (noRallyNeeded) {
            if (currentRally != null) {
                CommsArray.clearFormationRallyPoint();
                rallyPointSetTurn = -1;
            }
            return;
        }

        // Handle existing rally point - check for success or timeout
        if (currentRally != null) {
            if (rc.canSenseRobotAtLocation(currentRally) && rc.senseRobotAtLocation(currentRally).getType().isRatKingType()) {
                CommsArray.clearFormationRallyPoint();
                rallyPointSetTurn = -1;
                CommsArray.writeLastRallySuccessRound(rc.getRoundNum());
                Debug.addIndicatorString("Rally SUCCESS at " + currentRally);
            } else if (rallyPointSetTurn >= 0 && (turnCount - rallyPointSetTurn) > rallyPointDistance * 5) {
                rallyTimeoutBlacklist.remove(currentRally);
                rallyTimeoutBlacklist.add(currentRally, rc.getRoundNum() + RALLY_TIMEOUT_BLACKLIST_ROUNDS);
                CommsArray.clearFormationRallyPoint();
                rallyPointSetTurn = -1;
                Debug.addIndicatorString("Rally TIMEOUT at " + currentRally);
            }
            return;
        }

        // Check if we have econ to support a rally
        MapLocation myLoc = rc.getLocation();
        int globalCheese = rc.getGlobalCheese();
        int minCheeseScaled = MIN_CHEESE_FOR_RALLY + (ratKingsAlive - 1) * 100;

        if (globalCheese < minCheeseScaled) {
            return;
        }

        // Find closest available cheese mine not near any other rat kings
        MapLocation rallyTarget = getClosestAvailableCheeseMineForRally(myLoc);
        Debug.printBytecode("RK trySetFormationRallyPoint after findRallyTarget", 13094);

        if (rallyTarget == null) return;

        RatKing.spawnedRatKing = true;
        CommsArray.writeFormationRallyPoint(rallyTarget);
        rallyPointSetTurn = turnCount;
        rallyPointDistance = Util.chebyshevDistanceTo(myLoc, rallyTarget);
        Debug.addIndicatorString("Set rally to " + rallyTarget);
    }

    /**
     * Get the closest cheese mine not near any rat king, for rally purposes.
     * Minimum distance of 5 from self to avoid rallying too close.
     */
    private MapLocation getClosestAvailableCheeseMineForRally(MapLocation myLoc) {
        MapLocation closest = null;
        int closestDist = Integer.MAX_VALUE;

        for (int i = 0; i < MapData.knownCheeseMines.size; i++) {
            MapLocation mine = MapData.knownCheeseMines.locs[i];
            if (mine == null) continue;

            // Skip if any king is near this mine
            if (MapData.hasRatKing(mine, cachedRatKingLocs))
                continue;

            // Skip if blacklisted
            if (isRallyBlacklisted(mine))
                continue;

            int dist = Util.chebyshevDistanceTo(myLoc, mine);
            // Need minimum distance to make rally worthwhile
            if (dist < 5) continue;

            if (dist < closestDist) {
                closestDist = dist;
                closest = mine;
            }
        }

        return closest;
    }

    private boolean isRallyBlacklisted(MapLocation loc) {
        if (loc == null || !rallyTimeoutBlacklist.contains(loc)) {
            return false;
        }
        int expiry = rallyTimeoutBlacklist.getVal(loc);
        if (expiry <= rc.getRoundNum()) {
            rallyTimeoutBlacklist.remove(loc);
            return false;
        }
        return true;
    }

    void tryDig() throws GameActionException {
        MapLocation me = Robot.rc.getLocation();
        Direction dir = me.directionTo(target);
        MapLocation front = me.add(dir);
        MapLocation frontFront = front.add(dir);
        MapLocation frontLeft = front.add(dir.rotateLeft());
        MapLocation frontRight = front.add(dir.rotateRight());

        if (Robot.rc.canRemoveDirt(frontFront)) {
            Robot.rc.removeDirt(frontFront);
            return;
        }

        if (Robot.rc.canRemoveDirt(frontLeft)) {
            Robot.rc.removeDirt(frontLeft);
            return;
        }

        if (Robot.rc.canRemoveDirt(frontRight)) {
            Robot.rc.removeDirt(frontRight);
        }
    }
}
