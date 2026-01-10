package v02_Colt.Movement;

import battlecode.common.*;
import v02_Colt.Robot;
import v02_Colt.UnitModules.MapData;

public class BugNav {
    static RobotController rc;

    // Config
    static final int MAX_STACK_SIZE = 100;

    // State
    Direction[] bugStack = new Direction[MAX_STACK_SIZE];
    int bugStackIndex = 0;
    MapLocation lastTargetLocation = null;
    MapLocation lastLocation;
    MapLocation currentLocation;
    int stuckTurns = 0;
    boolean jiggleRight = false;
    boolean RIGHT = Robot.clockwisePriority;

    // Parameters set per moveTo call
    boolean allowTurning;
    boolean allowRemoveDirt;

    BugNav() {
        rc = Robot.rc;
    }

    /**
     * Main entry point for BugNav pathfinding.
     *
     * @param target          The target location to move towards
     * @param allowTurning    If true, allows turning to face direction before moving
     * @param allowRemoveDirt If true, allows removing dirt in the way
     */
    public void moveTo(MapLocation target, boolean allowTurning, boolean allowRemoveDirt) throws GameActionException {
        this.allowTurning = allowTurning;
        this.allowRemoveDirt = allowRemoveDirt;
        bugNav(target);
    }

    void bugNav(MapLocation loc) throws GameActionException {
        rc.setIndicatorLine(rc.getLocation(), loc, 0, 255, 0);

        if (!rc.isMovementReady()) {
            return;
        }

        lastLocation = currentLocation;
        currentLocation = rc.getLocation();

        // Reset conditions
        if (lastTargetLocation == null || lastTargetLocation.distanceSquaredTo(loc) > 8 || bugStackIndex >= MAX_STACK_SIZE - 10) {
            bugStack = new Direction[MAX_STACK_SIZE];
            bugStackIndex = 0;
            lastTargetLocation = loc;
            lastLocation = rc.getLocation();
        }
        if (lastTargetLocation != null && lastTargetLocation.distanceSquaredTo(loc) <= 8) {
            lastTargetLocation = loc;
        }

        // Pop directions off of the stack
        while (bugStackIndex != 0 && (canMoveOrDig(bugStack[bugStackIndex - 1]))
                || (bugStackIndex > 1 && canMoveOrDig(bugStack[bugStackIndex - 2]))
                && !rc.getLocation().add(bugStack[bugStackIndex - 2]).equals(lastLocation)) {
            bugStackIndex--;
        }

        if (reachableFrom(rc.getLocation(), loc)) {
            bugStack = new Direction[MAX_STACK_SIZE];
            bugStackIndex = 0;
        }

        // Going directly to the target
        if (bugStackIndex == 0) {
            Direction dirToTarget = dirTo(loc);
            Direction bestDir = null;
            int bestScore = -9999;
//            boolean ignoreEmpty = rc.getType() == UnitType.SOLDIER && state != UnitState.REFILLING;
//            int score1 = tileScore(rc.getLocation().add(dirToTarget), ignoreEmpty);
//            int score2 = tileScore(rc.getLocation().add(dirToTarget.rotateLeft()), ignoreEmpty);
//            int score3 = tileScore(rc.getLocation().add(dirToTarget.rotateRight()), ignoreEmpty);

            int score1 = 0;
            int score2 = 0;
            int score3 = 0;

            // Jiggle if cardinal
            if (dirToTarget.ordinal() % 2 == 0 && distTo(loc) > 50) {
                if (rc.getRoundNum() % 4 < 2) score2++;
                else score3++;
            }

            if (canMoveOrDig(dirToTarget) && score1 > bestScore && !rc.getLocation().add(dirToTarget).equals(lastLocation)) {
                bestDir = dirToTarget;
                bestScore = score1;
            }
            if (canMoveOrDig(dirToTarget.rotateLeft()) && score2 > bestScore && !rc.getLocation().add(dirToTarget.rotateLeft()).equals(lastLocation)) {
                bestDir = dirToTarget.rotateLeft();
                bestScore = score2;
            }
            if (canMoveOrDig(dirToTarget.rotateRight()) && score3 > bestScore && !rc.getLocation().add(dirToTarget.rotateRight()).equals(lastLocation)) {
                bestDir = dirToTarget.rotateRight();
                bestScore = score3;
            }

            if (bestDir != null && bestScore > -20) {
                doMove(bestDir);
                return;
            }

            // Check if all blocking tiles are robots
            MapLocation locCheck = rc.getLocation().add(dirToTarget);
            boolean checkFrontRobot = rc.onTheMap(locCheck) && rc.canSenseRobotAtLocation(locCheck);
            locCheck = rc.getLocation().add(dirToTarget.rotateLeft());
            boolean checkLeftRobot = rc.onTheMap(locCheck) && rc.canSenseRobotAtLocation(locCheck);
            locCheck = rc.getLocation().add(dirToTarget.rotateRight());
            boolean checkRightRobot = rc.onTheMap(locCheck) && rc.canSenseRobotAtLocation(locCheck);
            if (checkFrontRobot && checkLeftRobot && checkRightRobot) {
                fuzzyMove(dirToTarget.opposite());
                return;
            }

            bugStack[bugStackIndex] = RIGHT ? dirToTarget.rotateLeft():dirToTarget.rotateRight();
            bugStackIndex++;
        }

        // Add subsequent directions if can't move towards the target
        if (RIGHT) {
            Direction dir = bugStack[bugStackIndex - 1].rotateRight();
            for (int i = 0; i < 8; i++) {
                if (!canMoveOrDig(dir)) {
                    if (!rc.onTheMap(rc.getLocation().add(dir))) {
                        bugStack = new Direction[MAX_STACK_SIZE];
                        bugStackIndex = 0;
                        RIGHT = !RIGHT;
                        break;
                    }
                    bugStack[bugStackIndex] = dir;
                    bugStackIndex++;
                } else {
                    doMove(dir);
                    return;
                }
                dir = dir.rotateRight();
            }
        } else {
            Direction dir = bugStack[bugStackIndex - 1].rotateLeft();
            for (int i = 0; i < 8; i++) {
                if (!canMoveOrDig(dir)) {
                    if (!rc.onTheMap(rc.getLocation().add(dir))) {
                        bugStack = new Direction[MAX_STACK_SIZE];
                        bugStackIndex = 0;
                        RIGHT = !RIGHT;
                        break;
                    }
                    bugStack[bugStackIndex] = dir;
                    bugStackIndex++;
                } else {
                    doMove(dir);
                    return;
                }
                dir = dir.rotateLeft();
            }
        }
    }

    boolean reachableFrom(MapLocation from, MapLocation to) {
        // Check if target is unseen or is a wall
        if (!MapData.hasSeen(to) || MapData.isWall(to)) {
            return false;
        }

        // Walk the line from 'from' to 'to' and check each tile
        MapLocation checkLoc = from;
        while (!checkLoc.equals(to)) {
            if (!rc.onTheMap(checkLoc) || !MapData.hasSeen(checkLoc) || MapData.isWall(checkLoc)) {
                return false;
            }
            checkLoc = checkLoc.add(checkLoc.directionTo(to));
        }
        return true;
    }

    Direction dirTo(MapLocation loc) {
        return rc.getLocation().directionTo(loc);
    }

    int distTo(MapLocation loc) {
        return rc.getLocation().distanceSquaredTo(loc);
    }

    /**
     * Checks if we can move in a direction, OR if we can clear dirt there (when allowRemoveDirt is true).
     * Use this instead of rc.canMove() for pathfinding decisions.
     */
    boolean canMoveOrDig(Direction dir) {
        if (rc.canMove(dir)) {
            return true;
        }
        if (allowRemoveDirt) {
            MapLocation targetLoc = rc.getLocation().add(dir);
            // Check if it's dirt we can clear
            if (rc.onTheMap(targetLoc) && MapData.hasSeen(targetLoc) && MapData.hasDirt(targetLoc)) {
                return rc.canRemoveDirt(targetLoc);
            }
        }
        return false;
    }

    /**
     * Single point of exit for all BugNav movement.
     * All movement decisions funnel through here.
     */
    void doMove(Direction dir) throws GameActionException {
        if (dir == null || dir == Direction.CENTER) {
            return;
        }

        // if can remove dirt and dirt is in the way, remove it
        if (allowRemoveDirt) {
            // get tile we wanna move to from mapdata and check if it has dirt
            MapLocation targetLoc = rc.getLocation().add(dir);
            if (MapData.hasSeen(targetLoc) && MapData.hasDirt(targetLoc)) {
                if (rc.canRemoveDirt(targetLoc)) {
                    rc.removeDirt(targetLoc);
                    return;
                }
            }
        }

        if (rc.canMove(dir)) {
            // if we can turn to face movement dir, do that
            if (allowTurning && Robot.rc.canTurn(dir)) {
                Robot.rc.turn(dir);
            }
            rc.move(dir);
        }
    }

    void fuzzyMove(Direction dir) throws GameActionException {
        // Simple fuzzy move - try dir, then rotations
        if (canMoveOrDig(dir)) {
            doMove(dir);
            return;
        }
        if (canMoveOrDig(dir.rotateLeft())) {
            doMove(dir.rotateLeft());
            return;
        }
        if (canMoveOrDig(dir.rotateRight())) {
            doMove(dir.rotateRight());
        }
    }
}
