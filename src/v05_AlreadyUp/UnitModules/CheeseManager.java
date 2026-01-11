package v05_AlreadyUp.UnitModules;

import battlecode.common.*;
import v05_AlreadyUp.Debug;
import v05_AlreadyUp.Fast.FastIterableLocSet;
import v05_AlreadyUp.Robot;

/**
 * Manages resource-related operations like cheese collection and cheese mine interactions.
 */
public class CheeseManager {
    /**
     * Tries to grab cheese at the specified location.
     * @param loc The location to grab cheese from
     * @return true if cheese was grabbed successfully
     */
    public static boolean tryGrabCheese(MapLocation loc) throws GameActionException {
        if (Robot.rc.canPickUpCheese(loc)) {
            Robot.rc.pickUpCheese(loc);
            return true;
        }
        return false;
    }

    /**
     * Finds the nearest cheese mine within vision range.
     * @return The location of the nearest cheese mine, or null if none found
     */
    public static MapLocation findNearestCheeseMine() {
        MapLocation myLoc = Robot.rc.getLocation();
        MapLocation nearest = null;
        int minDist = Integer.MAX_VALUE;

        for (MapInfo info : MapData.getMapInfos()) {
            if (info.hasCheeseMine()) {
                MapLocation loc = info.getMapLocation();
                int dist = myLoc.distanceSquaredTo(loc);
                if (dist < minDist) {
                    minDist = dist;
                    nearest = loc;
                }
            }
        }
        return nearest;
    }

    /**
     * Finds the nearest cheese within vision range.
     * Also handles mine discovery: buffers for rat king reporting and squeaks to nearby units.
     * Only buffers NEW mines (not already in MapData) to save bytecode.
     * @return The location of the nearest cheese, or null if none found
     */
    public static MapLocation findNearestCheese() {
        MapLocation myLoc = Robot.rc.getLocation();
        MapLocation nearest = null;
        int minDist = Integer.MAX_VALUE;

        for (MapInfo info : MapData.getMapInfos()) {
            if (info.hasCheeseMine()) {
                MapLocation mineLoc = info.getMapLocation();
                if (!MapData.hasCheeseMine(mineLoc)) {
                    Comms.addMineToPendingBuffer(mineLoc);
                    MapData.addCheeseMine(mineLoc);
                }
            }
            if (info.getCheeseAmount() > 0) {
                MapLocation loc = info.getMapLocation();
                int dist = myLoc.distanceSquaredTo(loc);
                if (dist < minDist) {
                    minDist = dist;
                    nearest = loc;
                }
            }
        }
        return nearest;
    }
}

