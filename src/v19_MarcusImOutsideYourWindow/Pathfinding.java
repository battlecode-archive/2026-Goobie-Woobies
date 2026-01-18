package v19_MarcusImOutsideYourWindow;

import battlecode.common.*;

public class Pathfinding {
    static BugNav bugNav;
    static final int GREEDY_TURNS = 4;
    static int turnsBugNav = 0;
    static MapLocation currentTarget = null;
    static boolean turnRight = true;
    static boolean allowedToTurnForFun = true;

    static void init() {
        bugNav = new BugNav();
    }

    static void reset() {
        turnsBugNav = 0;
        MapTracker.reset();
        bugNav.resetPathfinding();
    }

    static void update(MapLocation target) {
        if (currentTarget == null || target.distanceSquaredTo(currentTarget) > 0) {
            reset();
        } else
            --turnsBugNav;
        currentTarget = target;
        MapTracker.add(Robot.rc.getLocation());
    }

    static void moveTo(MapLocation target) throws GameActionException {
        RobotController rc = Robot.rc;
        if (target == null)
            return;

        if (!rc.isMovementReady())
            return;
        if (rc.getLocation().distanceSquaredTo(target) == 0)
            return;

        update(target);

        if (!bugNav.isUsingBugnav() && turnsBugNav <= 0) {
            Direction dir = getGreedyDirection(target);

            if (dir != null && !MapTracker.check(rc.getLocation().add(dir))) {
                MovementManager.move(dir);
            } else {
                turnsBugNav = GREEDY_TURNS;
                bugNav.moveTo(target);
            }
        } else {
            bugNav.moveTo(target);
        }

        if (!allowedToTurnForFun && rc.canTurn()) {
            Direction d = rc.getDirection();
            if (turnRight)
                rc.turn(d.rotateRight().rotateRight());
            else
                rc.turn(d.rotateLeft().rotateLeft());

            turnRight = !turnRight;
        }
    }

    static Direction getGreedyDirection(MapLocation target) {
        RobotController rc = Robot.rc;
        MapLocation cur = rc.getLocation();

        Direction bestDir = null;
        int bestDist = cur.distanceSquaredTo(target);

        for (Direction d : Robot.DIRECTIONS) {
            if (!rc.canMove(d))
                continue;

            MapLocation next = cur.add(d);
            int dist = next.distanceSquaredTo(target);

            if (dist < bestDist) {
                bestDist = dist;
                bestDir = d;
            }
        }
        return bestDir;
    }
}
