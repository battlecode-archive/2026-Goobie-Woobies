package v02_Colt.UnitModules;

import battlecode.common.Direction;
import battlecode.common.GameActionException;
import battlecode.common.MapLocation;
import battlecode.common.UnitType;
import v02_Colt.Movement.MovementManager;
import v02_Colt.Robot;

/**
 * Manages all building-related operations including traps and units.
 */
public class BuildManager {
    /**
     * Gets an array of locations to try for fuzzy building/actions.
     * Order depends on unit type and clockwisePriority.
     *
     * @param loc The base location
     * @param dir The preferred direction
     * @return Array of locations to try in order
     */
    public static MapLocation[] fuzzyLocs(MapLocation loc, Direction dir) {
        UnitType type = Robot.rc.getType();
        if (type == UnitType.BABY_RAT) {
            if (dir == Direction.CENTER) {
                return new MapLocation[]{};
            } else {
                Direction[] dirs = MovementManager.fuzzyDirs(dir);
                MapLocation[] locs = new MapLocation[dirs.length];
                for (int i = 0; i < dirs.length; i++) {
                    locs[i] = loc.add(dirs[i]);
                }
                return locs;
            }
        } else {
            // TODO implement fuzzyBuild for rat kings
            return new MapLocation[]{};
        }
    }

    /**
     * Tries to build something at the specified location.
     *
     * @param loc  The location to build at
     * @param type The type of thing to build
     * @return true if build was successful
     */
    public static boolean tryBuild(MapLocation loc, Robot.Buildable type) throws GameActionException {
        switch (type) {
            case BABY_RAT -> {
                if (Robot.rc.canBuildRat(loc)) {
                    Robot.rc.buildRat(loc);
                    return true;
                }
                return false;
            }
            case RAT_TRAP -> {
                if (Robot.rc.canPlaceRatTrap(loc)) {
                    Robot.rc.placeRatTrap(loc);
                    return true;
                }
                return false;
            }
            case CAT_TRAP -> {
                if (Robot.rc.canPlaceCatTrap(loc)) {
                    Robot.rc.placeCatTrap(loc);
                    return true;
                }
                return false;
            }
            default -> {
                return false;
            }
        }
    }

    /**
     * Tries to build something using fuzzy navigation.
     *
     * @param dir  The preferred direction to build
     * @param type The type of thing to build
     * @return The location where building occurred, or null if failed
     */
    public static MapLocation fuzzyBuild(Direction dir, Robot.Buildable type) throws GameActionException {
        for (MapLocation loc : fuzzyLocs(Robot.rc.getLocation(), dir)) {
            if (tryBuild(loc, type)) {
                return loc;
            }
        }
        return null;
    }
}

