package v17_GlubtubbisWepple;

import battlecode.common.*;

public class BabyRat extends Robot {
    MapLocation lastSeenEnemy;
    boolean hasMicro = false;
    MapLocation earlyExploreLoc = null;

    BabyRat(RobotController rc) throws GameActionException {
        super(rc);
        MicroManager.init();
        Explore.init();
    }

    @Override
    void beforeTurn() throws GameActionException {
        MapData.updateMapInfos();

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
        MapData.updateClosestMine();

        MicroManager.computeMicroArray();
        hasMicro = MicroManager.doMicro();

        checkSpawnRatKingAlive();

        if (turnCount > 1) {
            SymmetryManager.checkSym();
        }
    }

    @Override
    void turn() throws GameActionException {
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
        MapLocation ratKingLoc = CommsArray.getClosestRatKing(rc.getLocation());
        int amount = rc.getRawCheese();
        if (!rc.canTransferCheese(ratKingLoc, amount))
            return;

        rc.transferCheese(ratKingLoc, amount);
    }

    MapLocation getTarget() throws GameActionException {
        MapLocation target = null;

        if (earlyExploreLoc != null) {
            if (MapData.hasSeen(earlyExploreLoc)) {
                earlyExploreLoc = null;
            } else {
                return earlyExploreLoc;
            }
        }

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
            if (target != null && rc.canTurn())
                rc.turn(rc.getDirection());
        }

        if (needsToReturn())
            return CommsArray.getClosestRatKing(rc.getLocation());

        if (target == null) {
            target = Explore.getEarlySymTarget();
            if (target != null) {
                earlyExploreLoc = target;
            } else {
                // explore target or exploit target?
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
        if (CommsSqueak.hasNewSymmetryForKing && !CommsArray.isSymmetryGloballyKnown())
            return true;

        if (CommsSqueak.discoveredPOILocsForKing.size() > 0)
            return true;

        int cheeseThreshold = calculateCheeseReturnThreshold();
        return rc.getRawCheese() >= cheeseThreshold;
    }

    private int calculateCheeseReturnThreshold() throws GameActionException {
        MapLocation closestRatKing = CommsArray.getClosestRatKing(rc.getLocation());

        if (closestRatKing == null) {
            return Constants.MIN_CHEESE_TO_RETURN;
        }

        // Calculate Chebyshev distance (max of |dx|, |dy|)
        MapLocation myLoc = rc.getLocation();
        int dx = Math.abs(myLoc.x - closestRatKing.x);
        int dy = Math.abs(myLoc.y - closestRatKing.y);
        int chebyshevDist = Math.max(dx, dy);

        // Linear interpolation
        int distanceRange = Constants.CHEESE_TILES_TO_RETURN_MAX - Constants.CHEESE_TILES_TO_RETURN_MIN;
        int cheeseRange = Constants.MAX_CHEESE_TO_RETURN - Constants.MIN_CHEESE_TO_RETURN;
        int distFromMin = chebyshevDist - Constants.CHEESE_TILES_TO_RETURN_MIN;
        int cheeseThreshold = Constants.MAX_CHEESE_TO_RETURN - (cheeseRange * distFromMin / distanceRange);

        Debug.addIndicatorString(" CT: " + cheeseThreshold);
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
            MapLocation closestKing = CommsArray.getClosestRatKing(myLoc);
            if (closestKing != null) {
                for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
                    MapLocation otherRatKingLoc = CommsArray.readRatKingLoc(i);
                    if (otherRatKingLoc != null && otherRatKingLoc.equals(closestKing)) {
                        spawnerRatKingIndex = i;
                        Debug.addIndicatorString("switched to rk: " + spawnerRatKingIndex);
                        return;
                    }
                }
            }
        }
    }
}
