package v01_JohnBattlecode;

import battlecode.common.*;

abstract public class Robot {
    RobotController rc;
    int localTurn;
    boolean clockwisePriority;

    public static final Direction[] DIRECTIONS = new Direction[] {
            Direction.NORTH,
            Direction.NORTHEAST,
            Direction.EAST,
            Direction.SOUTHEAST,
            Direction.SOUTH,
            Direction.SOUTHWEST,
            Direction.WEST,
            Direction.NORTHWEST,
            Direction.CENTER
    };

    public Robot(RobotController rc) {
        this.rc = rc;
        this.localTurn = 0;
        this.clockwisePriority = true;
    }

    abstract public void turn() throws Exception;

    public void run() {
        while (true) {
            try {
                turn();
            } catch (Exception e) {
                System.out.println(e.getMessage());
                e.printStackTrace();
            } finally {
                Clock.yield();
            }
        }
    }

    public boolean tryTurn(Direction dir) throws GameActionException {
        if (rc.getDirection() == dir)
            return true;

        if (rc.canTurn()) {
            rc.turn(dir);
            return true;
        }

        return false;
    }

    public boolean tryMove(Direction dir) throws GameActionException {
        if (rc.canMove(dir)) {
            rc.move(dir);
            return true;
        }
        return false;
    }

    public Direction fuzzyMove(Direction dir) throws GameActionException {
        for (Direction d : fuzzyDirs(dir)) {
            if (tryMove(d)) {
                return d;
            }
        }
        return Direction.CENTER; // No move occurred
    }

    public Direction fuzzyMove(MapLocation loc) throws GameActionException {
        return fuzzyMove(rc.getLocation().directionTo(loc));
    }

    public Direction[] fuzzyDirs(Direction dir) {
        if (dir == Direction.CENTER) {
            return new Direction[] { Direction.CENTER };
        } else {
            // Attempted optimization to reduce bytecode usage from method calls
            // Can be optimized further by creating final arrays for each fuzzy scenario
            Direction right = dir.rotateRight();
            Direction left = dir.rotateLeft();
            Direction rightRight = right.rotateRight();
            if (clockwisePriority) {
                return new Direction[] {
                        dir,
                        right,
                        left,
                        rightRight,
                        rightRight.opposite(),
                        left.opposite(),
                        right.opposite(),
                        dir.opposite()
                };
            } else {
                return new Direction[] {
                        dir,
                        left,
                        right,
                        rightRight.opposite(),
                        rightRight,
                        right.opposite(),
                        left.opposite(),
                        dir.opposite()
                };
            }
        }
    }
}
