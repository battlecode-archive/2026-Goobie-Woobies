package v31_GoopeyDaMenace;

import battlecode.common.*;

public class TrapManager {
    static final int MAX_ENEMY_DISTANCE = 5;
    static final Direction[] directions = {
            Direction.CENTER,
            Direction.NORTH,
            Direction.NORTHEAST,
            Direction.EAST,
            Direction.SOUTHEAST,
            Direction.SOUTH,
            Direction.SOUTHWEST,
            Direction.WEST,
            Direction.NORTHWEST
    };

    public static boolean fuzzyPlaceRatTrap(MapLocation loc) throws GameActionException {
        MapLocation tryLoc;
        for (Direction dir : directions) {
            tryLoc = loc.add(dir);
            if (Robot.rc.canPlaceRatTrap(tryLoc)) {
                Robot.rc.placeRatTrap(tryLoc);
                return true;
            }
        }
        return false;
    }

    static MicroManager.MicroInfo compare(MicroManager.MicroInfo A, MicroManager.MicroInfo B) {
        if (A == null)
            return B;
        if (B == null)
            return A;
        if (A.minDistToEnemy < B.minDistToEnemy)
            return A;
        if (B.minDistToEnemy < A.minDistToEnemy)
            return B;
        return A;
    }

    private static boolean isTrapAdjacentToOther(MapLocation loc) throws GameActionException {
        for (Direction d : Robot.DIRECTIONS) {
            MapLocation adj = loc.add(d);
            if (!Robot.rc.onTheMap(adj))
                continue;

            if (!Robot.rc.canSenseLocation(adj))
                continue;

            MapInfo info = Robot.rc.senseMapInfo(adj);
            if (info.getTrap() == TrapType.NONE)
                continue;

            return true;
        }

        return false;
    }

    public static boolean fuzzyPlaceCatTrap(MapLocation loc) throws GameActionException {
        if (!Robot.rc.isCooperation())
            return false;

        MapLocation tryLoc;
        for (Direction dir : directions) {
            tryLoc = loc.add(dir);
            if (Robot.rc.canPlaceCatTrap(tryLoc)) {
                Robot.rc.placeCatTrap(tryLoc);
                return true;
            }
        }
        return false;
    }
}
