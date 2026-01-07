package v02_Colt.UnitModules;

import battlecode.common.Direction;
import battlecode.common.GameActionException;
import battlecode.common.MapLocation;
import battlecode.common.UnitType;
import v02_Colt.Debug;
import v02_Colt.Movement.MovementManager;
import v02_Colt.Robot;

/**
 * Manages all building-related operations including traps and units.
 */
public class BuildManager {

    // amount of rats we want alive, limits spawning
    // prob just change in increments of 4 due to calc of estimating rat count
    public static int maxRatsToHave = 12;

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

    /**
     * Attempts to build a baby rat towards the center of the map.
     * Only builds if the current rat count is below the threshold.
     *
     * @return true if a rat was built, false otherwise
     * @throws GameActionException if building fails
     */
    public static boolean tryBuildRatTowardsCenter() throws GameActionException {
        // Check if we have too many rats already
        if (Robot.estimatedMaxRats >= maxRatsToHave) {
            return false;
        }

        if (!Robot.rc.isActionReady()) {
            return false;
        }

        MapLocation myLoc = Robot.rc.getLocation();
        Direction toCenter = myLoc.directionTo(Robot.centerLoc);
        MapLocation potentialBuildLoc = myLoc.add(toCenter).add(toCenter);

        if (Robot.rc.canBuildRat(potentialBuildLoc)) {
            Robot.rc.buildRat(potentialBuildLoc);
            Debug.addIndicatorString("rat build loc: " + potentialBuildLoc);
            return true;
        }

        return false;
    }
}

