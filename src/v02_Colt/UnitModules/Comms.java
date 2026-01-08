package v02_Colt.UnitModules;

import battlecode.common.GameActionException;
import battlecode.common.GameConstants;
import battlecode.common.MapLocation;
import battlecode.common.UnitType;
import v02_Colt.Robot;

/**
 * Manages communication between robots using shared array.
 * Handles rat king location sharing and retrieval.
 */
public class Comms {
    /**
     * Shared Array Layout (64 slots, each 10 bits):
     * [     0-10      , ......................................................... , ]
     * ratKingIndexes     cheese mine locs?
     */

    // either 0, 2, 4, 6, or 8 (with max 5 rat kings), changes depending on order it is spawned in compared to others
    public static int ratKingIndex = 0;

    /**
     * Initializes Comms module.
     * Should be called once during robot initialization.
     *
     * @throws GameActionException if communication fails
     */
    public static void init() throws GameActionException {
        if (Robot.rc.getType() == UnitType.RAT_KING) {
            assignRatKingIndex();
        }
    }

    /**
     * Finds and assigns the first available index for this rat king in the shared array.
     *
     * @throws GameActionException if communication fails
     */
    public static void assignRatKingIndex() throws GameActionException {
        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            if (isMapLocSlotEmpty(i)) {
                ratKingIndex = i;
                writeLocation(i);
                return;
            }
        }
    }

    /**
     * Checks if a MapLocation slot in the shared array is empty.
     * MapLocations require two consecutive slots (x and y), so this checks both.
     *
     * @param index The MapLocation index to check (uses slots index*2 and index*2+1)
     * @return true if both slots are empty (0), false otherwise
     * @throws GameActionException if communication fails
     */
    private static boolean isMapLocSlotEmpty(int index) throws GameActionException {
        int xSlot = index * 2;
        int ySlot = xSlot + 1;
        return Robot.rc.readSharedArray(xSlot) == 0 && Robot.rc.readSharedArray(ySlot) == 0;
    }

    /**
     * Writes the current robot's location to the shared array at the given index. Uses index and index+1 since 1
     * maploc can't fit in 1 slot.
     *
     * @param index The index in the shared array to write to
     * @throws GameActionException if communication fails
     */
    public static void writeLocation(int index) throws GameActionException {
        MapLocation loc = Robot.rc.getLocation();
        int xSlot = index * 2;
        int ySlot = xSlot + 1;

        Robot.rc.writeSharedArray(xSlot, loc.x);
        Robot.rc.writeSharedArray(ySlot, loc.y);
    }

    /**
     * Reads a location from the shared array at the given index.
     *
     * @param index The index in the shared array to read from
     * @return The MapLocation stored at that index, or null if empty
     * @throws GameActionException if communication fails
     */
    public static MapLocation readLocation(int index) throws GameActionException {
        int xSlot = index * 2;
        int ySlot = xSlot + 1;

        int x = Robot.rc.readSharedArray(xSlot);
        int y = Robot.rc.readSharedArray(ySlot);

        if (x == 0 && y == 0) {
            return null;
        }

        return new MapLocation(x, y);
    }

    /**
     * Gets the closest rat king location from the shared array.
     *
     * @param loc The location to measure distance from
     * @return The location of the closest rat king, or null if none found
     * @throws GameActionException if communication fails
     */
    public static MapLocation getClosestKing(MapLocation loc) throws GameActionException {
        MapLocation closest = null;
        int closestDist = Integer.MAX_VALUE;

        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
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
