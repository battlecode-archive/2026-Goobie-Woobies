package v20;

import battlecode.common.Direction;
import battlecode.common.GameActionException;
import battlecode.common.MapLocation;
import battlecode.common.RobotController;
import battlecode.common.RobotInfo;
import battlecode.common.UnitType;

public class BabyRat extends Robot {
    MapLocation symTarget;
    MapLocation lastSeenEnemyRatKing;
    boolean returning = false;

    BabyRat(RobotController rc) throws GameActionException {
        super(rc);

        if (rc.getRoundNum() < Constants.SYMMETRY_TURNS) {
            Symmetry.setBase(rc.getLocation());
        }
    }

    @Override
    void startTurn() throws GameActionException {
        attack();
        symTarget = Symmetry.getTarget();
    }

    @Override
    void runTurn() throws GameActionException {
        move();
        MapLocation cheese = CheeseManager.findNearestCheese();
        if (cheese != null) {
            CheeseManager.tryGrabCheese(cheese);
            if (rc.getRawCheese() >= Constants.MIN_CHEESE_RETURN)
                returning = true;
        }

        TrapManager.placeRatTrap();
        tryToTransfer();
        tryDig();
    }

    @Override
    void endTurn() throws GameActionException {
        Symmetry.checkSym();
    }

    void move() throws GameActionException {
        if (!rc.isMovementReady())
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
        MapLocation me = rc.getLocation();
        for (Direction d : directions) {
            MapLocation loc = me.add(d);
            if (rc.canRemoveDirt(loc))
                rc.removeDirt(loc);
        }
    }

    MapLocation getTarget() throws GameActionException {
        MapLocation target = null;

        if (returning)
            return rkManager.getClosestRatKing(rc.getLocation());

        target = getClosestEnemy(rc.senseNearbyRobots(Robot.visionRadiusSquared, Robot.opponent));
        // Keep 1 away for now
        if (target != null) {
            Direction dir = target.directionTo(rc.getLocation());
            target = target.add(dir);
        }

        if (symTarget != null)
            return symTarget;
        if (target == null)
            target = lastSeenEnemyRatKing;
        if (target == null)
            target = CheeseManager.findNearestCheese();
        if (target == null)
            target = explore.getExploreTarget();
        return target;
    }

    void attack() throws GameActionException {
        if (!rc.isActionReady())
            return;

        RobotInfo[] robots = rc.senseNearbyRobots(Robot.visionRadiusSquared, Robot.opponent);
        for (RobotInfo r : robots) {
            MapLocation rl = r.getLocation();
            if (r.getType() == UnitType.RAT_KING) {
                for (Direction d : directions) {
                    MapLocation loc = rl.add(d);
                    if (!rc.canSenseLocation(loc))
                        continue;

                    if (!rc.canAttack(loc))
                        continue;

                    rc.attack(loc);
                    break;
                }
            }

            if (rc.canAttack(rl))
                rc.attack(rl);
        }
    }

    MapLocation getClosestEnemy(RobotInfo[] robots) {
        MapLocation target = null;
        MapLocation me = Robot.rc.getLocation();
        int minDist = Constants.INF;

        for (RobotInfo r : robots) {
            if (r.getType() == UnitType.RAT_KING)
                lastSeenEnemyRatKing = r.getLocation();
            MapLocation rloc = r.getLocation();
            int dist = me.distanceSquaredTo(rloc);
            if (target == null || dist < minDist) {
                target = rloc;
                minDist = dist;
            }
        }

        return target;
    }
}
