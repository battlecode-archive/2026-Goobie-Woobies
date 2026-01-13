package v08_BurnoutIHardlyKnowHer.UnitModules;

import battlecode.common.GameActionException;
import battlecode.common.MapInfo;
import battlecode.common.MapLocation;
import v08_BurnoutIHardlyKnowHer.Robot;

/**
 * Manages resource-related operations like cheese collection and cheese mine interactions.
 */
public class CheeseManager {
    /**
     * Tries to grab ALL cheese at the specified location.
     * Since pickUpCheese has no cooldown, we loop until all cheese is collected!
     * @param loc The location to grab cheese from
     * @return The total amount of cheese grabbed
     */
    public static int tryGrabCheese(MapLocation loc) throws GameActionException {
        int totalGrabbed = 0;

        // WHILE LOOP! pickUpCheese has no cooldown, so grab everything!
        while (Robot.rc.canPickUpCheese(loc)) {
            Robot.rc.pickUpCheese(loc);
            totalGrabbed++;
        }

        return totalGrabbed;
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
                Comms.addMineToPendingBuffer(mineLoc);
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

    /**
     * Finds cheese with strategic prioritization:
     * 1. Cheese on enemy side of map (cheese denial)
     * 2. Cheese with higher amounts
     * 3. Cheese closer to us
     *
     * @return The location of the best strategic cheese, or null if none found
     */
    public static MapLocation findStrategicCheese() throws GameActionException {
        MapLocation myLoc = Robot.rc.getLocation();
        MapLocation best = null;
        double bestScore = -1000000;

        // Determine enemy side (opposite from center relative to our rat king)
        MapLocation ourKing = Comms.getClosestRatKing(myLoc);
        if (ourKing == null) ourKing = myLoc; // Fallback

        // Enemy side is opposite direction from center
        boolean enemyOnRightSide = Robot.centerLoc.x < ourKing.x;
        boolean enemyOnTopSide = Robot.centerLoc.y < ourKing.y;

        for (MapInfo info : MapData.getMapInfos()) {
            if (info.hasCheeseMine()) {
                MapLocation mineLoc = info.getMapLocation();
                registerCheeseMine(mineLoc);
                Comms.addMineToPendingBuffer(mineLoc);
            }

            if (info.getCheeseAmount() > 0) {
                MapLocation loc = info.getMapLocation();

                // Calculate strategic score
                double score = 0;

                // Cheese on enemy side gets big bonus (cheese denial!)
                boolean onEnemySide = (enemyOnRightSide && loc.x > Robot.centerLoc.x) ||
                                     (!enemyOnRightSide && loc.x < Robot.centerLoc.x) ||
                                     (enemyOnTopSide && loc.y > Robot.centerLoc.y) ||
                                     (!enemyOnTopSide && loc.y < Robot.centerLoc.y);
                if (onEnemySide) {
                    score += 500; // Big bonus for denying opponent cheese
                }

                // Cheese amount matters
                score += info.getCheeseAmount() * 10;

                // Distance penalty
                int dist = myLoc.distanceSquaredTo(loc);
                score -= dist;

                if (score > bestScore) {
                    bestScore = score;
                    best = loc;
                }
            }
        }
        return best;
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

