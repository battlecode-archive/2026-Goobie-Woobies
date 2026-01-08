package v02_Colt.Movement;

import battlecode.common.*;
import v02_Colt.Robot;

import static v02_Colt.Constants.*;

public class BugNav {
    static int H, W;
    final int MAX_TURNS_MOVING_TO_OBSTACLE = 2;
    final int MIN_DIST_RESET = 3;
    RobotController rc;
    int bugPathIndex = 0;
    Boolean rotateRight = null;
    MapLocation lastObstacleFound = null;
    MapLocation lastCurrent = null;
    int minDistToTarget = INF;
    MapLocation minLocationToTarget = null;
    MapLocation prevTarget = null;
    Direction[] dirs = Direction.values();
    int[][] states;
    MapLocation myLoc;
    int round;
    int turnsMovingToObstacle = 0;

    BugNav() {
        this.rc = Robot.rc;
        H = Robot.H;
        W = Robot.W;
        this.states = new int[W][H];
    }

    void update() {
        if (!rc.isMovementReady())
            return;
        myLoc = rc.getLocation();
        round = rc.getRoundNum();
    }

    void moveTo(MapLocation target) throws GameActionException {
        moveTo(target, true);
    }

    void moveTo(MapLocation target, boolean allowTurning) throws GameActionException {
        if (!rc.isMovementReady())
            return;
        if (target == null)
            target = rc.getLocation();

        update();

        if (prevTarget == null) {
            resetPathfinding();
            rotateRight = null;
        } else {
            int distTargets = target.distanceSquaredTo(prevTarget);
            if (distTargets > 0) {
                if (distTargets >= MIN_DIST_RESET) {
                    rotateRight = null;
                    resetPathfinding();
                } else {
                    softReset(target);
                }
            }
        }

        prevTarget = target;

        checkState();
        myLoc = rc.getLocation();

        int d = myLoc.distanceSquaredTo(target);
        if (d == 0) {
            return;
        }

        if (d < minDistToTarget) {
            resetPathfinding();
            minDistToTarget = d;
            minLocationToTarget = myLoc;
        }

        Direction dir = myLoc.directionTo(target);
        if (lastObstacleFound == null) {
            if (tryGreedyMove(allowTurning)) {
                resetPathfinding();
                return;
            }
        } else {
            dir = myLoc.directionTo(lastObstacleFound);
        }

        try {
            if (MovementManager.canMove(dir)) {
                MovementManager.move(dir, allowTurning);
                if (lastObstacleFound != null) {
                    ++turnsMovingToObstacle;
                    lastObstacleFound = rc.getLocation().add(dir);
                    // Reset if we've been moving toward obstacle too long or hit map edge
                    if (turnsMovingToObstacle >= MAX_TURNS_MOVING_TO_OBSTACLE) {
                        resetPathfinding();
                    } else if (!rc.onTheMap(lastObstacleFound)) {
                        resetPathfinding();
                    }
                }
                return;
            } else
                turnsMovingToObstacle = 0;

            checkRotate(dir);

            // Bug navigation: follow obstacle boundary by rotating around it
            int i = 16;
            while (i-- > 0) {
                if (MovementManager.canMove(dir)) {
                    MovementManager.move(dir, allowTurning);
                    return;
                }
                MapLocation newLoc = myLoc.add(dir);
                if (!rc.onTheMap(newLoc))
                    rotateRight = !rotateRight; // Reverse direction at map edge
                else
                    lastObstacleFound = newLoc;
                if (rotateRight)
                    dir = dir.rotateRight();
                else
                    dir = dir.rotateLeft();
            }

            if (MovementManager.canMove(dir)) {
                MovementManager.move(dir, allowTurning);
            }
        } catch (Throwable t) {
            t.printStackTrace();
        }
    }

//    boolean tryGreedyMove() {
//        try {
//            MapLocation myLoc = rc.getLocation();
//            Direction dir = myLoc.directionTo(prevTarget);
//            if (MovementManager.canMove(dir)) {
//                MovementManager.move(dir);
//                return true;
//            }
//            int dist = myLoc.distanceSquaredTo(prevTarget);
//            int dist1 = INF, dist2 = INF;
//            Direction dir1 = dir.rotateRight();
//            MapLocation newLoc = myLoc.add(dir1);
//            if (MovementManager.canMove(dir1))
//                dist1 = newLoc.distanceSquaredTo(prevTarget);
//            Direction dir2 = dir.rotateLeft();
//            newLoc = myLoc.add(dir2);
//            if (MovementManager.canMove(dir2))
//                dist2 = newLoc.distanceSquaredTo(prevTarget);
//            if (dist1 < dist && dist1 < dist2) {
//                MovementManager.move(dir1);
//                return true;
//            }
//            if (dist2 < dist && dist2 < dist1) {
//                MovementManager.move(dir2);
//                return true;
//            }
//        } catch (Throwable t) {
//            t.printStackTrace();
//        }
//        return false;
//    }

    boolean tryGreedyMove(boolean allowTurning) throws GameActionException {
        MapLocation myLoc = rc.getLocation();
        Direction dirToTarget = myLoc.directionTo(prevTarget);

        // Find best move: prioritize lower cost, then closer distance
        Direction bestDir = null;
        int bestCost = Integer.MAX_VALUE;
        int bestDist = Integer.MAX_VALUE;

        Direction[] dirsToCheck = {
            dirToTarget,
            dirToTarget.rotateRight(),
            dirToTarget.rotateLeft()
        };

        for (Direction dir : dirsToCheck) {
            if (MovementManager.canMove(dir)) {
                MapLocation newLoc = myLoc.add(dir);
                int moveCost = MovementManager.getMoveCost(dir);
                int distToTarget = newLoc.distanceSquaredTo(prevTarget);

                if (moveCost < bestCost ||
                    (moveCost == bestCost && distToTarget < bestDist)) {
                    bestDir = dir;
                    bestCost = moveCost;
                    bestDist = distToTarget;
                }
            }
        }

        if (bestDir != null) {
            MovementManager.move(bestDir, allowTurning);
            return true;
        }

        return false;

    }


    /**
     * Determines rotation direction by finding first passable direction on each side,
     * then choosing the side that gets closer to the target.
     */
    void checkRotate(Direction dir) throws GameActionException {
        if (rotateRight != null)
            return;
        Direction dirLeft = dir;
        Direction dirRight = dir;
        int i = 8;
        while (--i >= 0) {
            if (!MovementManager.canMove(dirLeft))
                dirLeft = dirLeft.rotateLeft();
            else
                break;
        }
        i = 8;
        while (--i >= 0) {
            if (!MovementManager.canMove(dirRight))
                dirRight = dirRight.rotateRight();
            else
                break;
        }
        int distLeft = myLoc.add(dirLeft).distanceSquaredTo(prevTarget),
            distRight = myLoc.add(dirRight).distanceSquaredTo(prevTarget);
        rotateRight = distRight < distLeft;
    }

    void resetPathfinding() {
        lastObstacleFound = null;
        minDistToTarget = INF;
        ++bugPathIndex;
        turnsMovingToObstacle = 0;
    }

    void softReset(MapLocation target) {
        if (minLocationToTarget != null)
            minDistToTarget = minLocationToTarget.distanceSquaredTo(target);
        else
            resetPathfinding();
    }

    /**
     * Checks for cycles by encoding pathfinding state into a single integer.
     * State encoding: [bugPathIndex (14 bits)] [obstacle x (6 bits)] [obstacle y (6 bits)] [rotation (2 bits)]
     * If we've been in this exact state before, we're in a cycle and reset.
     */
    void checkState() {
        int x, y;
        if (lastObstacleFound == null) {
            x = 61; // Sentinel value when no obstacle
            y = 61;
        } else {
            x = lastObstacleFound.x;
            y = lastObstacleFound.y;
        }
        int state = (bugPathIndex << 14) | (x << 8) | (y << 2);
        if (rotateRight != null) {
            if (rotateRight)
                state |= 1;
            else
                state |= 2;
        }
        if (states[myLoc.x][myLoc.y] == state) {
            resetPathfinding();
        }

        states[myLoc.x][myLoc.y] = state;
    }
}
