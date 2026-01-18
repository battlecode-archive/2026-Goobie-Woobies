package v20_MarcusImInsideYourWalls;

import battlecode.common.*;

public class BabyRat extends Robot {
    public static MapLocation closestRatKing;
    static MapLocation lastSeenEnemy;
    static boolean hasMicro = false;
    private static boolean returningForCheese = false;

    BabyRat(RobotController rc) throws GameActionException {
        super(rc);
        MicroManager.init();
        Explore.init();
    }

    @Override
    void beforeTurn() throws GameActionException {
        Pathfinding.allowedToTurnForFun = true;
        closestRatKing = CommsArray.getClosestRatKing(rc.getLocation());

        if (turnCount > 0) {
            MapData.updateMapInfos();
        }

        if (Robot.turnCount == 0) {
            if (!SymmetryManager.isSymmetryDetermined())
                SymmetryManager.setBase(rc.getLocation());
        }

        CommsArray.syncSymmetryFromGlobalArray();
        CommsSqueak.purgeKingBuffersAtStartOfTurn();
        CommsSqueak.readSqueaks();

        MovementManager.update();
        updateHelpTarget();
        updateLastSeenEnemy();

        Explore.updateExploreTarget();
        Explore.updateClosestMineTarget();

        MicroManager.computeMicroArray();
        hasMicro = MicroManager.doMicro();

        checkSpawnRatKingAlive();

        if (turnCount > 0) {
            SymmetryManager.checkSym();
        }
    }

    @Override
    void turn() throws GameActionException {
        tryFormRatKing();
        // dance();
        CarryManager.tryPickup();
        CarryManager.tryThrow();
        AttackManager.attack();
        CheeseManager.tryGrabCheese();
        move();
        CheeseManager.tryGrabCheese();
        // TrapManager.placeRatTrap();
        tryToTransfer();
    }

    @Override
    void afterTurn() throws GameActionException {
        CommsSqueak.squeakBufferedInfo();
        Debug.addIndicatorString("POI SIZE:" + CommsSqueak.discoveredPOILocsForKing.size());
        CarryManager.tryPickup();
        CarryManager.tryThrow();
        AttackManager.attack();
    }

    void move() throws GameActionException {
        if (hasMicro || !rc.isMovementReady())
            return;
        MapLocation target = getTarget();
        Debug.addIndicatorString("Target: " + target);
        Pathfinding.moveTo(target);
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

    void tryToTransfer() throws GameActionException {
        MapLocation ratKingLoc = closestRatKing;
        int amount = rc.getRawCheese();

        MapLocation[] ratKingLocs = rc.getAllLocationsWithinRadiusSquared(ratKingLoc, 2);
        for (int i = 0; i < ratKingLocs.length; i++) {
            if (!rc.canTransferCheese(ratKingLoc, amount))
                continue;

            rc.transferCheese(ratKingLoc, amount);
            return;
        }
    }

    MapLocation getTarget() throws GameActionException {
        MapLocation target = null;
        boolean needReturn = needsToReturn();

        if (needReturn)
            return closestRatKing;

//        if (Explore.earlyExploreTarget != null)
//            return Explore.earlyExploreTarget;

        MapLocation formationTarget = getFormationTarget();
        if (formationTarget != null)
            return formationTarget;

        if (helpTarget != null)
            return helpTarget;

        RobotInfo r = getClosestEnemy(rc.senseNearbyRobots(Robot.visionRadiusSquared, Robot.opponent));
        if (r != null) {
            lastSeenEnemy = r.getLocation();
            return lastSeenEnemy;
        }

        if (target == null)
            target = lastSeenEnemy;

        if (target == null) {
            target = CheeseManager.findNearestCheese();
            if (target != null)
                Pathfinding.allowedToTurnForFun = false;
        }

        if (target == null) {
            target = Explore.getEarlySymTarget();
            if (target != null) {
                Explore.earlyExploreTarget = target;
            } else {
                if (Explore.shouldExploitOverExplore()) {
                    target = Explore.getExploitTarget();
                } else {
                    target = Explore.getExploreTarget();
                }
            }
        }

        return target;
    }

    boolean needsToReturn() throws GameActionException {
        if (returningForCheese) {
            if (rc.getRawCheese() == 0) {
                returningForCheese = false;
            } else {
                return true;
            }
        }

//        if (CommsSqueak.hasNewSymmetryForKing && !CommsArray.isSymmetryGloballyKnown())
//            return true;

        if (CommsSqueak.discoveredPOILocsForKing.size() > 0 && Explore.earlyExploreTarget == null)
            return true;

        int cheeseThreshold = calculateCheeseReturnThreshold();
        if (rc.getRawCheese() >= cheeseThreshold) {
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

    private int calculateCheeseReturnThreshold() throws GameActionException {
        if (closestRatKing == null) {
            return Constants.MIN_CHEESE_TO_RETURN;
        }

        // Calculate Chebyshev distance (max of |dx|, |dy|)
        MapLocation myLoc = rc.getLocation();
        int dx = Math.abs(myLoc.x - closestRatKing.x);
        int dy = Math.abs(myLoc.y - closestRatKing.y);
        int chebyshevDist = Math.max(dx, dy);

        // Linear interpolation: closer to king -> need more cheese to return; farther -> return sooner
        int distanceRange = Constants.CHEESE_TILES_TO_RETURN_MAX - Constants.CHEESE_TILES_TO_RETURN_MIN;
        int cheeseRange = Constants.MAX_CHEESE_TO_RETURN - Constants.MIN_CHEESE_TO_RETURN;
        int distFromMin = chebyshevDist - Constants.CHEESE_TILES_TO_RETURN_MIN;
        int cheeseThreshold = Constants.MAX_CHEESE_TO_RETURN - (cheeseRange * distFromMin / distanceRange);

        // Clamp for distances outside [MIN, MAX] so we don't return with < MIN or require > MAX
        cheeseThreshold = Math.max(Constants.MIN_CHEESE_TO_RETURN,
            Math.min(Constants.MAX_CHEESE_TO_RETURN, cheeseThreshold));

        // When global cheese is low, lower the threshold so we return with less carried cheese
        int reduction = 0;
        int global = rc.getGlobalCheese();
        if (global < Constants.CHEESE_GLOBAL_NO_EFFECT) {
            int range = Constants.CHEESE_GLOBAL_NO_EFFECT - Constants.CHEESE_GLOBAL_MAX_EFFECT;
            int maxReduction = Constants.MIN_CHEESE_TO_RETURN - Constants.CHEESE_GLOBAL_RETURN_FLOOR;
            int amount = Constants.CHEESE_GLOBAL_NO_EFFECT
                - Math.min(Constants.CHEESE_GLOBAL_NO_EFFECT, Math.max(Constants.CHEESE_GLOBAL_MAX_EFFECT, global));
            reduction = amount * maxReduction / range;
            cheeseThreshold = Math.max(Constants.CHEESE_GLOBAL_RETURN_FLOOR, cheeseThreshold - reduction);
        }

        Debug.addIndicatorString(" CT: " + cheeseThreshold + (reduction > 0 ? " (-" + reduction + ")" : ""));
        return cheeseThreshold;
    }

    RobotInfo getClosestEnemy(RobotInfo[] robots) {
        RobotInfo target = null;
        MapLocation me = Robot.rc.getLocation();
        int minDist = Constants.INF;

        for (RobotInfo r : robots) {
            MapLocation rloc = r.getLocation();
            int dist = me.distanceSquaredTo(rloc);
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

    void updateLastSeenEnemy() throws GameActionException {
        if (lastSeenEnemy == null)
            return;

        if (rc.canSenseLocation(lastSeenEnemy)) {
            if (rc.senseNearbyRobots(Robot.visionRadiusSquared).length == 0) {
                lastSeenEnemy = null;
            }
        }
    }

    private void checkSpawnRatKingAlive() throws GameActionException {
        if (spawnerRatKingIndex == null)
            return;

        MapLocation ratKingLoc = CommsArray.readRatKingLoc(spawnerRatKingIndex);
        if (ratKingLoc == null) {
            // Spawn rat king is dead, find closest
            MapLocation myLoc = Robot.rc.getLocation();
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
                    if (!rc.onTheMap(slot)) continue;

                    if (rc.canSenseLocation(slot)) {
                        MapInfo info = rc.senseMapInfo(slot);
                        if (!info.isPassable()) continue;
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
                if (!rc.onTheMap(tile)) return true;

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
        MapLocation rallyPoint = CommsArray.readFormationRallyPoint();
        if (rallyPoint == null) {
            return;
        }

        if (!rc.isActionReady()) {
            return;
        }

        if (rc.getGlobalCheese() < 50) {
            return;
        }

        if (rc.canBecomeRatKing()) {
            rc.becomeRatKing();
            CommsArray.init();
        }
    }
}
