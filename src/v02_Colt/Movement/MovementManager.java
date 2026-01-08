package v02_Colt.Movement;

import battlecode.common.*;
import v02_Colt.Constants;
import v02_Colt.Robot;
import v02_Colt.UnitModules.MapData;
import v02_Colt.UnitModules.Util;

/**
 * Central interface for all movement algorithms.
 * All movements from basic to bugnav should be called through here.
 */
public class MovementManager {
    static final int PASSABLE = 0;
    static final int IMPASSABLE = 1;
    static final int DIRTY = 2;

    static int[] movementTypes;
    static BugNav bugNav;
    static boolean clockwisePriority = true;

    /**
     * Initializes MovementManager with the given clockwise priority.
     * Should be called once during robot initialization.
     */
    public static void init(boolean clockwisePriority) {
        MovementManager.clockwisePriority = clockwisePriority;
        bugNav = new BugNav();
    }

    /**
     * Updates the movement types for all directions based on current map state.
     * Should be called at the start of each turn.
     * Sets PASSABLE, DIRTY, or IMPASSABLE for each adjacent direction.
     */
    static public void update() throws GameActionException {
        movementTypes = new int[9];
        MapLocation myLoc = Robot.rc.getLocation();
        for (Direction dir : Direction.allDirections()) {
            if (Robot.rc.canMove(dir)) {
                MapLocation targetLoc = myLoc.add(dir);
                if (MapData.isDirt(targetLoc)) {
                    movementTypes[dir.ordinal()] = DIRTY;
                } else {
                    movementTypes[dir.ordinal()] = PASSABLE;
                }
            } else {
                movementTypes[dir.ordinal()] = IMPASSABLE;
            }
        }
        movementTypes[Direction.CENTER.ordinal()] = PASSABLE;
    }

    /**
     * Gets the movement cost for a direction.
     *
     * @param dir The direction to check
     * @return MOVE_COST_NORMAL for normal passable, MOVE_COST_DIRT for passable with dirt, Integer.MAX_VALUE for impassable
     */
    static int getMoveCost(Direction dir) {
        int type = movementTypes[dir.ordinal()];
        if (type == PASSABLE) {
            return Constants.MOVE_COST_NORMAL;
        } else if (type == DIRTY) {
            return Constants.MOVE_COST_DIRT;
        } else {
            return Integer.MAX_VALUE;
        }
    }

    /**
     * Checks if a direction is passable (including dirty tiles).
     *
     * @param dir The direction to check
     * @return true if passable (PASSABLE or DIRTY), false otherwise
     */
    static public boolean canMove(Direction dir) {
        int type = movementTypes[dir.ordinal()];
        return type == PASSABLE || type == DIRTY;
    }

    /**
     * Checks if a direction has dirt.
     *
     * @param dir The direction to check
     * @return true if the direction is DIRTY, false otherwise
     */
    static public boolean isDirty(Direction dir) {
        return movementTypes[dir.ordinal()] == DIRTY;
    }

    /**
     * Moves in the specified direction if possible.
     *
     * @param dir          The direction to move
     * @param allowTurning If true, turns to face the direction before moving (reduces movement penalty)
     */
    static public void move(Direction dir, boolean allowTurning) throws GameActionException {
        if (dir == Direction.CENTER)
            return;

        MapLocation targetLoc = Robot.rc.getLocation().add(dir);

        // Remove dirt from target location if present
        if (isDirty(dir)) {
            if (Robot.rc.canRemoveDirt(targetLoc)) {
                Robot.rc.removeDirt(targetLoc);
                MapData.clearDirt(targetLoc);
            }
        }

        Util.tryTurnToFace(dir, allowTurning);

        if (Robot.rc.canMove(dir)) {
            Robot.rc.move(dir);
        }
    }

    /**
     * Moves in the specified direction if possible.
     * Defaults to allowing turning.
     *
     * @param dir The direction to move
     */
    static public void move(Direction dir) throws GameActionException {
        move(dir, true);
    }

    /**
     * Tries to move in the specified direction.
     *
     * @param dir          The direction to move
     * @param allowTurning If true, turns to face the direction before moving (reduces movement penalty)
     * @return true if movement was successful, false otherwise
     */
    public static boolean tryMove(Direction dir, boolean allowTurning) throws GameActionException {
        Util.tryTurnToFace(dir, allowTurning);

        if (Robot.rc.canMove(dir)) {
            Robot.rc.move(dir);
            return true;
        }
        return false;
    }

    /**
     * Tries to move in the specified direction.
     * Defaults to allowing turning.
     *
     * @param dir The direction to move
     * @return true if movement was successful, false otherwise
     */
    public static boolean tryMove(Direction dir) throws GameActionException {
        return tryMove(dir, true);
    }

    /**
     * Moves to a target location using BugNav pathfinding.
     *
     * @param target       The target location
     * @param allowTurning If true, turns to face movement direction before moving (reduces movement penalty)
     */
    public static void bugnavMoveTo(MapLocation target, boolean allowTurning) throws GameActionException {
        bugNav.moveTo(target, allowTurning);
    }

    /**
     * Moves to a target location using BugNav pathfinding.
     * Defaults to allowing turning.
     *
     * @param target The target location
     */
    public static void bugnavMoveTo(MapLocation target) throws GameActionException {
        bugnavMoveTo(target, true);
    }

    /**
     * Moves to a target using fuzzy navigation (no pathfinding).
     * Tries direct direction, then right, then left.
     *
     * @param target       The target location
     * @param allowTurning If true, turns to face movement direction before moving (reduces movement penalty)
     */
    public static void fuzzyMoveTo(MapLocation target, boolean allowTurning) throws GameActionException {
        Direction dir = Robot.rc.getLocation().directionTo(target);
        if (tryMove(dir, allowTurning)) {
            return;
        }
        dir = dir.rotateRight();
        if (tryMove(dir, allowTurning)) {
            return;
        }
        dir = dir.rotateLeft();
        tryMove(dir, allowTurning);
    }

    /**
     * Moves to a target using fuzzy navigation (no pathfinding).
     * Defaults to allowing turning.
     *
     * @param target The target location
     */
    public static void fuzzyMoveTo(MapLocation target) throws GameActionException {
        fuzzyMoveTo(target, true);
    }

    /**
     * Moves using fuzzy navigation in the specified direction.
     * Tries directions in order based on clockwisePriority.
     *
     * @param dir          The preferred direction
     * @param allowTurning If true, turns to face movement direction before moving (reduces movement penalty)
     * @return The direction actually moved, or Direction.CENTER if no move occurred
     */
    public static Direction fuzzyMove(Direction dir, boolean allowTurning) throws GameActionException {
        for (Direction d : fuzzyDirs(dir)) {
            if (tryMove(d, allowTurning)) {
                return d;
            }
        }
        return Direction.CENTER;
    }

    /**
     * Moves using fuzzy navigation in the specified direction.
     * Defaults to allowing turning.
     *
     * @param dir The preferred direction
     * @return The direction actually moved, or Direction.CENTER if no move occurred
     */
    public static Direction fuzzyMove(Direction dir) throws GameActionException {
        return fuzzyMove(dir, true);
    }

    /**
     * Moves using fuzzy navigation towards a location.
     *
     * @param loc          The target location
     * @param allowTurning If true, turns to face movement direction before moving (reduces movement penalty)
     * @return The direction actually moved, or Direction.CENTER if no move occurred
     */
    public static Direction fuzzyMove(MapLocation loc, boolean allowTurning) throws GameActionException {
        return fuzzyMove(Robot.rc.getLocation().directionTo(loc), allowTurning);
    }

    /**
     * Moves using fuzzy navigation towards a location.
     * Defaults to allowing turning.
     *
     * @param loc The target location
     * @return The direction actually moved, or Direction.CENTER if no move occurred
     */
    public static Direction fuzzyMove(MapLocation loc) throws GameActionException {
        return fuzzyMove(loc, true);
    }

    /**
     * Returns an array of directions to try in order for fuzzy movement.
     * Order depends on clockwisePriority setting.
     *
     * @param dir The preferred direction
     * @return Array of directions to try in order
     */
    public static Direction[] fuzzyDirs(Direction dir) {
        if (dir == Direction.CENTER) {
            return new Direction[]{Direction.CENTER};
        } else {
            Direction right = dir.rotateRight();
            Direction left = dir.rotateLeft();
            Direction rightRight = right.rotateRight();
            if (clockwisePriority) {
                return new Direction[]{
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
                return new Direction[]{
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

    /**
     * Returns a random direction.
     *
     * @return A random direction
     */
    public static Direction randomMove() throws GameActionException {
        Direction[] dirs = Robot.DIRECTIONS;
        return dirs[Robot.RNG.nextInt(dirs.length)];
    }

    /**
     * Moves away from a location.
     *
     * @param loc          The location to move away from
     * @param allowTurning If true, turns to face movement direction before moving (reduces movement penalty)
     */
    public static void moveAwayFromLoc(MapLocation loc, boolean allowTurning) throws GameActionException {
        Direction dir = Robot.rc.getLocation().directionTo(loc).opposite();
        move(dir, allowTurning);
    }

    /**
     * Moves away from a location.
     * Defaults to allowing turning.
     *
     * @param loc The location to move away from
     */
    public static void moveAwayFromLoc(MapLocation loc) throws GameActionException {
        moveAwayFromLoc(loc, true);
    }

    /**
     * Moves in a circle around a location.
     *
     * @param loc          The location to circle around
     * @param allowTurning If true, turns to face movement direction before moving (reduces movement penalty)
     */
    public static void moveInCircleAroundLoc(MapLocation loc, boolean allowTurning) throws GameActionException {
        MapLocation myLoc = Robot.rc.getLocation();
        int distToBuildLoc = myLoc.distanceSquaredTo(loc);

        if (distToBuildLoc == 0) {
            MapLocation topLeft = loc.add(Direction.NORTHWEST);
            bugnavMoveTo(topLeft, allowTurning);
        } else if (distToBuildLoc == 1) {
            Direction dirToCirclingLoc = myLoc.directionTo(loc);
            move(dirToCirclingLoc.rotateRight().rotateRight(), allowTurning);
        } else if (distToBuildLoc == 2) {
            Direction dirToCirclingLoc = myLoc.directionTo(loc);
            MapLocation checkLoc1 = loc.add(dirToCirclingLoc.rotateRight());
            MapLocation checkLoc2 = loc.add(dirToCirclingLoc.rotateRight().rotateRight());
            boolean robotCloseAhead = false;

            for (RobotInfo bot : MapData.getAllBots()) {
                MapLocation botLoc = bot.getLocation();
                if (botLoc.equals(checkLoc1) || botLoc.equals(checkLoc2)) {
                    robotCloseAhead = true;
                    break;
                }
            }
            if (robotCloseAhead) {
                return;
            }
            move(dirToCirclingLoc.rotateRight(), allowTurning);
        } else {
            bugnavMoveTo(loc, allowTurning);
        }
    }

    /**
     * Moves in a circle around a location.
     * Defaults to allowing turning.
     *
     * @param loc The location to circle around
     */
    public static void moveInCircleAroundLoc(MapLocation loc) throws GameActionException {
        moveInCircleAroundLoc(loc, true);
    }
}
