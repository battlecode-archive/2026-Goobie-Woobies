package v15_Penaldo;

import battlecode.common.*;

public class BabyRat extends Robot {
    MapLocation lastSeenEnemyRatKing;
    boolean hasMicro = false;

    BabyRat(RobotController rc) throws GameActionException {
        super(rc);
    }

    @Override
    void beforeTurn() throws GameActionException {
        if (Robot.turnCount == 0) {
            if (!SymmetryManager.isSymmetryDetermined())
                SymmetryManager.setBase(Comms.getClosestRatKing(rc.getLocation()));
        }

        // Sync symmetry from global array before processing squeaks (if not already
        // determined)
        Comms.syncSymmetryFromGlobalArray();

        MovementManager.update();
        updateHelpTarget();
        MicroManager.computeMicroArray();
        hasMicro = MicroManager.doMicro();

        // Process all squeaks (updates SymmetryManager and MapData)
        Comms.processAllSqueaks();
        checkSpawnRatKingAlive();

        MapData.updateClosestMine();

        if (turnCount > 1) {
            SymmetryManager.checkSym();
        }
    }

    @Override
    void turn() throws GameActionException {
        dance();
        CarryManager.tryPickup();
        CarryManager.tryThrow();
        AttackManager.attack();
        move();
        CheeseManager.tryGrabCheese();
        // TrapManager.placeRatTrap();
        tryToTransfer();
    }

    @Override
    void afterTurn() throws GameActionException {
        MapLocation myLoc = Robot.rc.getLocation();

        MapLocation closestRatKingLoc = Comms.getClosestRatKing(myLoc);
        boolean isWithinClosestRatKingVision = myLoc.distanceSquaredTo(closestRatKingLoc) <= UnitType.RAT_KING
                .getVisionRadiusSquared();

        // Squeak all buffered info at end of turn (only once per turn)
        // Priority: squeak to rat king buffer > general tagged locs buffer, and always
        // symmetry info
        Comms.squeakBufferedInfoAtEndOfTurn(isWithinClosestRatKingVision);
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

        int danceSpacing = 100;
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
        MapLocation ratKingLoc = Comms.getClosestRatKing(rc.getLocation());
        int amount = rc.getRawCheese();
        if (!rc.canTransferCheese(ratKingLoc, amount))
            return;

        rc.transferCheese(ratKingLoc, amount);
    }

    MapLocation getTarget() throws GameActionException {
        MapLocation target = null;

        if (needsToReturn())
            return Comms.getClosestRatKing(rc.getLocation());

        if (helpTarget != null)
            return helpTarget;

        RobotInfo r = getClosestEnemy(rc.senseNearbyRobots(Robot.visionRadiusSquared, Robot.opponent));
        if (r != null) {
            target = r.getLocation();
        }

        if (target == null)
            target = CheeseManager.findNearestCheese();

        if (target == null)
            target = MapData.closestMine;

        if (target == null)
            target = lastSeenEnemyRatKing;
        if (target == null)
            target = Explore.getExploreTarget();
        return target;
    }

    boolean needsToReturn() throws GameActionException {
        if (SymmetryManager.isSymmetryDetermined() && !Comms.isSymmetryGloballyKnown())
            return true;
        return rc.getRawCheese() >= Constants.MIN_CHEESE_RETURN;
    }

    RobotInfo getClosestEnemy(RobotInfo[] robots) {
        RobotInfo target = null;
        MapLocation me = Robot.rc.getLocation();
        int minDist = Constants.INF;

        for (RobotInfo r : robots) {
            if (r.getType() == UnitType.RAT_KING)
                lastSeenEnemyRatKing = r.getLocation();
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

    /**
     * Checks if the spawn rat king is still alive.
     * If not, swaps to the closest rat king.
     */
    private void checkSpawnRatKingAlive() throws GameActionException {
        if (spawnerRatKingIndex == null)
            return;

        Comms.TaggedRatKingLocation tagged = Comms.readTaggedRatKingLoc(spawnerRatKingIndex);
        if (tagged == null) {
            // Spawn rat king is dead, find closest
            MapLocation myLoc = Robot.rc.getLocation();
            MapLocation closestKing = Comms.getClosestRatKing(myLoc);
            if (closestKing != null) {
                for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
                    Comms.TaggedRatKingLocation otherTagged = Comms.readTaggedRatKingLoc(i);
                    if (otherTagged != null && otherTagged.location().equals(closestKing)) {
                        spawnerRatKingIndex = i;
                        Debug.addIndicatorString("switched to rk: " + spawnerRatKingIndex);
                        return;
                    }
                }
            }
        }
    }
}
