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
    }

    @Override
    public void turn() throws GameActionException {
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

        MapLocation target;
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
                // First time seeing this rat king
                otherRatKingPreviousAlive[i] = currentAliveInt;
                otherRatKingTurnsWithoutFlip[i] = 0;
            } else if (currentAliveInt == previousAlive) {
                otherRatKingTurnsWithoutFlip[i]++;
                if (otherRatKingTurnsWithoutFlip[i] >= 2 && Robot.turnCount > 1) {
                    // Bro is cooked
                    CommsArray.clearRatKingSlot(i);
                    otherRatKingPreviousAlive[i] = -1;
                    otherRatKingTurnsWithoutFlip[i] = 0;
                }
            } else {
                // Bit flipped, rat king is alive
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
        if (ratKingsAlive == GameConstants.MAX_NUMBER_OF_RAT_KINGS
                || rc.getGlobalCheese() < 100
                || estimatedMinRats < 8
                || (ratKingsAlive >= GameConstants.MAX_NUMBER_OF_RAT_KINGS_AFTER_CUTOFF
                        && rc.getRoundNum() >= GameConstants.RAT_KING_CUTOFF_ROUND)) {

            if (CommsArray.readFormationRallyPoint() != null)
                CommsArray.clearFormationRallyPoint();
            return;
        }

        MapLocation currentRally = CommsArray.readFormationRallyPoint();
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

        if (!(myHealth < Constants.RAT_KING_HURT_HP && !spawnedRatKing) && !ballin
                && !lastMinuteKing)
            return;

        MapLocation myLoc = rc.getLocation();
        RobotInfo[] nearbyEnemies = rc.senseNearbyRobots(visionRadiusSquared, opponent);
        boolean underThreat = nearbyEnemies.length > 3;

        MapLocation preferredRallyPoint;

        if (myHealth < Constants.RAT_KING_HURT_HP || underThreat || lastMinuteKing) {
            preferredRallyPoint = findRatKingFormationSpot(myLoc, nearbyEnemies, underThreat);
        } else {
            preferredRallyPoint = MapData.getCheeseMineRally(myLoc);
            if (preferredRallyPoint == null) {
                preferredRallyPoint = findRatKingFormationSpot(myLoc, nearbyEnemies, false);
            }
        }

        RatKing.spawnedRatKing = true;
        CommsArray.writeFormationRallyPoint(preferredRallyPoint);
    }

    MapLocation findRatKingFormationSpot(MapLocation ratKingLoc, RobotInfo[] enemies, boolean underThreat) {
        Direction preferredDir = null;

        // If under threat, prefer direction away from enemies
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
