package bot2;

import battlecode.common.*;

public class BuildManager {
    private static final boolean[] usedDirThisCycle = new boolean[8];
    static int ratsBuiltThisCycle = 0;
    static Direction lastBuiltRatDir = null;

    public static MapLocation[] fuzzyLocs(MapLocation loc, Direction dir) {
        if (dir == Direction.CENTER) {
            return new MapLocation[] {};
        } else {
            Direction[] dirs = MovementManager.getFuzzyDirs(dir);
            MapLocation[] locs = new MapLocation[dirs.length];
            for (int i = 0; i < dirs.length; i++) {
                locs[i] = loc.add(dirs[i]);
            }
            return locs;
        }

    }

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

    public static MapLocation fuzzyBuild(MapLocation myLoc, Direction dir, Robot.Buildable type)
            throws GameActionException {
        for (MapLocation loc : fuzzyLocs(myLoc, dir)) {
            if (tryBuild(loc, type)) {
                return loc;
            }
        }
        return null;
    }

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
            // Debug.addIndicatorString("rat build loc: " + potentialBuildLoc);
            return true;
        }

        return false;
    }

    public static void tryBuildRatAround() throws GameActionException {
        assert Robot.rc.getType().isRatKingType();

        MapLocation myLoc = Robot.rc.getLocation();

        // Check if we've used all directions this cycle
        boolean allUsed = true;
        for (int i = 0; i < 8; i++) {
            if (!usedDirThisCycle[i]) {
                allUsed = false;
                break;
            }
        }

        if (allUsed) {
            // Reset for new cycle
            for (int i = 0; i < 8; i++) {
                usedDirThisCycle[i] = false;
            }
            ratsBuiltThisCycle = 0;
            lastBuiltRatDir = null;
        }

        // first rat in cycle should be built facing center
        if (ratsBuiltThisCycle == 0) {
            Direction dirToCenter = myLoc.directionTo(Robot.centerLoc);
            if (buildRatWithSpawnDir(dirToCenter, myLoc))
                return;
        }

        // Try any unused direction
        for (int i = 0; i < 8; i++) {
            if (!usedDirThisCycle[i]) {
                if (buildRatWithSpawnDir(Robot.directions[i], myLoc))
                    return;
            }
        }
    }

    private static boolean buildRatWithSpawnDir(Direction dir, MapLocation myLoc) throws GameActionException {
        if (fuzzyBuild(myLoc.add(dir), dir, Robot.Buildable.BABY_RAT) != null) {
            lastBuiltRatDir = dir;
            usedDirThisCycle[dir.ordinal()] = true;
            ratsBuiltThisCycle++;
            Debug.addIndicatorString("built rat " + dir + " (built=" + ratsBuiltThisCycle + ")");
            return true;
        }
        return false;
    }
}
