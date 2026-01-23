package bot2;

import battlecode.common.*;

public class BabyRat extends Robot {
    MapLocation symTarget;
    MapLocation lastSeenEnemyRatKing;
    boolean returning = false;
    boolean hasMicro = false;

    BabyRat(RobotController rc) throws GameActionException {
        super(rc);

        if (rc.getRoundNum() < Constants.SYMMETRY_TURNS) {
            Symmetry.setBase(rc.getLocation());
        }
    }

    @Override
    void startTurn() throws GameActionException {
        if (Symmetry.getSym() == 0)
            Symmetry.syncSym();

        Debug.addIndicatorString("Sym: " + Symmetry.getSym());

        CarryManager.tryPickup();
        CarryManager.tryThrow();

        updateHelpTarget();

        AttackManager.attack();
        if (isFull())
            returning = true;

        microManager.computeMicroArray();
        hasMicro = microManager.doMicro();
        Debug.addIndicatorString(" Has Micro: " + hasMicro);

        MapData.updateClosestMine();
        Comms.readSqueaks();
        symTarget = Symmetry.getTarget();
    }

    @Override
    void runTurn() throws GameActionException {
        move();
        CheeseManager.tryGrabCheese();
        // TrapManager.placeRatTrap();
        tryToTransfer();
        tryDig();
    }

    @Override
    void endTurn() throws GameActionException {
        Symmetry.checkSym();
        Comms.squeakEnemy();
        Comms.squeakSym();
    }

    void move() throws GameActionException {
        if (hasMicro || !rc.isMovementReady())
            return;
        MapLocation target = getTarget();
        Debug.addIndicatorString("Target: " + target);
        pathfinding.moveTo(target);
    }

    void tryToTransfer() throws GameActionException {
        MapLocation ratKingLoc = rkManager.getClosestRatKing(rc.getLocation());
        int amount = rc.getRawCheese();
        if (!rc.canTransferCheese(rkManager.getClosestRatKing(ratKingLoc), amount))
            return;

        rc.transferCheese(ratKingLoc, amount);
        returning = false;
    }

    void tryDig() throws GameActionException {
        if (rc.getAllCheese() < 1500)
            return;
        MapLocation me = rc.getLocation();
        for (Direction d : directions) {
            MapLocation loc = me.add(d);
            if (rc.canRemoveDirt(loc))
                rc.removeDirt(loc);
        }
    }

    MapLocation getTarget() throws GameActionException {
        MapLocation target = null;

        if (returning || reportSym())
            return rkManager.getClosestRatKing(rc.getLocation());

        if (helpTarget != null)
            return helpTarget;

        RobotInfo r = getClosestEnemy(rc.senseNearbyRobots(Robot.visionRadiusSquared, Robot.opponent));
        if (r != null) {
            target = r.getLocation();
        }

        if (target == null)
            target = CheeseManager.findNearestCheese();

        // if (target == null && MapData.closestMine != null && rc.getAllCheese() < 500)
        // return MapData.closestMine;

        // if (Symmetry.getSym() != 0) {
        // MapLocation ratKingLoc = rkManager.getClosestRatKing(rc.getLocation());
        // target = Symmetry.getSymmetric(ratKingLoc);
        // }
        if (symTarget != null)
            return symTarget;
        if (target == null)
            target = lastSeenEnemyRatKing;
        if (target == null)
            target = explore.getExploreTarget();
        return target;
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

    boolean reportSym() throws GameActionException {
        return Symmetry.getSym() != 0 && Comms.getSymFromArray() == 0;
    }
}
