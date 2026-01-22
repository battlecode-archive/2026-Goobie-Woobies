package v38_MartialOrcas;

import battlecode.common.*;

public class BabyRat extends Robot {
    public static MapLocation closestRatKing;
    static MapLocation lastSeenEnemy;
    static boolean hasMicro = false;
    private static boolean returningForCheese = false;

    BabyRat(RobotController rc) throws GameActionException {
        super(rc);
        attackRadiusSquared = GameConstants.ATTACK_DISTANCE_SQUARED;
        MicroManager.init();
        Explore.init();

        MapData.cachedAllies = new RobotInfo[22];
        MapData.cachedEnemyRats = new RobotInfo[22];
        MapData.cachedAttackableRats = new RobotInfo[22];
        MapData.cachedAttackableRatsAndCats = new RobotInfo[22];
        MapData.cachedCats = new RobotInfo[22];
        MapData.cachedAlliesPointer = 22;
        MapData.cachedEnemiesPointer = 22;
        MapData.cachedAttackableRatsPointer = 22;
        MapData.cachedAttackableRatsAndCatsPointer = 22;
        MapData.cachedCatsPointer = 22;
    }

    @Override
    void beforeTurn() throws GameActionException {
        Debug.startBytecodeCheck();
        Debug.printBytecode("BEFORE BEFORE TURN", Debug.CHECK_BYTECODE_ID);
        BugNav.allowedToTurnForFun = true;
        closestRatKing = CommsArray.getClosestRatKing(rc.getLocation());

        Debug.printBytecode("BEFORE MAP INFOS", Debug.CHECK_BYTECODE_ID);
        if (turnCount > 0) {
            MapData.updateMapInfos();
        }
        MapData.updateRobotInfoCaches();
//        MapData.cachedMapInfos = Robot.rc.senseNearbyMapInfos();

        Debug.printBytecode("AFTER MAP INFOS", Debug.CHECK_BYTECODE_ID);

        if (Robot.turnCount == 0) {
            if (!SymmetryManager.isSymmetryDetermined())
                SymmetryManager.setBase(rc.getLocation());
        }

        Debug.printBytecode("BEFORE COMMS", Debug.CHECK_BYTECODE_ID);
        CommsArray.syncSymmetryFromGlobalArray();
        if (turnCount > 0) {
            CommsSqueak.purgeKingBuffersAtStartOfTurn();
            CommsSqueak.enemies.clear();
            CommsSqueak.readSqueaks();
        }
        Debug.printBytecode("AFTER COMMS", Debug.CHECK_BYTECODE_ID);

        Debug.printBytecode("BEFORE UPDATES", Debug.CHECK_BYTECODE_ID);
        MovementManager.update();
        updateHelpTarget();
//        updateLastSeenEnemy();

        Explore.updateExploreTarget();
        Explore.updateClosestMineTarget();
        Debug.printBytecode("AFTER UPDATES", Debug.CHECK_BYTECODE_ID);

        CarryManager.tryPickup();
        CarryManager.tryThrow();

        if (!rc.isMovementReady() || !rc.isTurningReady())
            MapData.updateRobotInfoCaches();

        Debug.printBytecode("BEFORE MICRO", Debug.CHECK_BYTECODE_ID);
        MicroManager.computeMicroArray();
        hasMicro = MicroManager.doMicro();
        if (!rc.isMovementReady() || !rc.isTurningReady())
            MapData.updateRobotInfoCaches();

        Debug.printBytecode("AFTER MICRO", Debug.CHECK_BYTECODE_ID);

        Debug.printBytecode("BEFORE CHECK RAT KING", Debug.CHECK_BYTECODE_ID);
        checkSpawnRatKingAlive();
        Debug.printBytecode("AFTER BEFORE TURN", Debug.CHECK_BYTECODE_ID);
    }

    @Override
    void turn() throws GameActionException {
        Debug.printBytecode("BEFORE TURN", Debug.CHECK_BYTECODE_ID);
        // if (turnCount > 0)
        tryFormRatKing();
        // dance();
        Debug.printBytecode("BEFORE PICKUP", Debug.CHECK_BYTECODE_ID);
        CarryManager.tryPickup();
        Debug.printBytecode("AFTER PICKUP", Debug.CHECK_BYTECODE_ID);
        // if (turnCount > 0) {
        Debug.printBytecode("BEFORE THROW", Debug.CHECK_BYTECODE_ID);
        CarryManager.tryThrow();
        if (!rc.isMovementReady() || !rc.isTurningReady())
            MapData.updateRobotInfoCaches();

        Debug.printBytecode("AFTER THROW", Debug.CHECK_BYTECODE_ID);
        // }
        Debug.printBytecode("BEFORE ATTACK", Debug.CHECK_BYTECODE_ID);
        AttackManager.attack();
        if (!rc.isMovementReady() || !rc.isTurningReady())
            MapData.updateRobotInfoCaches();

        Debug.printBytecode("AFTER ATTACK", Debug.CHECK_BYTECODE_ID);
        Debug.printBytecode("BEFORE CHEESE 1", Debug.CHECK_BYTECODE_ID);
        CheeseManager.tryGrabCheese();
        Debug.printBytecode("AFTER CHEESE 1", Debug.CHECK_BYTECODE_ID);
        Debug.printBytecode("BEFORE MOVE", Debug.CHECK_BYTECODE_ID);
        move();
        if (!rc.isMovementReady() || !rc.isTurningReady())
            MapData.updateRobotInfoCaches();
        Debug.printBytecode("AFTER MOVE", Debug.CHECK_BYTECODE_ID);
        Debug.printBytecode("BEFORE CHEESE 2", Debug.CHECK_BYTECODE_ID);
        CheeseManager.tryGrabCheese();
        Debug.printBytecode("AFTER CHEESE 2", Debug.CHECK_BYTECODE_ID);

        // Place traps around cheese mines (only when we have spare cheese)
        TrapManager.tryPlaceTrapNearMine();

        Debug.printBytecode("BEFORE TRANSFER", Debug.CHECK_BYTECODE_ID);
        CheeseManager.tryTransfer();
        Debug.printBytecode("AFTER TURN", Debug.CHECK_BYTECODE_ID);

        // CarryManager.tryPickup();
        // CarryManager.tryThrow();
        AttackManager.attack();
        if (!rc.isMovementReady() || !rc.isTurningReady())
            MapData.updateRobotInfoCaches();
    }

    @Override
    void afterTurn() throws GameActionException {
        Debug.printBytecode("BEFORE AFTER TURN", Debug.CHECK_BYTECODE_ID);
        // if (Clock.getBytecodesLeft() > 1000) {
        CommsSqueak.squeakBufferedInfo();
        // }
        MapData.cachedMapInfos = rc.senseNearbyMapInfos();
        SymmetryManager.checkSym();
        Debug.printBytecode("AFTER AFTER TURN", Debug.CHECK_BYTECODE_ID);
        Debug.checkBytecode();
    }

    void move() throws GameActionException {
        if (hasMicro || !rc.isMovementReady())
            return;
        MapLocation target = getTarget();
        Debug.addIndicatorString("Target: " + target);
        BugNav.moveTo(target);
    }

    void dance() throws GameActionException {
        int round = rc.getRoundNum();
        if (round < 10 || !rc.canTurn())
            return;

        int danceSpacing = 88;
        int dancePeriod = 8; // keep even
        int shouldDance = rc.getRoundNum() % danceSpacing;
        if (shouldDance < dancePeriod) {
            if (shouldDance < dancePeriod / 2) {
                rc.turn(Direction.WEST);
            } else {
                rc.turn(Direction.EAST);
            }
            if (rc.canMove(Direction.CENTER))
                rc.move(Direction.CENTER);
        }
    }

    MapLocation getTarget() throws GameActionException {
        MapLocation target = null;
        boolean needReturn = needsToReturn();

        if (needReturn) {
            return closestRatKing;
        }

        // if (Explore.earlyExploreTarget != null)
        // return Explore.earlyExploreTarget;

        MapLocation formationTarget = getFormationTarget();
        if (formationTarget != null) {
            return formationTarget;
        }

        RobotInfo r = getClosestEnemy(rc.senseNearbyRobots(Robot.visionRadiusSquared, Robot.opponent));
        if (r != null) {
            lastSeenEnemy = r.getLocation();
            return lastSeenEnemy;
        }

        if (helpTarget != null) {
            return helpTarget;
        }

//        if (target == null) {
//            target = lastSeenEnemy;
//        }

        if (target == null) {
            target = CheeseManager.findNearestCheese();
            if (target != null)
                BugNav.allowedToTurnForFun = false;
        }

        if (target == null) {
            target = Explore.getEarlySymTarget();
            if (target != null) {
                Explore.earlyExploreTarget = target;
            } else {
                if (Explore.shouldExploitOverExplore()) {
                    // target = Explore.getExploitTarget();
                    target = Explore.closestMine;

                    if (target == null)
                        target = Explore.getExploreTarget();
                } else {
                    target = Explore.getExploreTarget();
                }
            }
        }

        return target;
    }

    boolean needsToReturn() throws GameActionException {
        if (returningForCheese) {
            Debug.addIndicatorString("returning ofr cheese");
            if (rc.getRawCheese() == 0) {
                returningForCheese = false;
            } else {
                return true;
            }
        }

        // if (CommsSqueak.hasNewSymmetryForKing &&
        // !CommsArray.isSymmetryGloballyKnown())
        // return true;

        if (CommsSqueak.discoveredPOILocsForKing.size() > 0 && Explore.earlyExploreTarget == null)
            return true;

        // int cheeseThreshold = calculateCheeseReturnThreshold();
        if (rc.getRawCheese() >= 60) {
            returningForCheese = true;
            return true;
        }

        // 25 is two tiles from transfer radius (9)
        if (rc.getRawCheese() > 0 && Util.chebyshevDistanceTo(closestRatKing, rc.getLocation()) <= 25) {
            returningForCheese = true;
            return true;
        }

        return false;
    }

    // ugly aaaah code
    // private int calculateCheeseReturnThreshold() throws GameActionException {
    // if (closestRatKing == null) {
    // return Constants.MIN_CHEESE_TO_RETURN;
    // }
    //
    // // Calculate Chebyshev distance (max of |dx|, |dy|)
    // MapLocation myLoc = rc.getLocation();
    // int dx = Math.abs(myLoc.x - closestRatKing.x);
    // int dy = Math.abs(myLoc.y - closestRatKing.y);
    // int chebyshevDist = Math.max(dx, dy);
    //
    // // Linear interpolation: closer to king -> need more cheese to return;
    // farther
    // // -> return sooner
    // int distanceRange = Constants.CHEESE_TILES_TO_RETURN_MAX -
    // Constants.CHEESE_TILES_TO_RETURN_MIN;
    // int cheeseRange = Constants.MAX_CHEESE_TO_RETURN -
    // Constants.MIN_CHEESE_TO_RETURN;
    // int distFromMin = chebyshevDist - Constants.CHEESE_TILES_TO_RETURN_MIN;
    // int cheeseThreshold = Constants.MAX_CHEESE_TO_RETURN - (cheeseRange *
    // distFromMin / distanceRange);
    //
    // // Clamp for distances outside [MIN, MAX] so we don't return with < MIN or
    // // require > MAX
    // cheeseThreshold = Math.max(Constants.MIN_CHEESE_TO_RETURN,
    // Math.min(Constants.MAX_CHEESE_TO_RETURN, cheeseThreshold));
    //
    // // When global cheese is low, lower the threshold so we return with less
    // carried
    // // cheese
    // int reduction = 0;
    // int global = rc.getGlobalCheese();
    // if (global < Constants.CHEESE_GLOBAL_NO_EFFECT) {
    // int range = Constants.CHEESE_GLOBAL_NO_EFFECT -
    // Constants.CHEESE_GLOBAL_MAX_EFFECT;
    // int maxReduction = Constants.MIN_CHEESE_TO_RETURN -
    // Constants.CHEESE_GLOBAL_RETURN_FLOOR;
    // int amount = Constants.CHEESE_GLOBAL_NO_EFFECT
    // - Math.min(Constants.CHEESE_GLOBAL_NO_EFFECT,
    // Math.max(Constants.CHEESE_GLOBAL_MAX_EFFECT, global));
    // reduction = amount * maxReduction / range;
    // cheeseThreshold = Math.max(Constants.CHEESE_GLOBAL_RETURN_FLOOR,
    // cheeseThreshold - reduction);
    // }
    //
    // Debug.addIndicatorString(" CT: " + cheeseThreshold + (reduction > 0 ? " (-" +
    // reduction + ")" : ""));
    // return cheeseThreshold;
    // }

    RobotInfo getClosestEnemy(RobotInfo[] robots) {
        RobotInfo target = null;
        MapLocation me = Robot.rc.getLocation();
        int minDist = Constants.INF;

        int dist;
        for (RobotInfo r : robots) {
            if (r.getTeam() != Robot.team.opponent()) continue;

            dist = me.distanceSquaredTo(r.getLocation());
            if (target == null || dist < minDist) {
                target = r;
                minDist = dist;
            }
        }

        return target;
    }

    boolean isFull() {
        return rc.getRawCheese() >= Constants.MIN_CHEESE_RETURN;
    }

    void updateHelpTarget() {
        if (helpTarget == null || !rc.canSenseLocation(helpTarget))
            return;

        helpTarget = null;
    }

//    void updateLastSeenEnemy() throws GameActionException {
//        if (lastSeenEnemy == null)
//            return;
//
//        if (rc.canSenseLocation(lastSeenEnemy)) {
//            if (rc.senseNearbyRobots(Robot.visionRadiusSquared).length == 0) {
//                lastSeenEnemy = null;
//            }
//        }
//    }

    private void checkSpawnRatKingAlive() throws GameActionException {
        if (spawnerRatKingIndex == null)
            return;

        MapLocation ratKingLoc = CommsArray.readRatKingLoc(spawnerRatKingIndex);
        if (ratKingLoc == null) {
            // Spawn rat king is dead, find closest
            if (closestRatKing != null) {
                for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
                    MapLocation otherRatKingLoc = CommsArray.readRatKingLoc(i);
                    if (otherRatKingLoc != null && otherRatKingLoc.equals(closestRatKing)) {
                        spawnerRatKingIndex = i;
                        Debug.addIndicatorString("switched to rk: " + spawnerRatKingIndex);
                        return;
                    }
                }
            }
        }
    }

    MapLocation getFormationTarget() throws GameActionException {
        if (rc.getRoundNum() < 10)
            return null;

        MapLocation rallyPoint = CommsArray.readFormationRallyPoint();
        if (rallyPoint == null) {
            return null;
        }

        MapLocation myLoc = rc.getLocation();
        int distToRally = myLoc.distanceSquaredTo(rallyPoint);

        if (distToRally > 100) {
            return null;
        }

        if (rc.canSenseLocation(rallyPoint) && isRallyBlocked(rallyPoint)) {
            MapLocation nearbyValidSpot = findNearbyValidFormationSpot(rallyPoint);
            if (nearbyValidSpot != null) {
                rallyPoint = nearbyValidSpot;
            }
        }

        if (myLoc.distanceSquaredTo(rallyPoint) <= 2) {
            MapLocation myTargetSlot = null;
            int minDist = Constants.INF;

            RobotInfo[] nearbyRats = rc.senseNearbyRobots(10, team);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    MapLocation slot = rallyPoint.translate(dx, dy);
                    if (!rc.onTheMap(slot))
                        continue;

                    if (rc.canSenseLocation(slot)) {
                        MapInfo info = rc.senseMapInfo(slot);
                        if (!info.isPassable())
                            continue;
                    }

                    boolean occupied = false;
                    for (RobotInfo r : nearbyRats) {
                        if (r.getLocation().equals(slot) && r.getType() == UnitType.BABY_RAT) {
                            occupied = true;
                            break;
                        }
                    }

                    if (!occupied) {
                        int dist = myLoc.distanceSquaredTo(slot);
                        if (dist < minDist) {
                            minDist = dist;
                            myTargetSlot = slot;
                        }
                    }
                }
            }

            if (myTargetSlot != null && !myLoc.equals(myTargetSlot)) {
                return myTargetSlot;
            }
        }

        return rallyPoint;
    }

    boolean isRallyBlocked(MapLocation center) throws GameActionException {
        int blockedTiles = 0;

        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                MapLocation tile = center.translate(dx, dy);
                if (!rc.onTheMap(tile))
                    return true;

                if (MapData.isWall(tile)) {
                    blockedTiles++;
                    continue;
                }

                if (rc.canSenseLocation(tile)) {
                    MapInfo info = rc.senseMapInfo(tile);
                    if (!info.isPassable()) {
                        blockedTiles++;
                    }

                    RobotInfo robot = rc.senseRobotAtLocation(tile);
                    if (robot != null && (robot.getType() == UnitType.RAT_KING || robot.getType() == UnitType.CAT)) {
                        return true;
                    }
                }
            }
        }

        return blockedTiles > 2;
    }

    MapLocation findNearbyValidFormationSpot(MapLocation blockedCenter) throws GameActionException {
        for (int radius = 1; radius <= 2; radius++) {
            for (Direction dir : DIRECTIONS) {
                MapLocation candidate = blockedCenter.add(dir);
                if (radius == 2) {
                    candidate = candidate.add(dir);
                }

                if (rc.canSenseLocation(candidate) && !isRallyBlocked(candidate)) {
                    return candidate;
                }
            }
        }

        return null;
    }

    void tryFormRatKing() throws GameActionException {
        Debug.addIndicatorString("Living Kings: " + CommsArray.livingRatKingCount);
        MapLocation rallyPoint = CommsArray.readFormationRallyPoint();
        if (rallyPoint == null) {
            return;
        }

        if (rc.getGlobalCheese() < 50) {
            return;
        }

        if (rc.canBecomeRatKing()) {
            rc.becomeRatKing();
            CommsArray.clearFormationRallyPoint();
        }
    }
}
