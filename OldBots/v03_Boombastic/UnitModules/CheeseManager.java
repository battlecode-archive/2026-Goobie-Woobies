package v03_Boombastic.UnitModules;

import battlecode.common.GameActionException;
import battlecode.common.MapInfo;
import battlecode.common.MapLocation;
import v03_Boombastic.Robot;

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
     * @return The location of the nearest cheese, or null if none found
     */
    public static MapLocation findNearestCheese() {
        MapLocation myLoc = Robot.rc.getLocation();
        MapLocation nearest = null;
        int minDist = Integer.MAX_VALUE;
        
        for (MapInfo info : MapData.getMapInfos()) {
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

    /**
     * Finds all cheese mine locations.
     * @return Array of MapLocations with cheese mines
     */
    public static MapLocation[] getAllCheeseMines() {
        int count = 0;
        for (int x = 0; x < Robot.W; x++) {
            for (int y = 0; y < Robot.H; y++) {
                if (MapData.hasCheeseMine(x, y)) {
                    count++;
                }
            }
        }
        
        if (count == 0) {
            return new MapLocation[0];
        }
        
        MapLocation[] mines = new MapLocation[count];
        int idx = 0;
        for (int x = 0; x < Robot.W; x++) {
            for (int y = 0; y < Robot.H; y++) {
                if (MapData.hasCheeseMine(x, y)) {
                    mines[idx++] = new MapLocation(x, y);
                }
            }
        }
        return mines;
    }
}

