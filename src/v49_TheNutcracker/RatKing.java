package v49_TheNutcracker;

import battlecode.common.*;

public class RatKing extends Robot {
    private static final int[] otherRatKingPreviousAlive = new int[GameConstants.MAX_NUMBER_OF_RAT_KINGS];
    private static final int[] otherRatKingTurnsWithoutFlip = new int[GameConstants.MAX_NUMBER_OF_RAT_KINGS];
    private int flippedAliveBitThisTurn = -1;
    boolean hasMicro = false;
    static int spawnedRats = 0;
    static int cheeseSpentSpawning = 0;
    static boolean spawnedRatKing = false;

    static MapLocation betterKingLocation = null;
    static int turnsTargetingBetterLocation = 0;
    static int lastDistanceToBetterLocation = Integer.MAX_VALUE;
    static int lastBetterLocationEvalTurn = -100;

    public RatKing(RobotController rc) throws GameActionException {
        super(rc);
        RatKingMicroManager.init();
        SpawnManager.doDirs();
    }

    @Override
    void beforeTurn() throws GameActionException {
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

        updateBetterKingLocation();
    }

    void updateBetterKingLocation() throws GameActionException {
        MapLocation myLoc = rc.getLocation();

        if (rc.getGlobalCheese() > 500) {
            // Only recalculate every 20 turns to save bytecode
            if (turnCount - lastBetterLocationEvalTurn >= 20) {
                MapLocation newBetterLoc = findBetterKingLocation();
                lastBetterLocationEvalTurn = turnCount;

                if (newBetterLoc != null) {
                    // New better location found or location changed
                    if (betterKingLocation == null || !betterKingLocation.equals(newBetterLoc)) {
                        betterKingLocation = newBetterLoc;
                        turnsTargetingBetterLocation = 0;
                        lastDistanceToBetterLocation = myLoc.distanceSquaredTo(betterKingLocation);
                    }
                } else {
                    betterKingLocation = null;
                    turnsTargetingBetterLocation = 0;
                    lastDistanceToBetterLocation = Integer.MAX_VALUE;
                }
            }

            // Update progress tracking every turn
            if (betterKingLocation != null) {
                int currentDist = myLoc.distanceSquaredTo(betterKingLocation);

                if (currentDist < lastDistanceToBetterLocation - 10) {
                    turnsTargetingBetterLocation = 0;
                    lastDistanceToBetterLocation = currentDist;
                } else {
                    turnsTargetingBetterLocation++;
                }

                Debug.addIndicatorString("BetterLoc: " + betterKingLocation + " stuck:" + turnsTargetingBetterLocation);
            }
        } else {
            betterKingLocation = null;
            turnsTargetingBetterLocation = 0;
            lastDistanceToBetterLocation = Integer.MAX_VALUE;
        }
    }

    @Override
    public void turn() throws GameActionException {
        if (shouldDisintegrate()) {
            rc.disintegrate();
            return;
        }

        MapLocation m = getThreat();
        if (m != null)
            SpawnManager.spawnDefense(m);

        tryBuild();
        trySpawn();
        AttackManager.attack();
        CheeseManager.tryGrabCheese();
        tryDig();
        move();
        tryDig();
    }

    @Override
    void afterTurn() throws GameActionException {
        flippedAliveBitThisTurn = CommsArray.writeRatKingLocHealthAndFlipAlive(flippedAliveBitThisTurn, rc.getHealth());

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

        Debug.addIndicatorString("[Rats S: " + spawnedRats + "|" + cheeseSpentSpawning + "]");

        if (turnCount > 1) {
            checkOtherRatKingsForDeath();
        }

        // SymmetryManager.checkSym();
    }

    void move() throws GameActionException {
        if (hasMicro || !rc.isMovementReady())
            return;
        MapLocation target = getTarget();
        Debug.addIndicatorString("Target: " + target);
        BugNav.moveTo(target);
    }

    MapLocation getTarget() throws GameActionException {
        MapLocation myLoc = rc.getLocation();
        int ratKingsAlive = CommsArray.livingRatKingCount;
        boolean ballin = rc.getGlobalCheese() > (2450 + (ratKingsAlive - 1) * 150);

        MapLocation target = null;

        if (betterKingLocation != null && myLoc.distanceSquaredTo(betterKingLocation) > 25) {
            target = betterKingLocation;
        }

        if (target == null) {
            if (ballin) {
                int mapSize = Robot.W * Robot.H;
                int minDistThreshold = mapSize / 20;

                target = MapData.getCheeseMineClosestToCenter();
                MapLocation closestKing = CommsArray.getClosestRatKingNotIncludingSelf(myLoc, CommsArray.ratKingIndex);

                if (closestKing != null && target != null && target.distanceSquaredTo(closestKing) < minDistThreshold) {
                    MapData.blacklistCheeseMineForExploration(target);
                    target = MapData.getCheeseMineClosestToCenter();
                    if (target != null && target.distanceSquaredTo(closestKing) < minDistThreshold) {
                        target = MapData.getClosestNonBlacklistedCheeseMine(myLoc);
                    }
                }
            } else {
                target = MapData.getClosestNonBlacklistedCheeseMine(myLoc);
                MapLocation closestKing = CommsArray.getClosestRatKingNotIncludingSelf(myLoc, CommsArray.ratKingIndex);
                if (closestKing != null && target != null) {
                    if (closestKing.distanceSquaredTo(target) < myLoc.distanceSquaredTo(target)) {
                        MapData.blacklistCheeseMineForExploration(target);
                        target = MapData.getClosestNonBlacklistedCheeseMine(target);
                    }
                }
            }
        }

        MapLocation cheeseTarget = CheeseManager.findNearestCheese();
        Debug.addIndicatorString("closeCheeseMine: " + target);

        if (cheeseTarget != null) {
            if (target != null && Util.chebyshevDistanceTo(cheeseTarget, target) >= 2) {
                target = cheeseTarget;
            }
        }

        if (target == null)
            target = Robot.centerLoc;

        return target;
    }

    boolean shouldDisintegrate() throws GameActionException {
        // Safety: always keep at least 1 king alive
        if (CommsArray.livingRatKingCount <= 1) {
            Debug.addIndicatorString("Disint: Safe (only 1 king)");
            return false;
        }

        // Only disintegrate when cheese is scarce and we have redundant kings
        int globalCheese = rc.getGlobalCheese();
        if (globalCheese >= 500 || CommsArray.livingRatKingCount <= 2) {
            Debug.addIndicatorString("Disint: Safe (cheese=" + globalCheese + " kings=" + CommsArray.livingRatKingCount + ")");
            return false;
        }

        // Only weak kings should disintegrate
        int myHealth = rc.getHealth();
        if (myHealth >= 300) {
            Debug.addIndicatorString("Disint: Safe (health=" + myHealth + ")");
            return false;
        }

        // Find the weakest king (use index as tiebreaker)
        StringBuilder kingsInfo = new StringBuilder("Kings: ");
        int lowestHealth = Integer.MAX_VALUE;
        int lowestHealthIndex = -1;
        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            MapLocation kingLoc = CommsArray.readRatKingLoc(i);
            if (kingLoc == null)
                continue;
            int health = CommsArray.readRatKingHealth(i);
            kingsInfo.append("[").append(i).append(":H").append(health).append("] ");
            if (health < lowestHealth || (health == lowestHealth && i > lowestHealthIndex)) {
                lowestHealth = health;
                lowestHealthIndex = i;
            }
        }
        kingsInfo.append("Lowest:").append(lowestHealthIndex).append(" Me:").append(CommsArray.ratKingIndex);
        Debug.addIndicatorString(kingsInfo.toString());

        if (lowestHealthIndex != CommsArray.ratKingIndex) {
            Debug.addIndicatorString("Disint: Safe (not lowest)");
            return false;
        }

        // Additional condition: stuck and clustered with another king
        if (BugNav.stuckTurns >= 20 && turnCount > 100) {
            MapLocation closestKing = CommsArray.getClosestRatKingNotIncludingSelf(rc.getLocation(), CommsArray.ratKingIndex);
            if (closestKing != null) {
                int mapSize = Robot.W * Robot.H;
                int tooCloseThreshold = mapSize / 50;
                if (rc.getLocation().distanceSquaredTo(closestKing) < tooCloseThreshold) {
                    Debug.addIndicatorString("DISINTEGRATING: Stuck " + BugNav.stuckTurns + " turns, too close to king");
                    return true;
                }
            }
        }

        Debug.addIndicatorString("DISINTEGRATING: Lowest health (" + myHealth + "), cheese=" + globalCheese);
        return true;
    }

    int evaluateLocationQuality(MapLocation loc) throws GameActionException {
        int score = 0;
        int mineCount = 0;
        int cheeseCount = 0;

        // Count nearby cheese mines within radius ~7
        for (int i = 0; i < MapData.knownCheeseMines.size; i++) {
            MapLocation mine = MapData.knownCheeseMines.locs[i];
            if (mine == null)
                continue;
            int dist = loc.distanceSquaredTo(mine);
            if (dist <= 50) {
                mineCount++;
                score += 200 - dist / 2;
            }
        }

        // Count visible cheese
        if (rc.canSenseLocation(loc)) {
            MapInfo[] infos = rc.senseNearbyMapInfos(loc, 100);
            for (MapInfo info : infos) {
                if (info.getCheeseAmount() > 0) {
                    cheeseCount += info.getCheeseAmount();
                }
            }
        }

        score += mineCount * 300 + cheeseCount;
        return score;
    }

    MapLocation findBetterKingLocation() throws GameActionException {
        MapLocation myLoc = rc.getLocation();
        int currentScore = evaluateLocationQuality(myLoc);
        MapLocation bestLoc = null;
        int bestScore = currentScore;

        // Require significant improvement: 10+ tiles away, 300+ score improvement
        int minDistance = 100;
        int minImprovement = 300;

        // Check all known cheese mines for better location
        for (int i = 0; i < MapData.knownCheeseMines.size; i++) {
            MapLocation mine = MapData.knownCheeseMines.locs[i];
            if (mine == null)
                continue;

            if (MapData.hasRatKing(mine, CommsArray.getRatKings()))
                continue;

            int score = evaluateLocationQuality(mine);
            if (score > bestScore + minImprovement) {
                int dist = myLoc.distanceSquaredTo(mine);
                if (dist > minDistance && dist < 1600) {
                    bestScore = score;
                    bestLoc = mine;
                }
            }
        }

        // indicate best loc and its score, include location
        Debug.addIndicatorString("BetterLocEval: " + bestLoc + " with score: " + bestScore);

        return bestLoc;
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
        CommsArray.livingRatKingCount = 1;

        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            if (i == CommsArray.ratKingIndex)
                continue;

            MapLocation ratKingLoc = CommsArray.readRatKingLoc(i);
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
                ++CommsArray.livingRatKingCount;
            } else if (currentAliveInt == previousAlive) {
                otherRatKingTurnsWithoutFlip[i]++;
                if (otherRatKingTurnsWithoutFlip[i] >= 2 && Robot.turnCount > 1) {
                    CommsArray.clearRatKingSlot(i);
                    otherRatKingPreviousAlive[i] = -1;
                    otherRatKingTurnsWithoutFlip[i] = 0;
                } else {
                    ++CommsArray.livingRatKingCount;
                }
            } else {
                otherRatKingPreviousAlive[i] = currentAliveInt;
                otherRatKingTurnsWithoutFlip[i] = 0;
                ++CommsArray.livingRatKingCount;
            }
        }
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
        int ratKingsAlive = CommsArray.livingRatKingCount;
        Debug.addIndicatorString("ratKingsAlive: " + ratKingsAlive);

        // Don't spawn if we already have max kings or insufficient resources
        if (ratKingsAlive == GameConstants.MAX_NUMBER_OF_RAT_KINGS
                || rc.getGlobalCheese() < 100
                || estimatedMinRats < 8
                || (ratKingsAlive >= GameConstants.MAX_NUMBER_OF_RAT_KINGS_AFTER_CUTOFF
                        && rc.getRoundNum() >= GameConstants.RAT_KING_CUTOFF_ROUND)) {

            if (CommsArray.readFormationRallyPoint() != null)
                CommsArray.clearFormationRallyPoint();
            return;
        }

        // Clear rally if a king has already formed there
        MapLocation currentRally = CommsArray.readFormationRallyPoint();
        Debug.addIndicatorString("currentRally: " + currentRally);
        if (currentRally != null) {
            if (rc.canSenseRobotAtLocation(currentRally)
                    && rc.senseRobotAtLocation(currentRally).getType().isRatKingType()) {
                CommsArray.clearFormationRallyPoint();
            } else {
                return;
            }
        }

        int myHealth = rc.getHealth();
        boolean ballin = rc.getGlobalCheese() > (2450 + (ratKingsAlive - 1) * 150);
        boolean lastMinuteKing = ratKingsAlive < 2 && rc.getRoundNum() > 1900;

        // Check if king is stuck trying to reach a better location
        Debug.addIndicatorString("betterKingLocation: " + betterKingLocation + " turnsTargeting: " + turnsTargetingBetterLocation + "ratKingsAlive: " + ratKingsAlive);
        boolean stuckTryingToReachBetterLocation = betterKingLocation != null
                && turnsTargetingBetterLocation >= 15
                && rc.getGlobalCheese() > 800
                && ratKingsAlive < 2;

        Debug.addIndicatorString("Stuck:" + stuckTryingToReachBetterLocation + " BL:" + betterKingLocation + " T:" + turnsTargetingBetterLocation);

        // Only spawn if one of these conditions is met
        if (!(myHealth < Constants.RAT_KING_HURT_HP && !spawnedRatKing) && !ballin
                && !lastMinuteKing && !stuckTryingToReachBetterLocation)
            return;

        MapLocation myLoc = rc.getLocation();
        RobotInfo[] nearbyEnemies = rc.senseNearbyRobots(visionRadiusSquared, opponent);
        boolean underThreat = nearbyEnemies.length > 3;

        MapLocation preferredRallyPoint = null;

        // Priority 1: Spawn at better location if stuck trying to reach it
        if (stuckTryingToReachBetterLocation && !underThreat) {
            MapLocation existingRally = CommsArray.readFormationRallyPoint();
            if (existingRally == null || !existingRally.equals(betterKingLocation)) {
                preferredRallyPoint = betterKingLocation;
                Debug.println("SPAWNING AT BETTER LOCATION: " + betterKingLocation);
            } else {
                return;
            }
        // Priority 2: Spawn defensively if hurt or under threat
        } else if (myHealth < Constants.RAT_KING_HURT_HP || underThreat || lastMinuteKing) {
            preferredRallyPoint = findRatKingFormationSpot(myLoc, nearbyEnemies, underThreat);
        // Priority 3: Spawn at unclaimed cheese mine
        } else {
            preferredRallyPoint = MapData.getCheeseMineRally(myLoc);
            if (preferredRallyPoint == null) {
                preferredRallyPoint = findRatKingFormationSpot(myLoc, nearbyEnemies, false);
            }
        }

        if (preferredRallyPoint == null)
            return;

        RatKing.spawnedRatKing = true;
        CommsArray.writeFormationRallyPoint(preferredRallyPoint);
    }

    MapLocation findRatKingFormationSpot(MapLocation ratKingLoc, RobotInfo[] enemies, boolean underThreat) {
        Direction preferredDir = null;

        if (underThreat && enemies.length > 0) {
            int avgX = 0, avgY = 0;
            for (RobotInfo enemy : enemies) {
                avgX += enemy.getLocation().x;
                avgY += enemy.getLocation().y;
            }
            avgX /= enemies.length;
            avgY /= enemies.length;
            MapLocation enemyCenter = new MapLocation(avgX, avgY);
            preferredDir = enemyCenter.directionTo(ratKingLoc);
        }

        if (preferredDir != null) {
            for (int dist = 3; dist <= 5; dist++) {
                MapLocation candidate = ratKingLoc;
                for (int i = 0; i < dist; i++) {
                    candidate = candidate.add(preferredDir);
                }
                if (isValidFormationSpot(candidate)) {
                    return candidate;
                }
            }
        }

        Direction[] dirs = { Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST,
                Direction.NORTHEAST, Direction.SOUTHEAST, Direction.SOUTHWEST, Direction.NORTHWEST };
        for (int dist = 3; dist <= 5; dist++) {
            for (Direction dir : dirs) {
                MapLocation candidate = ratKingLoc;
                for (int i = 0; i < dist; i++) {
                    candidate = candidate.add(dir);
                }
                if (isValidFormationSpot(candidate)) {
                    return candidate;
                }
            }
        }

        return ratKingLoc.add(Direction.NORTH).add(Direction.NORTH).add(Direction.NORTH).add(Direction.NORTH);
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
        Direction dir = me.directionTo(getTarget());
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
