package v01_JohnBattlecode;

import battlecode.common.GameActionException;
import battlecode.common.GameConstants;
import battlecode.common.MapLocation;
import battlecode.common.RobotController;
import battlecode.common.UnitType;

public class CommsKing {

    static int ratKingIndex = 0;
    static RobotController rc;

    static final int MAX_RAT_KINGS = GameConstants.MAX_NUMBER_OF_RAT_KINGS;

    public CommsKing() throws GameActionException {
        rc = Robot.rc;
        if (rc.getType() == UnitType.RAT_KING) {
            getIndex();
        }
    }

    void getIndex() throws GameActionException {
        for (int i = 0; i < MAX_RAT_KINGS; i++) {
            int xSlot = i * 2;
            int ySlot = xSlot + 1;
            if (rc.readSharedArray(xSlot) == 0 && rc.readSharedArray(ySlot) == 0) {
                ratKingIndex = i;
                writeLocation(i);
                break;
            }
        }
    }

    void writeLocation(int index) throws GameActionException {
        MapLocation loc = rc.getLocation();
        int xSlot = index * 2;
        int ySlot = xSlot + 1;

        rc.writeSharedArray(xSlot, loc.x);
        rc.writeSharedArray(ySlot, loc.y);
    }

    MapLocation readLocation(int index) throws GameActionException {
        int xSlot = index * 2;
        int ySlot = xSlot + 1;

        int x = rc.readSharedArray(xSlot);
        int y = rc.readSharedArray(ySlot);

        if (x == 0 && y == 0) {
            return null;
        }

        return new MapLocation(x, y);
    }

    MapLocation getClosestKing(MapLocation loc) throws GameActionException {
        MapLocation closest = null;
        int closestDist = Integer.MAX_VALUE;

        for (int i = 0; i < MAX_RAT_KINGS; i++) {
            MapLocation rloc = readLocation(i);
            if (rloc == null)
                continue;

            int dist = loc.distanceSquaredTo(rloc);
            if (dist < closestDist) {
                closest = rloc;
                closestDist = dist;
            }
        }

        return closest;
    }
}
