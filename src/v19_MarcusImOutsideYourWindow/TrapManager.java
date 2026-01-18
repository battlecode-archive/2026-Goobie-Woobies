package v19_MarcusImOutsideYourWindow;

import battlecode.common.*;

public class TrapManager {
    static final int MAX_ENEMY_DISTANCE = 5;
    static final Direction[] directions = {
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

    static void placeRatTrap() throws GameActionException {
        if (Robot.rc.getGlobalCheese() < 800)
            return;
        MapLocation me = Robot.rc.getLocation();
        MicroManager.MicroInfo bestMicro = null;
        for (Direction dir : directions) {
            MapLocation t = me.add(dir);
            if (!Robot.rc.canPlaceRatTrap(t))
                continue;
            MicroManager.MicroInfo m = MicroManager.microInfo[dir.ordinal()];
            if (m.minDistToEnemy > MAX_ENEMY_DISTANCE)
                continue;
            if (isTrapAdjacentToOther(t))
                continue;
            bestMicro = compare(bestMicro, m);
        }
        if (bestMicro != null)
            Robot.rc.placeRatTrap(me.add(bestMicro.dir));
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

    static private boolean isTrapAdjacentToOther(MapLocation loc) throws GameActionException {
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
}
