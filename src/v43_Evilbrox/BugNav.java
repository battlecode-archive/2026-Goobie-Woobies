package v43_Evilbrox;

import battlecode.common.*;

public class BugNav {
    static int MAX_STACK_SIZE = 100;
    static Direction[] bugStack = new Direction[MAX_STACK_SIZE];
    static int bugStackIndex = 0;
    static MapLocation lastTargetLocation = null;
    static MapLocation lastLocation;
    static MapLocation currentLocation;

    static boolean allowedToTurnForFun = true;
    static boolean turnRight = true;

    static final Direction[] FUZZY_C = new Direction[] { Direction.CENTER };

    static final Direction[] FUZZY_N_R = new Direction[] {
        Direction.NORTH,
        Direction.NORTHEAST,
        Direction.NORTHWEST,
        Direction.EAST,
        Direction.WEST,
        Direction.SOUTHEAST,
        Direction.SOUTHWEST,
        Direction.SOUTH
    };

    static final Direction[] FUZZY_NE_R = new Direction[] {
        Direction.NORTHEAST,
        Direction.EAST,
        Direction.NORTH,
        Direction.SOUTHEAST,
        Direction.NORTHWEST,
        Direction.SOUTH,
        Direction.WEST,
        Direction.SOUTHWEST
    };

    static final Direction[] FUZZY_NW_R = new Direction[] {
        Direction.NORTHWEST,
        Direction.NORTH,
        Direction.WEST,
        Direction.NORTHEAST,
        Direction.SOUTHWEST,
        Direction.EAST,
        Direction.SOUTH,
        Direction.SOUTHEAST
    };

    static final Direction[] FUZZY_E_R = new Direction[] {
        Direction.EAST,
        Direction.SOUTHEAST,
        Direction.NORTHEAST,
        Direction.SOUTH,
        Direction.NORTH,
        Direction.SOUTHWEST,
        Direction.NORTHWEST,
        Direction.WEST
    };

    static final Direction[] FUZZY_W_R = new Direction[] {
        Direction.WEST,
        Direction.NORTHWEST,
        Direction.SOUTHWEST,
        Direction.NORTH,
        Direction.SOUTH,
        Direction.NORTHEAST,
        Direction.SOUTHEAST,
        Direction.EAST
    };

    static final Direction[] FUZZY_SE_R = new Direction[] {
        Direction.SOUTHEAST,
        Direction.SOUTH,
        Direction.EAST,
        Direction.SOUTHWEST,
        Direction.NORTHEAST,
        Direction.WEST,
        Direction.NORTH,
        Direction.NORTHWEST
    };

    static final Direction[] FUZZY_SW_R = new Direction[] {
        Direction.SOUTHWEST,
        Direction.WEST,
        Direction.SOUTH,
        Direction.NORTHWEST,
        Direction.SOUTHEAST,
        Direction.NORTH,
        Direction.EAST,
        Direction.NORTHEAST
    };

    static final Direction[] FUZZY_S_R = new Direction[] {
        Direction.SOUTH,
        Direction.SOUTHWEST,
        Direction.SOUTHEAST,
        Direction.WEST,
        Direction.EAST,
        Direction.NORTHWEST,
        Direction.NORTHEAST,
        Direction.NORTH
    };


    static final Direction[] FUZZY_N_L = new Direction[] {
        Direction.NORTH,
        Direction.NORTHWEST,
        Direction.NORTHEAST,
        Direction.WEST,
        Direction.EAST,
        Direction.SOUTHWEST,
        Direction.SOUTHEAST,
        Direction.SOUTH
    };

    static final Direction[] FUZZY_NE_L = new Direction[] {
        Direction.NORTHEAST,
        Direction.NORTH,
        Direction.EAST,
        Direction.NORTHWEST,
        Direction.SOUTHEAST,
        Direction.WEST,
        Direction.SOUTH,
        Direction.SOUTHWEST
    };

    static final Direction[] FUZZY_NW_L = new Direction[] {
        Direction.NORTHWEST,
        Direction.WEST,
        Direction.NORTH,
        Direction.SOUTHWEST,
        Direction.NORTHEAST,
        Direction.SOUTH,
        Direction.EAST,
        Direction.SOUTHEAST
    };

    static final Direction[] FUZZY_E_L = new Direction[] {
        Direction.EAST,
        Direction.NORTHEAST,
        Direction.SOUTHEAST,
        Direction.NORTH,
        Direction.SOUTH,
        Direction.NORTHWEST,
        Direction.SOUTHWEST,
        Direction.WEST
    };

    static final Direction[] FUZZY_W_L = new Direction[] {
        Direction.WEST,
        Direction.SOUTHWEST,
        Direction.NORTHWEST,
        Direction.SOUTH,
        Direction.NORTH,
        Direction.SOUTHEAST,
        Direction.NORTHEAST,
        Direction.EAST
    };

    static final Direction[] FUZZY_SE_L = new Direction[] {
        Direction.SOUTHEAST,
        Direction.EAST,
        Direction.SOUTH,
        Direction.NORTHEAST,
        Direction.SOUTHWEST,
        Direction.NORTH,
        Direction.WEST,
        Direction.NORTHWEST
    };

    static final Direction[] FUZZY_SW_L = new Direction[] {
        Direction.SOUTHWEST,
        Direction.SOUTH,
        Direction.WEST,
        Direction.SOUTHEAST,
        Direction.NORTHWEST,
        Direction.EAST,
        Direction.NORTH,
        Direction.NORTHEAST
    };

    static final Direction[] FUZZY_S_L = new Direction[] {
        Direction.SOUTH,
        Direction.SOUTHEAST,
        Direction.SOUTHWEST,
        Direction.EAST,
        Direction.WEST,
        Direction.NORTHEAST,
        Direction.NORTHWEST,
        Direction.NORTH
    };

    static void moveTo(MapLocation loc) throws GameActionException {
        if (loc == null)
            return;
        Debug.setIndicatorLine(Robot.rc.getLocation(), loc, 0, 255, 0);
        bugNav(loc);

        if (allowedToTurnForFun && Robot.rc.canTurn()) {
            Direction d = Robot.rc.getDirection();
            if (turnRight)
                Robot.rc.turn(d.rotateRight().rotateRight());
            else
                Robot.rc.turn(d.rotateLeft().rotateLeft());

            turnRight = !turnRight;
        }
    }

    static void bugNav(MapLocation loc) throws GameActionException {
        if (!Robot.rc.isMovementReady()) {
            return;
        }

        MapLocation me = Robot.rc.getLocation();

        lastLocation = currentLocation;
        currentLocation = me;
        if (lastTargetLocation == null || lastTargetLocation.distanceSquaredTo(loc) > 8
            || bugStackIndex >= MAX_STACK_SIZE - 10) {
            bugStack = new Direction[MAX_STACK_SIZE];
            bugStackIndex = 0;
            lastTargetLocation = loc;
            lastLocation = me;
        }

        if (lastTargetLocation.distanceSquaredTo(loc) <= 8)
            lastTargetLocation = loc;

        while (bugStackIndex != 0 && (Robot.rc.canMove(bugStack[bugStackIndex - 1])
            || (bugStackIndex > 1 && Robot.rc.canMove(bugStack[bugStackIndex - 2])
            && !me.add(bugStack[bugStackIndex - 2]).equals(lastLocation)))) {
            bugStackIndex--;
        }
        if (reachableFrom(me, loc)) {
            bugStack = new Direction[MAX_STACK_SIZE];
            bugStackIndex = 0;
        }

        // going directly to the target
        if (bugStackIndex == 0) {
            Direction dirToTarget = me.directionTo(loc);
            Direction bestDir = null;
            int bestScore = -9999;
            int score1 = tileScore(me.add(dirToTarget));
            int score2 = tileScore(me.add(dirToTarget.rotateLeft()));
            int score3 = tileScore(me.add(dirToTarget.rotateRight()));

            // jiggle if cardinal
            if (dirToTarget.ordinal() % 2 == 0 && me.distanceSquaredTo(loc) > 50) {
                if (Robot.rc.getRoundNum() % 4 < 2)
                    score2++;
                else
                    score3++;
            }

            if (MovementManager.canMove(dirToTarget) && score1 > bestScore
                && !me.add(dirToTarget).equals(lastLocation)) {
                bestDir = dirToTarget;
                bestScore = score1;
            }
            if (MovementManager.canMove(dirToTarget.rotateLeft()) && score2 > bestScore
                && !me.add(dirToTarget.rotateLeft()).equals(lastLocation)) {
                bestDir = dirToTarget.rotateLeft();
                bestScore = score2;
            }
            if (MovementManager.canMove(dirToTarget.rotateRight()) && score3 > bestScore
                && !me.add(dirToTarget.rotateRight()).equals(lastLocation)) {
                bestDir = dirToTarget.rotateRight();
                bestScore = score3;
            }
            if (bestDir != null && bestScore > -20) {
                MovementManager.move(bestDir);
                return;
            }

            // check if all units are robots
            // check if all dirt
            // check if all units are robots
            MapLocation locCheck = me.add(dirToTarget);
            boolean locValid = Robot.rc.onTheMap(locCheck);
            if (locValid && MapData.isDirt(locCheck.x, locCheck.y)) {
                fuzzyMove(dirToTarget);
                return;
            }
            boolean checkFrontRobot = locValid && Robot.rc.canSenseRobotAtLocation(locCheck);

            locCheck = me.add(dirToTarget.rotateLeft());
            locValid = Robot.rc.onTheMap(locCheck);
            if (locValid && MapData.isDirt(locCheck.x, locCheck.y)) {
                fuzzyMove(dirToTarget.rotateLeft());
                return;
            }
            boolean checkLeftRobot = locValid && Robot.rc.canSenseRobotAtLocation(locCheck);

            locCheck = me.add(dirToTarget.rotateRight());
            locValid = Robot.rc.onTheMap(locCheck);
            if (locValid && MapData.isDirt(locCheck.x, locCheck.y)) {
                fuzzyMove(dirToTarget.rotateRight());
                return;
            }
            boolean checkRightRobot = locValid && Robot.rc.canSenseRobotAtLocation(locCheck);

            if (checkFrontRobot && checkLeftRobot && checkRightRobot) {
                fuzzyMove(dirToTarget.opposite());
                return;
            }

            bugStack[bugStackIndex] = Robot.right ? dirToTarget.rotateLeft() : dirToTarget.rotateRight();
            bugStackIndex++;
        }
        // add subsequent directions if cant move towards the target
        if (Robot.right) {
            Direction dir = bugStack[bugStackIndex - 1].rotateRight();
            for (int i = 0; i < 8; i++) {
                if (!MovementManager.canMove(dir)) {
                    if (!Robot.rc.onTheMap(me.add(dir))) {
                        bugStack = new Direction[MAX_STACK_SIZE];
                        bugStackIndex = 0;
                        Robot.right = !Robot.right;
                        break;
                    }
                    bugStack[bugStackIndex] = dir;
                    bugStackIndex++;
                } else {
                    // debugString.append("Wall Following ");
                    MovementManager.move(dir);
                    return;
                }
                dir = dir.rotateRight();
            }
        } else {
            Direction dir = bugStack[bugStackIndex - 1].rotateLeft();
            for (int i = 0; i < 8; i++) {
                if (!MovementManager.canMove(dir)) {
                    if (!Robot.rc.onTheMap(me.add(dir))) {
                        bugStack = new Direction[MAX_STACK_SIZE];
                        bugStackIndex = 0;
                        Robot.right = !Robot.right;
                        break;
                    }
                    bugStack[bugStackIndex] = dir;
                    bugStackIndex++;
                } else {
                    MovementManager.move(dir);
                    return;
                }
                dir = dir.rotateLeft();
            }
        }
    }

    static int tileScore(MapLocation loc) {
        if (!Robot.rc.onTheMap(loc) || MapData.isWall(loc))
            return -9999;

        int score = 0;
        if (MapData.isDirt(loc))
            score -= 20;

        return score;
    }

    static boolean reachableFrom(MapLocation loc, MapLocation target) {
        if (MapData.isWall(target.x, target.y)) {
            return false;
        }
        MapLocation checkLoc = loc;
        while (!checkLoc.equals(target)) {
            if (!Robot.rc.onTheMap(checkLoc) || MapData.isWall(checkLoc.x, checkLoc.y)) {
                return false;
            }
            checkLoc = checkLoc.add(checkLoc.directionTo(target));
        }
        return true;
    }

    static void fuzzyMove(Direction dir) throws GameActionException {
        if (Robot.rc.isMovementReady()) {
            for (Direction d : fuzzyDirs(dir)) {
                if (MovementManager.move(d))
                    return;
            }
        }
    }

    static Direction[] fuzzyDirs(Direction dir) {
        if (Robot.right) {
            return switch (dir) {
                case NORTH -> FUZZY_N_R;
                case NORTHEAST -> FUZZY_NE_R;
                case EAST -> FUZZY_E_R;
                case SOUTHEAST -> FUZZY_SE_R;
                case SOUTH -> FUZZY_S_R;
                case SOUTHWEST -> FUZZY_SW_R;
                case WEST -> FUZZY_W_R;
                case NORTHWEST -> FUZZY_NW_R;
                case CENTER -> FUZZY_C;
            };
        } else {
            return switch (dir) {
                case NORTH -> FUZZY_N_L;
                case NORTHEAST -> FUZZY_NE_L;
                case EAST -> FUZZY_E_L;
                case SOUTHEAST -> FUZZY_SE_L;
                case SOUTH -> FUZZY_S_L;
                case SOUTHWEST -> FUZZY_SW_L;
                case WEST -> FUZZY_W_L;
                case NORTHWEST -> FUZZY_NW_L;
                case CENTER -> FUZZY_C;
            };
        }
    }
}
