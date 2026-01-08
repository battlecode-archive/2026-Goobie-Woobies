package v02_Colt.UnitModules;

import battlecode.common.*;
import v02_Colt.Debug;
import v02_Colt.Movement.MovementManager;
import v02_Colt.Robot;

import java.util.ArrayList;
import java.util.Arrays;

/**
 * Manages all building-related operations including traps and units.
 */
public class BuildManager {
    static ArrayList<Direction> unusedRatBuildDirs = new ArrayList<>(Arrays.asList(Robot.DIRECTIONS));
    static int ratsBuiltThisCycle = 0;
    static Direction lastBuiltRatDir = null;

    /**
     * Gets an array of locations to try for fuzzy building/actions.
     * Order depends on unit type and clockwisePriority.
     *
     * @param loc The base location
     * @param dir The preferred direction
     * @return Array of locations to try in order
     */
    public static MapLocation[] fuzzyLocs(MapLocation loc, Direction dir) {
//        UnitType type = Robot.rc.getType();
//        if (type == UnitType.BABY_RAT) {
//            if (dir == Direction.CENTER) {
//                return new MapLocation[]{};
//            } else {
//                Direction[] dirs = MovementManager.fuzzyDirs(dir);
//                MapLocation[] locs = new MapLocation[dirs.length];
//                for (int i = 0; i < dirs.length; i++) {
//                    locs[i] = loc.add(dirs[i]);
//                }
//                return locs;
//            }
//        } else {
//            // TODO implement fuzzyBuild for rat kings
//            return new MapLocation[]{};
//        }

        if (dir == Direction.CENTER) {
            return new MapLocation[]{};
        } else {
            Direction[] dirs = MovementManager.getFuzzyDirs(dir);
            MapLocation[] locs = new MapLocation[dirs.length];
            for (int i = 0; i < dirs.length; i++) {
                locs[i] = loc.add(dirs[i]);
            }
            return locs;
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
    public static MapLocation fuzzyBuild(MapLocation myLoc, Direction dir, Robot.Buildable type) throws GameActionException {
        for (MapLocation loc : fuzzyLocs(myLoc, dir)) {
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
        assert Robot.rc.getType().isRatKingType();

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

    /**
     * Try to spawn rats uniformly around myself (rat king) from unusedRatBuildDirs. Spawns in every dir before
     * repeating.
     */
    public static void tryBuildRatAround() throws GameActionException {
        assert Robot.rc.getType().isRatKingType();

        MapLocation myLoc = Robot.rc.getLocation();

        if (unusedRatBuildDirs.isEmpty()) {
            // refresh unused spawn dirs
            unusedRatBuildDirs = new ArrayList<>(Arrays.asList(Robot.DIRECTIONS));
            ratsBuiltThisCycle = 0;
            lastBuiltRatDir = null;
        }

        // first rat in cycle should be built facing center
        if (ratsBuiltThisCycle == 0) {
            Direction dirToCenter = myLoc.directionTo(Robot.centerLoc);
            if (buildRatWithSpawnDir(dirToCenter, myLoc)) return;

            // couldn't build anywhere towards center, just try any build dir then
            for (Direction dir : new ArrayList<>(unusedRatBuildDirs)) {
                if (buildRatWithSpawnDir(dir, myLoc)) return;
            }
        } else {
            // after building first rat (and hopefully consuming center dir), build in any random unused spawn dir
            for (Direction dir : new ArrayList<>(unusedRatBuildDirs)) {
                if (buildRatWithSpawnDir(dir, myLoc)) return;
            }
        }
    }

    private static boolean buildRatWithSpawnDir(Direction dir, MapLocation myLoc) throws GameActionException {
        if (fuzzyBuild(myLoc.add(dir), dir, Robot.Buildable.BABY_RAT) != null) {
            lastBuiltRatDir = dir;
            unusedRatBuildDirs.remove(dir);
            ratsBuiltThisCycle++;
            Debug.addIndicatorString("built rat " + dir + " (built=" + ratsBuiltThisCycle + ")");
            return true;
        }
        return false;
    }
}

