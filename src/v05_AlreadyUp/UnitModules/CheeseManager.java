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
     * @return The location of the nearest cheese, or null if none found
     */
    public static MapLocation findNearestCheese() {
        MapLocation myLoc = Robot.rc.getLocation();
        MapLocation nearest = null;
        int minDist = Integer.MAX_VALUE;

        for (MapInfo info : MapData.getMapInfos()) {
            if (info.hasCheeseMine()) {
                MapLocation mineLoc = info.getMapLocation();
                registerCheeseMine(mineLoc); // Track discovered mines for cache
                
                // Add to pending buffer (also squeaks immediately for nearby rats)
                Comms.addTaggedLocToPendingBuffer(mineLoc, Comms.LocationType.CHEESE_MINE);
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

    // Cache for known cheese mines - avoids O(W*H) search
    private static final MapLocation[] knownMines = new MapLocation[20]; // max expected mines
    private static int knownMineCount = 0;

    /**
     * Registers a cheese mine location. Call this when a mine is discovered.
     */
    public static void registerCheeseMine(MapLocation loc) {
        // Check if already registered
        for (int i = 0; i < knownMineCount; i++) {
            if (knownMines[i].equals(loc)) return;
        }
        if (knownMineCount < knownMines.length) {
            knownMines[knownMineCount++] = loc;
        }
    }

    /**
     * Finds all known cheese mine locations.
     * @return Array of MapLocations with cheese mines (only includes discovered mines)
     */
    public static MapLocation[] getAllCheeseMines() {
        MapLocation[] result = new MapLocation[knownMineCount];
        System.arraycopy(knownMines, 0, result, 0, knownMineCount);
        return result;
    }
}

