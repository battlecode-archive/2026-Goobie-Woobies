package bot2;

import battlecode.common.*;

public class RatKingManager {
    static RobotController rc;
    static int ratKingIndex = 0;

    RatKingManager() {
        rc = Robot.rc;
    }

    void getMyIndex() throws GameActionException {
        while (rc.readSharedArray(ratKingIndex) != 0) {
            ++ratKingIndex;
        }
        writeLocation();
    }

    void writeLocation() throws GameActionException {
        MapLocation loc = rc.getLocation();
        int code = Util.locationToInt3x3(loc);
        rc.writeSharedArray(ratKingIndex, code);
    }

    MapLocation readLocation(int index) throws GameActionException {
        int code = rc.readSharedArray(index);
        if (code == 0)
            return null;
        MapLocation loc = Util.intToLocation3x3(code);
        return loc;
    }

    MapLocation[] getKingArray() throws GameActionException {
        MapLocation[] locs = new MapLocation[GameConstants.MAX_NUMBER_OF_RAT_KINGS];
        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            MapLocation loc = readLocation(i);
            if (loc == null)
                continue;

            locs[i] = loc;
        }
        return locs;
    }

    MapLocation getClosestRatKing(MapLocation from) throws GameActionException {
        MapLocation closest = null;
        int closestDist = Constants.INF;

        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            MapLocation loc = readLocation(i);
            if (loc == null)
                continue;

            int dist = from.distanceSquaredTo(loc);
            if (dist < closestDist) {
                closest = loc;
                closestDist = dist;
            }
        }

        return closest;
    }

    MapLocation getClosestVisibleRatKing(MapLocation from) throws GameActionException {
        MapLocation closest = null;
        int closestDist = Constants.INF;

        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            MapLocation loc = readLocation(i);
            if (loc == null)
                continue;

            int dist = from.distanceSquaredTo(loc);
            if (dist > GameConstants.BUILD_DISTANCE_SQUARED)
                continue;

            if (dist < closestDist) {
                closest = loc;
                closestDist = dist;
            }
        }

        return closest;
    }

    void writeSym(int msg) throws GameActionException {
        int sym = msg >>> Constants.SYM_SHIFT;
        Robot.rc.writeSharedArray(Constants.SYM_ARRAY_INDEX, sym);
    }

}
