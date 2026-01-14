package v12_LeBonBon.Movement;

import battlecode.common.Direction;
import battlecode.common.GameActionException;
import battlecode.common.MapLocation;
import v12_LeBonBon.BabyRat;
import v12_LeBonBon.Debug;
import v12_LeBonBon.Robot;
import v12_LeBonBon.UnitModules.MapData;

/**
 * Central interface for all movement algorithms.
 * Provides bugnavMoveTo, fuzzyMove, and fuzzyMoveTo.
 */
public class MovementManager {
    static BugNav bugNav;
    static boolean clockwisePriority = true;

    // tracking turning while moving to see more map
    static boolean lastTurnWasLeft = false;

    /**
     * Initializes MovementManager.
     * Should be called once during robot initialization.
     */
    public static void init(boolean clockwisePriority) {
        MovementManager.clockwisePriority = clockwisePriority;
        bugNav = new BugNav();
    }

    /**
     * Moves to a target location using BugNav pathfinding.
     *
     * @param target          The target location
     * @param allowTurning    If true, allows turning to face direction before moving
     * @param allowRemoveDirt If true, allows removing dirt in the way
     */
    public static void bugnavMoveTo(MapLocation target, boolean allowTurning, boolean allowRemoveDirt) throws GameActionException {
        bugNav.moveTo(target, allowTurning, allowRemoveDirt);

        // try to rotate to see more map if we have turn cooldown
        if (Robot.rc.getType().isBabyRatType() && BabyRat.currentState != BabyRat.State.COMBAT_RAT && Robot.rc.isTurningReady()) {
            Direction facingDir = Robot.rc.getDirection();
            if (lastTurnWasLeft) {
                Robot.rc.turn(facingDir.rotateLeft().rotateLeft());
            } else {
                Robot.rc.turn(facingDir.rotateRight().rotateRight());
            }
            Debug.addIndicatorString(" TURN ");

            lastTurnWasLeft = !lastTurnWasLeft;
        }
    }

    /**
     * Fuzzy movement in a direction - tries the direction, then rotations.
     * Order of rotations depends on clockwisePriority.
     *
     * @param dir The preferred direction to move
     * @return The direction actually moved, or Direction.CENTER if no move occurred
     */
    public static Direction fuzzyMove(Direction dir) throws GameActionException {
        if (dir == null || dir == Direction.CENTER) {
            return Direction.CENTER;
        }

        Direction[] dirsToTry = getFuzzyDirs(dir);
        for (Direction d : dirsToTry) {
            if (Robot.rc.canMove(d)) {
                Robot.rc.move(d);
                return d;
            }
        }
        return Direction.CENTER;
    }

    /**
     * Fuzzy movement towards a location.
     *
     * @param target The target location to move towards
     * @return The direction actually moved, or Direction.CENTER if no move occurred
     */
    public static Direction fuzzyMove(MapLocation target) throws GameActionException {
        Direction dir = Robot.rc.getLocation().directionTo(target);
        return fuzzyMove(dir);
    }

    /**
     * Returns directions in fuzzy pattern, based on clockwisePriority.
     */
    public static Direction[] getFuzzyDirs(Direction dir) {
        if (dir == null || dir == Direction.CENTER) {
            return new Direction[]{};
        }

        Direction right = dir.rotateRight();
        Direction left = dir.rotateLeft();
        Direction rightRight = right.rotateRight();
        Direction leftLeft = left.rotateLeft();

        if (clockwisePriority) {
            return new Direction[]{
                dir,
                right,
                left,
                rightRight,
                leftLeft,
                rightRight.rotateRight(),
                leftLeft.rotateLeft(),
                dir.opposite()
            };
        } else {
            return new Direction[]{
                dir,
                left,
                right,
                leftLeft,
                rightRight,
                leftLeft.rotateLeft(),
                rightRight.rotateRight(),
                dir.opposite()
            };
        }
    }
}
