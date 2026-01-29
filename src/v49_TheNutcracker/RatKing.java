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

    private static MapLocation currentExploreTarget = null;
    private static int exploreTargetSetTurn = -1;
    private static int exploreTargetStartDist = 0;
    private static int exploreTargetBestDist = Integer.MAX_VALUE;
    private static int exploreNoProgressTurns = 0;
    private static final int EXPLORE_NO_PROGRESS_THRESHOLD = 12;
    private static final int EXPLORE_TIMEOUT_MULTIPLIER = 4;

    static int rallyPointSetTurn = -1;
    static int rallyPointDistance = 0;
    private static final int RALLY_SUCCESS_COOLDOWN_ROUNDS = 10;
    private static final int RALLY_TIMEOUT_BLACKLIST_ROUNDS = 300;
    private static final FastLocIntMap rallyTimeoutBlacklist = new FastLocIntMap();

    private static final int REALLY_BOOMING_THRESHOLD = 2500;
    private static final int MIN_CHEESE_FOR_RALLY = 100;
    private static final int MIN_DISTANCE_FOR_RALLY = 15;

    private static final int LOC_QUALITY_CACHE_CAP = 64;
    private static final int[] locQualityCacheKey = new int[LOC_QUALITY_CACHE_CAP];
    private static final int[] locQualityCacheVal = new int[LOC_QUALITY_CACHE_CAP];
    private static int locQualityCacheSize = 0;
    private static int locQualityCacheMineCount = -1;
    private static int locQualityCacheEvictPtr = 0;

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
        cacheRatKingInfoIfNeeded();

        if ((turnCount >= 3) || !(CommsArray.ratKingIndex == 0 && SymmetryManager.isSymmetryDetermined()
                && CommsArray.isSymmetryGloballyKnown()
                && !CommsArray.isCheeseMinesRewritten())) {
            MapData.updateMapInfos();
        }

        if ((turnCount == 0) && !SymmetryManager.isSymmetryDetermined()) {
            SymmetryManager.setBase(Robot.centerLoc);
        }

        MovementManager.update();
        if (turnCount >= 2) {
            CommsArray.syncSymmetryFromGlobalArray();
            CommsSqueak.readSqueaks();
            CommsArray.writeSymmetryToSharedArrayIfKnown();
        }

        RatKingMicroManager.computeMicroArray();
        hasMicro = RatKingMicroManager.doMicro();
        Debug.addIndicatorString("HasMicro: " + hasMicro);

        int sharedArrayCount = CommsArray.getLocationsInSharedArraySize();
        boolean rewritten = CommsArray.isCheeseMinesRewritten();
        String cheeseMineInfo = "CM: " + sharedArrayCount;
        if (rewritten) {
            cheeseMineInfo += " (" + (sharedArrayCount * 2) + ")";
        }
        Debug.addIndicatorString(cheeseMineInfo);
        Debug.addIndicatorString("KCM: " + MapData.knownCheeseMines.size);

        if (turnCount > 3) {
            MapData.knownCheeseMines.updateIterable();
            for (MapLocation l : MapData.knownCheeseMines.locs) {
                Debug.setIndicatorDot(l, 0, 255, 0);
            }
        }
    }

    @Override
    public void turn() throws GameActionException {
        disintegrateIfShould();

        MapLocation m = getThreat();
        if (getThreat() != null)
            SpawnManager.spawnDefense(m);

        tryBuild();
        trySpawn();
        AttackManager.attack();
        CheeseManager.tryGrabCheese();
        target = getTarget();
        Debug.addIndicatorString("TARGET: " + target);
        tryDig();
        move();
        tryDig();
    }

    @Override
    void afterTurn() throws GameActionException {
        flippedAliveBitThisTurn = CommsArray.writeRatKingLocHealthAndFlipAlive(flippedAliveBitThisTurn, rc.getHealth());

        // Refresh cache after writing our location so trySetFormationRallyPoint sees us
        cachedRatKingInfoRound = -1;
        cacheRatKingInfoIfNeeded();

        if (turnCount > 2)
            trySetFormationRallyPoint();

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
    }

    void move() throws GameActionException {
        if (hasMicro || !rc.isMovementReady())
            return;
        BugNav.moveTo(target);
    }

    MapLocation getTarget() throws GameActionException {
        MapLocation myLoc = rc.getLocation();
        MapLocation target = null;

        Debug.addIndicatorString("BugNav stuck: " + BugNav.stuckTurns);

        blacklistMinesWithRatKings();

        if (!hasClaimedCheeseMine(myLoc) && !MapData.exploreBlacklistCheeseMines.isEmpty()) {
            MapData.exploreBlacklistCheeseMines.clear();
            Debug.addIndicatorString("Cleared blacklist!!");
        }

        checkExploreTargetProgress(myLoc);

        MapLocation betterLoc = findBetterKingLocation();
        boolean hasClaimed = hasClaimedCheeseMine(myLoc);

        if (betterLoc != null) {
            int distToBetter = Util.chebyshevDistanceTo(myLoc, betterLoc);
            boolean tooFarToExplore = hasClaimed && distToBetter > 18;

            if (tooFarToExplore || shouldRallyInsteadOfExplore(myLoc, betterLoc, distToBetter)) {
                if (trySetRallyForBetterLocation(betterLoc)) {
                    Debug.addIndicatorString("RALLY: betterLoc dist=" + distToBetter);
                    clearExploreTarget();
                    target = MapData.getClosestNonBlacklistedCheeseMine(myLoc, cachedRatKingLocs);
                    if (target != null) {
                        setExploreTarget(target);
                    }
                } else if (!tooFarToExplore) {
                    target = betterLoc;
                    setExploreTarget(betterLoc);
                }
            } else {
                target = betterLoc;
                setExploreTarget(betterLoc);
            }
        }

        if (target == null) {
            target = MapData.getClosestNonBlacklistedCheeseMine(myLoc, cachedRatKingLocs);
            if (target != null && !target.equals(currentExploreTarget)) {
                setExploreTarget(target);
            }
        }

        MapLocation cheeseTarget = CheeseManager.findNearestCheese();
        if (cheeseTarget != null && target != null
                && Util.chebyshevDistanceTo(cheeseTarget, target) >= 2) {
            target = cheeseTarget;
        }

        if (target == null) {
            target = Robot.centerLoc;
        }

        return target;
    }

    private void checkExploreTargetProgress(MapLocation myLoc) throws GameActionException {
        if (currentExploreTarget == null) {
            return;
        }

        int distToTarget = Util.chebyshevDistanceTo(myLoc, currentExploreTarget);

        if (distToTarget <= 3) {
            clearExploreTarget();
            return;
        }

        if (distToTarget < exploreTargetBestDist) {
            exploreTargetBestDist = distToTarget;
            exploreNoProgressTurns = 0;
        } else {
            exploreNoProgressTurns++;
        }

        if (exploreNoProgressTurns >= EXPLORE_NO_PROGRESS_THRESHOLD) {
            Debug.addIndicatorString("Explore no progress! Blacklisting: " + currentExploreTarget);
            MapData.blacklistCheeseMineForExploration(currentExploreTarget);
            clearExploreTarget();
            return;
        }

        int turnsSinceSet = turnCount - exploreTargetSetTurn;
        int timeout = exploreTargetStartDist * EXPLORE_TIMEOUT_MULTIPLIER;
        if (turnsSinceSet > timeout) {
            Debug.addIndicatorString("Explore timeout! Blacklisting: " + currentExploreTarget);
            MapData.blacklistCheeseMineForExploration(currentExploreTarget);
            clearExploreTarget();
        }
    }

    private void setExploreTarget(MapLocation loc) {
        if (loc == null || loc.equals(currentExploreTarget)) {
            return;
        }
        currentExploreTarget = loc;
        exploreTargetSetTurn = turnCount;
        exploreTargetStartDist = Util.chebyshevDistanceTo(rc.getLocation(), loc);
        exploreTargetBestDist = exploreTargetStartDist;
        exploreNoProgressTurns = 0;
    }

    private void clearExploreTarget() {
        currentExploreTarget = null;
        exploreTargetSetTurn = -1;
        exploreTargetStartDist = 0;
        exploreTargetBestDist = Integer.MAX_VALUE;
        exploreNoProgressTurns = 0;
    }

    private boolean shouldRallyInsteadOfExplore(MapLocation myLoc, MapLocation betterLoc, int distToBetter)
            throws GameActionException {
        if (!hasClaimedCheeseMine(myLoc)) {
            return false;
        }

        int ratKingsAlive = cachedLivingRatKingCount;
        int globalCheese = rc.getGlobalCheese();

        if (ratKingsAlive >= GameConstants.MAX_NUMBER_OF_RAT_KINGS) {
            return false;
        }
        if (ratKingsAlive >= GameConstants.MAX_NUMBER_OF_RAT_KINGS_AFTER_CUTOFF
                && rc.getRoundNum() >= GameConstants.RAT_KING_CUTOFF_ROUND) {
            return false;
        }

        int boomingThreshold = REALLY_BOOMING_THRESHOLD + (ratKingsAlive - 1) * 150;
        if (globalCheese >= boomingThreshold) {
            Debug.addIndicatorString("Rally: BOOMING economy");
            return true;
        }

        int minCheeseScaled = MIN_CHEESE_FOR_RALLY + (ratKingsAlive - 1) * 100;
        if (globalCheese >= minCheeseScaled && distToBetter >= MIN_DISTANCE_FOR_RALLY) {
            Debug.addIndicatorString("Rally: Good eco + far dist=" + distToBetter);
            return true;
        }

        if (ratKingsAlive == 1 && CommsArray.isSymmetryGloballyKnown()) {
            if (isInUncoveredFriendlyQuadrant(myLoc, betterLoc)) {
                Debug.addIndicatorString("Rally: Uncovered quadrant");
                return true;
            }
        }

        int stableDeltaThreshold = 3 + (ratKingsAlive - 1) * 2;
        int stableCheeseThreshold = 80 + (ratKingsAlive - 1) * 60;
        if (Robot.avgGlobalCheeseDeltaPerTurn20 >= stableDeltaThreshold && distToBetter >= 10 && globalCheese >= stableCheeseThreshold) {
            Debug.addIndicatorString("Rally: Stable eco + moderate dist");
            return true;
        }

        return false;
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

    private void blacklistMinesWithRatKings() throws GameActionException {
        int currentRound = rc.getRoundNum();
        for (int i = 0; i < MapData.knownCheeseMines.size; i++) {
            MapLocation mine = MapData.knownCheeseMines.locs[i];
            if (mine == null) continue;

            if (MapData.hasRatKing(mine, cachedRatKingLocs)) {
                if (Util.chebyshevDistanceTo(rc.getLocation(), mine) > 3) {
                    Integer existing = MapData.exploreBlacklistCheeseMines.get(mine);
                    if (existing == null || existing < currentRound) {
                        MapData.exploreBlacklistCheeseMines.put(mine, currentRound + 50);
                    }
                }
            }
        }
    }

    private boolean isInUncoveredFriendlyQuadrant(MapLocation myLoc, MapLocation targetLoc)
            throws GameActionException {
        int sym = SymmetryManager.getSym();
        int midX = Robot.W / 2;
        int midY = Robot.H / 2;

        boolean myTopHalf = myLoc.y >= midY;
        boolean myLeftHalf = myLoc.x < midX;
        boolean targetTopHalf = targetLoc.y >= midY;
        boolean targetLeftHalf = targetLoc.x < midX;

        if (!CommsArray.isOnOurSide(targetLoc)) {
            return false;
        }

        if (sym == SymmetryManager.H) {
            return myTopHalf != targetTopHalf;
        } else if (sym == SymmetryManager.V) {
            return myLeftHalf != targetLeftHalf;
        } else if (sym == SymmetryManager.R) {
            return (myTopHalf != targetTopHalf) || (myLeftHalf != targetLeftHalf);
        }

        return false;
    }

    private boolean trySetRallyForBetterLocation(MapLocation loc) throws GameActionException {
        int lastRallySuccess = CommsArray.readLastRallySuccessRound();
        if (rc.getRoundNum() - lastRallySuccess < RALLY_SUCCESS_COOLDOWN_ROUNDS) {
            return false;
        }

        if (isRallyBlacklisted(loc)) {
            return false;
        }

        MapLocation currentRally = CommsArray.readFormationRallyPoint();
        if (currentRally != null) {
            return false;
        }

        RatKing.spawnedRatKing = true;
        CommsArray.writeFormationRallyPoint(loc);
        rallyPointSetTurn = turnCount;
        rallyPointDistance = Util.chebyshevDistanceTo(rc.getLocation(), loc);
        return true;
    }

    private MapLocation findBestRallyLocation(MapLocation myLoc) throws GameActionException {
        MapLocation bestLoc = null;
        int bestScore = 0;
        int minDistance = 8;
        int currentRound = rc.getRoundNum();

        for (int i = 0; i < MapData.knownCheeseMines.size; i++) {
            MapLocation mine = MapData.knownCheeseMines.locs[i];
            if (mine == null)
                break;

            if (Util.chebyshevDistanceTo(myLoc, mine) <= 3)
                continue;

            if (MapData.hasRatKing(mine, cachedRatKingLocs))
                continue;

            if (isRallyBlacklisted(mine))
                continue;

            Integer blacklistUntil = MapData.exploreBlacklistCheeseMines.get(mine);
            if (blacklistUntil != null && currentRound < blacklistUntil)
                continue;

            int dist = Util.chebyshevDistanceTo(myLoc, mine);
            if (dist < minDistance)
                continue;

            int score = evaluateLocationQualityCached(mine);
            int distBonus = Math.min(dist, 30) * 3;
            int adjustedScore = score + distBonus;

            if (adjustedScore > bestScore) {
                bestScore = adjustedScore;
                bestLoc = mine;
            }
        }

        return bestLoc;
    }

    void disintegrateIfShould() throws GameActionException {
        if (cachedLivingRatKingCount <= 1) {
            return;
        }

        int curRound = rc.getRoundNum();
        if (curRound <= 50) {
            return;
        }
        int curDecade = curRound / 10;
        int lastDecade = CommsArray.readLastRatKingDisintegratedDecade();
        if ((curDecade - lastDecade) <= 2) {
            int decadesSince = curDecade - lastDecade;
            Debug.addIndicatorString("Disint: Cooldown (decadesSince=" + decadesSince + ")");
            return;
        }

        if (BugNav.stuckTurns >= 20) {
            MapLocation closestKing = getClosestRatKingNotIncludingSelfCached(rc.getLocation(), CommsArray.ratKingIndex);
            if (closestKing != null) {
                int mapSize = Robot.W * Robot.H;
                int tooCloseThreshold = mapSize / 50;
                if (rc.getLocation().distanceSquaredTo(closestKing) < tooCloseThreshold) {
                    Debug.addIndicatorString("DISINTEGRATING: Stuck " + BugNav.stuckTurns + " turns, too close to king");
                    CommsArray.writeLastRatKingDisintegratedDecade(curDecade);
                    rc.disintegrate();
                    return;
                }
            }
        }
//
//        // Really stuck
//        if (BugNav.stuckTurns >= 50) {
//            Debug.addIndicatorString("DISINTEGRATING: Stuck " + BugNav.stuckTurns + " turns, TOO MANY!!");
//            CommsArray.writeLastRatKingDisintegratedDecade(curDecade);
//            rc.disintegrate();
//            return;
//        }

        // avg40 < 0 => lowest-health RK disintegrates; tiebreak: closest to center.
        if (Robot.avgGlobalCheeseDeltaPerTurn40 < 0) {
            int bestIdx = -1;
            int bestHealth = Integer.MAX_VALUE;
            int bestDistToCenter = Integer.MAX_VALUE;

            for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
                if (!CommsArray.isRatKingAlive(i)) {
                    continue;
                }

                MapLocation loc = cachedRatKingLocs[i];
                if (loc == null) {
                    continue;
                }
                int health = CommsArray.readRatKingHealth(i);
                if (health < 0) {
                    continue;
                }
                int dist = loc.distanceSquaredTo(Robot.centerLoc);

                if (health < bestHealth
                        || (health == bestHealth && dist < bestDistToCenter)
                        || (health == bestHealth && dist == bestDistToCenter && (bestIdx == -1 || i < bestIdx))) {
                    bestIdx = i;
                    bestHealth = health;
                    bestDistToCenter = dist;
                }
            }

            if (bestIdx == CommsArray.ratKingIndex) {
                Debug.addIndicatorString("Disint: Econ<0 avg40=" + Robot.avgGlobalCheeseDeltaPerTurn40);
                CommsArray.writeLastRatKingDisintegratedDecade(curDecade);
                rc.disintegrate();
                return;
            }
            Debug.addIndicatorString("Disint: Econ<0 (not me)");
        }
    }

    MapLocation findBetterKingLocation() throws GameActionException {
        MapLocation myLoc = rc.getLocation();
        int currentScore = evaluateLocationQualityCached(myLoc);
        MapLocation bestLoc = null;
        int bestScore = currentScore;
        int minDistanceFromSelf = 5;
        int minDistanceFromAnyRK = 8;
        int minImprovement = 200;

        int currentRound = rc.getRoundNum();

        for (int i = 0; i < MapData.knownCheeseMines.size; i++) {
            MapLocation mine = MapData.knownCheeseMines.locs[i];
            if (mine == null)
                break;

            if (MapData.hasRatKing(mine, cachedRatKingLocs))
                continue;

            Integer blacklistUntil = MapData.exploreBlacklistCheeseMines.get(mine);
            if (blacklistUntil != null && currentRound < blacklistUntil)
                continue;

            int distFromSelf = Util.chebyshevDistanceTo(myLoc, mine);
            if (distFromSelf <= minDistanceFromSelf)
                continue;

            boolean tooCloseToOtherRK = false;
            for (int j = 0; j < cachedLivingRatKingCount; j++) {
                MapLocation rkLoc = cachedRatKingLocs[j];
                if (rkLoc == null || rkLoc.equals(myLoc))
                    continue;
                int distFromRK = Util.chebyshevDistanceTo(rkLoc, mine);
                if (distFromRK < minDistanceFromAnyRK) {
                    tooCloseToOtherRK = true;
                    break;
                }
            }
            if (tooCloseToOtherRK)
                continue;

            int score = evaluateLocationQualityCached(mine);
            int distPenalty = distFromSelf * 5;
            int adjustedScore = score - distPenalty;

            if (adjustedScore > bestScore + minImprovement) {
                bestScore = adjustedScore;
                bestLoc = mine;
            }
        }

        return bestLoc;
    }

    private int evaluateLocationQualityCached(MapLocation loc) {
        int mineCount = MapData.knownCheeseMines.size;
        if (mineCount != locQualityCacheMineCount) {
            locQualityCacheMineCount = mineCount;
            locQualityCacheSize = 0;
            locQualityCacheEvictPtr = 0;
        }

        int key = Util.locationToInt(loc);
        for (int i = 0; i < locQualityCacheSize; i++) {
            if (locQualityCacheKey[i] == key) {
                return locQualityCacheVal[i];
            }
        }

        int val = evaluateLocationQuality(loc);
        if (locQualityCacheSize < LOC_QUALITY_CACHE_CAP) {
            locQualityCacheKey[locQualityCacheSize] = key;
            locQualityCacheVal[locQualityCacheSize] = val;
            locQualityCacheSize++;
        } else {
            locQualityCacheKey[locQualityCacheEvictPtr] = key;
            locQualityCacheVal[locQualityCacheEvictPtr] = val;
            locQualityCacheEvictPtr++;
            if (locQualityCacheEvictPtr >= LOC_QUALITY_CACHE_CAP) {
                locQualityCacheEvictPtr = 0;
            }
        }

        return val;
    }

    private int evaluateLocationQuality(MapLocation loc) {
        int score = 0;
        int mineCount = 0;

        for (int i = 0; i < MapData.knownCheeseMines.size; i++) {
            MapLocation mine = MapData.knownCheeseMines.locs[i];
            if (mine == null)
                break;
            int dist = Util.chebyshevDistanceTo(loc, mine);
            if (dist <= 7) {
                mineCount++;
                score += 200 - dist * 3;
            }
        }

        score += mineCount * 300;
        return score;
    }

    void trySpawn() throws GameActionException {
        int globalCheese = rc.getGlobalCheese();
        int knownCheeseMines = CommsArray.isSymmetryGloballyKnown() ? MapData.getKnownCheeseMinesCount() / 2
                : MapData.getKnownCheeseMinesCount();
        // int effectiveCheese = globalCheese + (knownCheeseMines * 100);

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

    private static MapLocation getClosestRatKingNotIncludingSelfCached(MapLocation from, int selfIndex) {
        MapLocation closest = null;
        int closestDist = Integer.MAX_VALUE;

        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            if (i == selfIndex) {
                continue;
            }
            MapLocation loc = cachedRatKingLocs[i];
            if (loc == null) {
                continue;
            }
            int dist = from.distanceSquaredTo(loc);
            if (dist < closestDist) {
                closestDist = dist;
                closest = loc;
            }
        }

        return closest;
    }

    MapLocation getThreat() throws GameActionException {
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
        if (allies.length < enemyRats + 1)
            return bestAns;
        return null;
    }

    void trySetFormationRallyPoint() throws GameActionException {
        if (Robot.turnCount < 10 || Robot.rc.getRoundNum() < 20)
            return;

        int lastRallySuccess = CommsArray.readLastRallySuccessRound();
        if (rc.getRoundNum() - lastRallySuccess < RALLY_SUCCESS_COOLDOWN_ROUNDS)
            return;

        int ratKingsAlive = CommsArray.livingRatKingCount;

        if (ratKingsAlive == GameConstants.MAX_NUMBER_OF_RAT_KINGS
                || (ratKingsAlive >= GameConstants.MAX_NUMBER_OF_RAT_KINGS_AFTER_CUTOFF && rc.getRoundNum() >= GameConstants.RAT_KING_CUTOFF_ROUND)
                || rc.getGlobalCheese() < 100) {

            if (CommsArray.readFormationRallyPoint() != null) {
                CommsArray.clearFormationRallyPoint();
                rallyPointSetTurn = -1;
            }
            return;
        }

        MapLocation currentRally = CommsArray.readFormationRallyPoint();
        Debug.addIndicatorString("currentRally: " + currentRally);
        if (currentRally != null) {
            if (rc.canSenseRobotAtLocation(currentRally)
                    && rc.senseRobotAtLocation(currentRally).getType().isRatKingType()) {
                CommsArray.clearFormationRallyPoint();
                rallyPointSetTurn = -1;
                CommsArray.writeLastRallySuccessRound(rc.getRoundNum());
                return;
            } else {
                if (rallyPointSetTurn >= 0) {
                    int turnsSinceSet = turnCount - rallyPointSetTurn;
                    int timeout = rallyPointDistance * 5;
                    if (turnsSinceSet > timeout) {
                        rallyTimeoutBlacklist.remove(currentRally);
                        rallyTimeoutBlacklist.add(currentRally, rc.getRoundNum() + RALLY_TIMEOUT_BLACKLIST_ROUNDS);
                        CommsArray.clearFormationRallyPoint();
                        rallyPointSetTurn = -1;
                        Debug.addIndicatorString("Rally timeout cleared (turns: " + turnsSinceSet + " timeout: " + timeout + ")");
                    }
                }
                return;
            }
        }

        int myHealth = rc.getHealth();
        int globalCheese = rc.getGlobalCheese();
        boolean ballin = globalCheese > (2450 + (ratKingsAlive - 1) * 150);
        boolean lastMinuteKing = ratKingsAlive < 2 && rc.getRoundNum() > 1900;
        boolean hurt = myHealth < Constants.RAT_KING_HURT_HP && !spawnedRatKing;

        MapLocation myLoc = rc.getLocation();
        boolean hasClaimed = hasClaimedCheeseMine(myLoc);
        int stableEconDeltaThreshold = 2 + (ratKingsAlive - 1) * 2;
        int stableEconCheeseThreshold = 500 + (ratKingsAlive - 1) * 100;
        boolean stableEconomy = Robot.avgGlobalCheeseDeltaPerTurn20 >= stableEconDeltaThreshold
                && globalCheese >= stableEconCheeseThreshold
                && hasClaimed;

        if (!hurt && !ballin && !lastMinuteKing && !stableEconomy)
            return;

        MapLocation preferredRallyPoint = null;

        if (hurt || lastMinuteKing) {
            preferredRallyPoint = findNearbyFormationSpot(myLoc);
        } else {
            preferredRallyPoint = findBestRallyLocation(myLoc);
            if (preferredRallyPoint == null) {
                preferredRallyPoint = findNearbyFormationSpot(myLoc);
            }
        }

        if (preferredRallyPoint == null)
            return;

        if (hurt) Debug.addIndicatorString("RALLY: hurt");
        else if (ballin) Debug.addIndicatorString("RALLY: ballin");
        else if (lastMinuteKing) Debug.addIndicatorString("RALLY: lastMinute");
        else if (stableEconomy) Debug.addIndicatorString("RALLY: stableEcon");

        RatKing.spawnedRatKing = true;
        CommsArray.writeFormationRallyPoint(preferredRallyPoint);
        rallyPointSetTurn = turnCount;
        rallyPointDistance = Util.chebyshevDistanceTo(rc.getLocation(), preferredRallyPoint);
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

    private MapLocation findNearbyFormationSpot(MapLocation ratKingLoc) {
        Direction[] dirs = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST,
                Direction.NORTHEAST, Direction.SOUTHEAST, Direction.SOUTHWEST, Direction.NORTHWEST};

        for (int dist = 3; dist <= 5; dist++) {
            for (Direction dir : dirs) {
                MapLocation candidate = ratKingLoc;
                for (int i = 0; i < dist; i++) {
                    candidate = candidate.add(dir);
                }
                if (isValidFormationSpot(candidate) && !isRallyBlacklisted(candidate)
                        && !MapData.hasRatKing(candidate, cachedRatKingLocs)) {
                    return candidate;
                }
            }
        }

        return null;
    }

    boolean isValidFormationSpot(MapLocation center) {
        if (!rc.onTheMap(center)) {
            return false;
        }

        if (MapData.hasSeen(center)) {
            if ((MapData.map[center.x][center.y] & (MapData.WALL_BIT | MapData.DIRT_BIT)) != 0) {
                return false;
            }
        }

        if (rc.canSenseLocation(center)) {
            try {
                if (!rc.sensePassability(center)) {
                    return false;
                }

                if (rc.canSenseRobotAtLocation(center)) {
                    RobotInfo robot = rc.senseRobotAtLocation(center);
                    if (robot != null && robot.getType().isRatKingType()) {
                        return false;
                    }
                }
            } catch (GameActionException e) {
                return false;
            }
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
