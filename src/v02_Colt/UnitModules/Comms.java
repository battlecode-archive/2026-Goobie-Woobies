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
    static final int MAX_RAT_KINGS = GameConstants.MAX_NUMBER_OF_RAT_KINGS;
    public static int ratKingIndex = 0;


    /*
        Shared Array Layout (64 slots, each 10 bits):
index:        0
        [ratKingIndex, ..............................................................................]
     */

    /**
     * Initializes Comms module.
     * Should be called once during robot initialization.
     *
     * @throws GameActionException if communication fails
     */
    public static void init() throws GameActionException {
        if (Robot.rc.getType() == UnitType.RAT_KING) {
            getIndex();
        }
    }

    /**
     * Gets and assigns an index for this rat king in the shared array.
     *
     * @throws GameActionException if communication fails
     */
    public static void getIndex() throws GameActionException {
        for (int i = 0; i < MAX_RAT_KINGS; i++) {
            int xSlot = i * 2;
            int ySlot = xSlot + 1;
            if (Robot.rc.readSharedArray(xSlot) == 0 && Robot.rc.readSharedArray(ySlot) == 0) {
                ratKingIndex = i;
                writeLocation(i);
                break;
            }
        }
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
     * Finds the closest rat king location from the shared array.
     *
     * @param loc The location to measure distance from
     * @return The location of the closest rat king, or null if none found
     * @throws GameActionException if communication fails
     */
    public static MapLocation getClosestKing(MapLocation loc) throws GameActionException {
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
