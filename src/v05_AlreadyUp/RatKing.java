package v05_AlreadyUp;

import battlecode.common.*;
import v05_AlreadyUp.Movement.MovementManager;
import v05_AlreadyUp.UnitModules.*;

/**
 * Rat king unit implementation.
 */
public class RatKing extends Robot {
    public enum State {
        EXPLORING
    }

    State currentState;

    // amount of rats we want alive, limits spawning
    public static int maxRatsToHave = 12;

    // EXPLORING
    private MapLocation exploreLoc;
    private MapLocation mineLocation; // Current target cheesemine
    private static final int TARGET_DISTANCE_FROM_MINE = 5; // Chebyshev distance to maintain from mine

    // COMMS
    // Store previous alive bit states to detect if other rat kings flipped their bit
    private static final int[] otherRatKingPreviousAlive = new int[GameConstants.MAX_NUMBER_OF_RAT_KINGS];


    /**
     * Constructs a new RatKing.
     *
     * @param rc The RobotController for this robot
     * @throws GameActionException if initialization fails
     */
    public RatKing(RobotController rc) throws GameActionException {
        super(rc);
        currentState = State.EXPLORING;
    }

    /**
     * Called before each turn for rat king specific logic.
     *
     * @throws GameActionException if an action fails
     */
    @Override
    void beforeTurn() throws GameActionException {
        Comms.writeRatKingLocAndFlipAlive();
        checkOtherRatKingsForDeath();
        
        // Update broken symmetries in shared array
        // Read what's already in shared array, then write any new broken symmetries we know about
        if (!Symmetry.isKnown()) {
            int localBrokenBits = Symmetry.getBrokenBits();
            if (localBrokenBits != 0) {
                int sharedBrokenBits = Comms.readBrokenSymmetries();
                int newBitsToWrite = localBrokenBits & ~sharedBrokenBits; // Only write bits not already in shared array
                
                if (newBitsToWrite != 0) {
                    boolean wroteNewBits = Comms.writeBrokenSymmetries(newBitsToWrite);
                    if (wroteNewBits) {
                        Debug.println("Rat King wrote new broken symmetries to shared array");
                        // Update lastReportedSymm to include what we just wrote, so we don't detect it as "new" again
                        Comms.lastReportedSymm |= newBitsToWrite;
                    }
                }
            }
            
            // Always try to determine symmetry after reading/updating broken bits
            // (Don't just check after writing - we might have enough info from shared array or squeaks)
            if (Symmetry.tryDetermineSymmetry()) {
                int confirmedSymm = Symmetry.getSymmetry();
                Debug.println("*** RAT KING CONFIRMED SYMMETRY: " + Symmetry.getSymmetryName(confirmedSymm) + " ***");
            }
        }
    }

    /**
     * Called after each turn for rat king specific logic.
     *
     * @throws GameActionException if an action fails
     */
    @Override
    void afterTurn() throws GameActionException {
        if (Robot.rc.isActionReady() && Robot.estimatedMaxRats < maxRatsToHave) {
            BuildManager.tryBuildRatAround();
        }

        // Use spare bytecode to gradually initialize tagged location slots
        // This prevents sync issues where 0-initialized slots look like valid data
        int spareBytecode = Clock.getBytecodesLeft() - 500;
        if (spareBytecode > 500) {
            Comms.initTaggedLocsWithSpareBytecode(spareBytecode);
        }

        // Update our location at end of turn so baby rats see fresh position data
        // (We also update at start of turn for alive bit flipping, don't wanna bytecode then people think we dead (but that might happen anyway if we bytecode, idk))
        Comms.writeRatKingLocation();
    }

    /**
     * Checks all other rat kings to see if they've died.
     * If a rat king didn't flip their alive bit, clear their slot.
     */
    private void checkOtherRatKingsForDeath() throws GameActionException {
        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            if (i == Comms.ratKingIndex) continue;

            Comms.TaggedRatKingLocation tagged = Comms.readTaggedRatKingLoc(i);
            if (tagged == null) {
                otherRatKingPreviousAlive[i] = -1;
                continue;
            }

            int currentAlive = (tagged.info() == Comms.RatKingLocInfo.ALIVE_INDICATOR) ? 1:0;
            int previousAlive = otherRatKingPreviousAlive[i];

            // If bit didn't flip (same as previous) and we've seen it before, rat king is dead
            if (previousAlive != -1 && currentAlive == previousAlive && Robot.turnCount > 0) {
                Comms.clearRatKingSlot(i);
                otherRatKingPreviousAlive[i] = -1;
            } else {
                // Bit flipped or first time seeing it, update previous state
                otherRatKingPreviousAlive[i] = currentAlive;
            }
        }
    }

    /**
     * Main turn logic for rat king.
     *
     * @throws GameActionException if an action fails
     */
    @Override
    public void turn() throws GameActionException {
        switch (decideTurnStartingState()) {
            case EXPLORING -> runExploring();
        }
    }

    /**
     * Decide whether to stay in current state, or switch to a different state.
     */
    private State decideTurnStartingState() {
        return currentState;
    }

    //region STATE METHODS

    /**
     * Exploring state: Find a cheesemine, move to Chebyshev distance 5 from it, then sit there.
     */
    public void runExploring() throws GameActionException {
        MapLocation myLoc = rc.getLocation();

        // figure out the closest cheese mine to go to
        // mapdata should have it, since it gets cheese mines from our vision, as well as if any are in the shared array
        MapLocation closestCheeseMine = MapData.getClosestCheeseMine(myLoc);
        if (closestCheeseMine != null) {
            mineLocation = closestCheeseMine;
        }

        // If we have a mine location, adjust our distance to it
        if (mineLocation != null) {
            int currentDist = Util.chebyshevDistanceTo(myLoc, mineLocation);

            if (currentDist == TARGET_DISTANCE_FROM_MINE) {
                // We're at the right distance, mob
                return;
            }

            // Calculate a position at the correct distance and move towards it
            MapLocation targetPos = calculatePositionAtDistance(mineLocation, myLoc, TARGET_DISTANCE_FROM_MINE);
            if (targetPos != null && !myLoc.equals(targetPos)) {
                MovementManager.bugnavMoveTo(targetPos, true, false);
            }
            return;
        }

        // No cheesemine found yet, explore
        if (exploreLoc == null || rc.canSenseLocation(exploreLoc)) {
            exploreLoc = chooseNewExploreTarget(myLoc);
        }
        MovementManager.bugnavMoveTo(exploreLoc, true, false);
    }

    /**
     * Calculates a position at the specified Chebyshev distance from the mine.
     * The position is chosen in the direction from the mine toward the rat king's current location.
     *
     * @param mineLoc        The location of the cheesemine
     * @param myLoc          The rat king's current location
     * @param targetDistance The target Chebyshev distance
     * @return A MapLocation at the target distance from the mine, or null if invalid
     */
    private MapLocation calculatePositionAtDistance(MapLocation mineLoc, MapLocation myLoc, int targetDistance) {
        // Calculate direction from mine to current position
        int dx = myLoc.x - mineLoc.x;
        int dy = myLoc.y - mineLoc.y;

        int targetX, targetY;

        if (dx == 0 && dy == 0) {
            // We're on the mine, pick a direction (north)
            targetX = mineLoc.x;
            targetY = mineLoc.y + targetDistance;
        } else {
            // Normalize direction: scale so max(|dx|, |dy|) = targetDistance
            int maxAbs = Math.max(Math.abs(dx), Math.abs(dy));

            if (maxAbs > 0) {
                // Calculate normalized direction preserving the ratio
                targetX = (dx * targetDistance + maxAbs / 2) / maxAbs; // Round to nearest
                targetY = (dy * targetDistance + maxAbs / 2) / maxAbs;

                // Ensure Chebyshev distance is exactly targetDistance
                int targetMaxAbs = Math.max(Math.abs(targetX), Math.abs(targetY));
                if (targetMaxAbs != targetDistance) {
                    // Adjust to exactly targetDistance
                    if (Math.abs(targetX) > Math.abs(targetY)) {
                        targetX = Integer.signum(targetX) * targetDistance;
                        targetY = 0;
                    } else if (Math.abs(targetY) > Math.abs(targetX)) {
                        targetY = Integer.signum(targetY) * targetDistance;
                        targetX = 0;
                    } else {
                        // Equal, make it diagonal
                        targetX = Integer.signum(targetX) * targetDistance;
                        targetY = Integer.signum(targetY) * targetDistance;
                    }
                }

                targetX += mineLoc.x;
                targetY += mineLoc.y;
            } else {
                // Fallback (shouldn't happen)
                targetX = mineLoc.x;
                targetY = mineLoc.y + targetDistance;
            }
        }

        MapLocation target = new MapLocation(targetX, targetY);

        // Ensure target is on the map
        if (!rc.onTheMap(target)) {
            // If target is off map, try to find a valid position at target distance
            // Try all 8 directions
            Direction[] allDirs = new Direction[]{
                Direction.NORTH, Direction.NORTHEAST, Direction.EAST, Direction.SOUTHEAST,
                Direction.SOUTH, Direction.SOUTHWEST, Direction.WEST, Direction.NORTHWEST
            };

            for (Direction dir : allDirs) {
                MapLocation candidate = mineLoc;
                for (int i = 0; i < targetDistance; i++) {
                    candidate = candidate.add(dir);
                }
                if (rc.onTheMap(candidate) && Util.chebyshevDistanceTo(mineLoc, candidate) == targetDistance) {
                    return candidate;
                }
            }
            // Fallback: clamp to map bounds
            return new MapLocation(
                Math.max(0, Math.min(Robot.W - 1, targetX)),
                Math.max(0, Math.min(Robot.H - 1, targetY))
            );
        }

        return target;
    }

    //endregion
}
