package v13_DefeatVoldy;

import battlecode.common.*;
import v13_DefeatVoldy.Movement.MovementManager;
import v13_DefeatVoldy.UnitModules.*;

/**
 * Rat king unit implementation.
 */
public class RatKing extends Robot {
    public enum State {
        EXPLORING
    }

    State currentState;

    // amount of rats we want alive, limits spawning
    public static int maxRatsToHave = 16;

    // EXPLORING
    private MapLocation exploreLoc;
    private MapLocation mineLocation; // Current target cheesemine
    private static final int TARGET_DISTANCE_FROM_MINE = 5; // Chebyshev distance to maintain from mine

    // COMMS
    // Store previous alive bit states to detect if other rat kings flipped their bit
    private static final int[] otherRatKingPreviousAlive = new int[GameConstants.MAX_NUMBER_OF_RAT_KINGS];
    private static int flippedAliveBitThisTurn = -1;

    // Spawn throttling: stop spawning when econ is low and cost is high, unless enemies are imminent.
    private static final int LOW_GLOBAL_CHEESE_STOP_SPAWNING = 350;
    private static final int HIGH_RAT_COST_STOP_SPAWNING = 40;
    private static final int IMMINENT_ENEMY_COUNT_TO_OVERRIDE = 1;


    // Aggressive defense spam mode: if we see multiple enemies and economy is healthy,
    // spam spawning + traps toward them.
    private static final int DEFENSE_SPAM_MIN_ENEMIES = 2;

    // -------- Economy safety --------
    // Rat Kings consume 3 cheese/round EACH. If we spend down global cheese too far,
    // the kings can start losing HP and die.
    // These constants define a "reserve" of cheese we refuse to spend unless there's a real fight.
    // NOTE: We intentionally share the same threshold with DEFENSE_SPAM_MIN_GLOBAL_CHEESE so
    // "defense spam" never triggers while we're in a starvation-risk economy.
    private static final int ECON_GLOBAL_CHEESE_MIN_RESERVE = 300;
    private static final int DEFENSE_SPAM_MIN_GLOBAL_CHEESE = ECON_GLOBAL_CHEESE_MIN_RESERVE;

    private static final int ECON_ROUNDS_OF_UPKEEP_RESERVE = 4; // reserve this many future rounds of upkeep
    private static final int ECON_UPKEEP_PER_KING_PER_ROUND = 3;

    private static final int MAX_DEFENSE_SPAM_TRAP_ATTEMPTS = 3;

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
        // Debug.println("RatKing start beforeturn: " + Clock.getBytecodeNum());

        if ((turnCount == 0) && !SymmetryManager.isSymmetryDetermined()) {
            SymmetryManager.setBase(rc.getLocation());
        }

        // Debug.println("RatKing beforeturn: " + Clock.getBytecodeNum());

        flippedAliveBitThisTurn = Comms.writeRatKingLocAndFlipAlive(-1);
        checkOtherRatKingsForDeath();

        // Debug.println("RatKing beforeturn after bitflip: " + Clock.getBytecodeNum());

        if (turnCount >= 3) {
            // Sync symmetry from global array before processing squeaks (if not already determined)
            Comms.syncSymmetryFromGlobalArray();

            // Process all squeaks (updates SymmetryManager and MapData)
            Comms.processAllSqueaks();

            // After processing squeaks, check if we need to write symmetry to shared array
            Comms.writeSymmetryToSharedArrayIfKnown();

            // Debug.println("RatKing beforeturn after process squeaks: " + Clock.getBytecodeNum());
        }
    }

    /**
     * Main turn logic for rat king.
     *
     * @throws GameActionException if an action fails
     */
    @Override
    public void turn() throws GameActionException {
        // CRITICAL: Pick up nearby cheese to avoid starvation!
        // Rat King consumes 3 cheese per round or loses 10 HP
        pickUpNearbyCheese();

        // Handle enemies attacking us
        handleCombat();

        switch (decideTurnStartingState()) {
            case EXPLORING -> runExploring();
        }
    }

    /**
     * Called after each turn for rat king specific logic.
     *
     * @throws GameActionException if an action fails
     */
    @Override
    void afterTurn() throws GameActionException {
        // Debug.println("RatKing afterturn: " + Clock.getBytecodeNum());

        RobotInfo[] nearbyEnemiesForSpawn = rc.senseNearbyRobots(-1, opponent);
        if (nearbyEnemiesForSpawn.length > 0) {
            MapLocation myLoc = rc.getLocation();
            MapLocation closest = nearbyEnemiesForSpawn[0].getLocation();
            int closestDist = Util.chebyshevDistanceTo(myLoc, closest);
            for (int i = 1; i < nearbyEnemiesForSpawn.length; i++) {
                MapLocation eLoc = nearbyEnemiesForSpawn[i].getLocation();
                int d = Util.chebyshevDistanceTo(myLoc, eLoc);
                if (d < closestDist) {
                    closestDist = d;
                    closest = eLoc;
                }
            }
            BuildManager.setPreferredRatSpawnDir(myLoc.directionTo(closest));
        } else {
            BuildManager.setPreferredRatSpawnDir(null);
        }

        int globalCheese = rc.getGlobalCheese();

        // "Defense spam" should only trigger when we actually SEE multiple enemies.
        // senseNearbyRobots already respects vision, so this is within king vision.
        // Note: this is a *mode* signal; actual spending is still gated by economyCritical below.
        boolean defenseSpam = (nearbyEnemiesForSpawn.length >= DEFENSE_SPAM_MIN_ENEMIES)
            && (globalCheese > DEFENSE_SPAM_MIN_GLOBAL_CHEESE);

        // Economy reserve gate: don't spend our last cheese on spawns/traps.
        int livingKings = Comms.livingRatKingCount();
        int upkeepReserve = livingKings * ECON_UPKEEP_PER_KING_PER_ROUND * ECON_ROUNDS_OF_UPKEEP_RESERVE;
        boolean economyCritical = globalCheese <= ECON_GLOBAL_CHEESE_MIN_RESERVE || globalCheese <= upkeepReserve;

        // When we're in a fight but cheese is not amazing, rat traps are half the cost of a baby rat.
        // Rat cost is 10 + 10*floor(ratsAlive/4), trap cost is 5.
        boolean preferTrapOverRat = defenseSpam && (globalCheese <= LOW_GLOBAL_CHEESE_STOP_SPAWNING);

        if (economyCritical && !defenseSpam) {
            Debug.addIndicatorString("|ECON_SAVE gc=" + globalCheese + " reserve=" + upkeepReserve + " kings=" + livingKings + "|");
        }

        boolean imminentEnemies = false;
        if (nearbyEnemiesForSpawn.length >= IMMINENT_ENEMY_COUNT_TO_OVERRIDE) {
            MapLocation myLoc = rc.getLocation();
            int imminentRangeSq = rc.getType().visionConeRadiusSquared;
            for (int i = 0; i < nearbyEnemiesForSpawn.length; i++) {
                if (myLoc.distanceSquaredTo(nearbyEnemiesForSpawn[i].getLocation()) <= imminentRangeSq) {
                    imminentEnemies = true;
                    break;
                }
            }
        }

        int currentRatCost = rc.getCurrentRatCost();
        boolean shouldThrottleSpawning = (globalCheese <= LOW_GLOBAL_CHEESE_STOP_SPAWNING)
            && (currentRatCost >= HIGH_RAT_COST_STOP_SPAWNING)
            && !imminentEnemies
            && !defenseSpam; // never throttle when we're actively defending

        if (defenseSpam) {
            Debug.addIndicatorString("|DEF_SPAM enemies=" + nearbyEnemiesForSpawn.length + " gc=" + globalCheese + "|");
        } else if (shouldThrottleSpawning) {
            Debug.addIndicatorString("|THROTTLE_SPAWN gc=" + globalCheese + " cost=" + currentRatCost + "|");
        }

        // If we're defending and cheese is getting low, try to spend the action on a trap first.
        // This still respects economyCritical (hard safety gate).
        if (preferTrapOverRat && !economyCritical && rc.isActionReady()) {
            MapLocation myLoc = rc.getLocation();
            // Use closest visible enemy as trap direction.
            MapLocation closest = nearbyEnemiesForSpawn[0].getLocation();
            int closestDist = Util.chebyshevDistanceTo(myLoc, closest);
            for (int i = 1; i < nearbyEnemiesForSpawn.length; i++) {
                MapLocation eLoc = nearbyEnemiesForSpawn[i].getLocation();
                int d = Util.chebyshevDistanceTo(myLoc, eLoc);
                if (d < closestDist) {
                    closestDist = d;
                    closest = eLoc;
                }
            }
            Direction toEnemy = myLoc.directionTo(closest);
            if (BuildManager.fuzzyBuild(myLoc, toEnemy, Buildable.RAT_TRAP) != null) {
                Debug.addIndicatorString("|DEF_TRAP_CHEAP " + toEnemy + "|");
            }
        }

        // In defense spam mode, we want to spend our action on spawning if possible.
        // We bypass maxRatsToHave in defenseSpam, BUT never bypass economyCritical.
        boolean canSpawnThisTurn = !economyCritical
            && !shouldThrottleSpawning
            && rc.isActionReady()
            && !preferTrapOverRat // if we just spent our action on a cheap trap, don't try to spawn
            && (defenseSpam || estimatedMaxRats < maxRatsToHave);

        if (canSpawnThisTurn) {
            if (!defenseSpam && (Robot.turnCount == 0 || Robot.turnCount == 1 || Robot.turnCount == 2)) {
                BuildManager.tryBuildCloseToSymmTarget();
            } else {
                BuildManager.tryBuildRatAround();
            }
        }

        // Trap placement is also a cheese sink, so apply the same economy gate.
        // If we already placed a "cheap" defense trap above, this will no-op since action won't be ready.
        if (defenseSpam && !economyCritical && rc.isActionReady()) {
            MapLocation myLoc = rc.getLocation();
            MapLocation closest = nearbyEnemiesForSpawn[0].getLocation();
            int closestDist = Util.chebyshevDistanceTo(myLoc, closest);
            for (int i = 1; i < nearbyEnemiesForSpawn.length; i++) {
                MapLocation eLoc = nearbyEnemiesForSpawn[i].getLocation();
                int d = Util.chebyshevDistanceTo(myLoc, eLoc);
                if (d < closestDist) {
                    closestDist = d;
                    closest = eLoc;
                }
            }

            Direction toEnemy = myLoc.directionTo(closest);
            for (int i = 0; i < MAX_DEFENSE_SPAM_TRAP_ATTEMPTS && rc.isActionReady(); i++) {
                if (BuildManager.fuzzyBuild(myLoc, toEnemy, Buildable.RAT_TRAP) != null) {
                    Debug.addIndicatorString("|DEF_TRAP " + toEnemy + "|");
                    break;
                }
                toEnemy = (i % 2 == 0) ? toEnemy.rotateLeft() : toEnemy.rotateRight();
            }
        }

        // Debug.println("RatKing afterturn after building: " + Clock.getBytecodeNum());

        if (rc.isActionReady()) {
            RobotInfo[] nearbyEnemies = rc.senseNearbyRobots(-1, opponent);
            for (RobotInfo enemy : nearbyEnemies) {
                tryBite(enemy, false);
            }
        }

        Comms.writeRatKingLocAndFlipAlive(flippedAliveBitThisTurn);

        // Use spare bytecode to gradually initialize tagged location slots
        // This prevents sync issues where 0-initialized slots look like valid data
        int spareBytecode = Clock.getBytecodesLeft() - 500;
        if (spareBytecode > 1000) {
            Comms.initTaggedLocsWithSpareBytecode(spareBytecode);
        }

        SymmetryManager.checkSym();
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

            int currentAlive = (tagged.info() == Comms.RatKingLocInfo.ALIVE_INDICATOR) ? 1 : 0;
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
     * Handle combat with nearby enemies.
     * Strategy: Hold position near cheese mine, only flee if about to die.
     * Rat King is too slow (movement CD 40) to effectively flee from baby rats (CD 10).
     */
    private void handleCombat() throws GameActionException {
        int myHealth = rc.getHealth();

        // Only flee if critically low and about to die (< 50 HP)
        // Don't flee just because enemies are nearby - position is more important
        if (myHealth < 50) {
            RobotInfo[] nearbyEnemies = rc.senseNearbyRobots(-1, opponent);

            if (nearbyEnemies.length > 0) {
                MapLocation myLoc = rc.getLocation();

                // Find closest enemy
                MapLocation closestThreat = nearbyEnemies[0].getLocation();
                int closestDist = Util.chebyshevDistanceTo(myLoc, closestThreat);

                for (int i = 1; i < nearbyEnemies.length; i++) {
                    int dist = Util.chebyshevDistanceTo(myLoc, nearbyEnemies[i].getLocation());
                    if (dist < closestDist) {
                        closestDist = dist;
                        closestThreat = nearbyEnemies[i].getLocation();
                    }
                }

                // Emergency flee
                Direction awayDir = myLoc.directionTo(closestThreat).opposite();
                MovementManager.fuzzyMove(awayDir);
            }
        }

        // Otherwise: hold position, keep spawning rats (handled in afterTurn)
        // Baby rats are faster and better at combat than the king
    }

    /**
     * Picks up all cheese within the rat king's vision.
     * Since pickUpCheese has no cooldown, we can grab everything in one turn!
     */
    private void pickUpNearbyCheese() throws GameActionException {
        MapLocation myLoc = rc.getLocation();

        // Scan all tiles in vision for cheese
        for (MapInfo info : MapData.getMapInfos()) {
            if (info.getCheeseAmount() > 0) {
                MapLocation cheeseLoc = info.getMapLocation();

                // Rat King is 3x3, so check if cheese is within pickup range
                int dx = Math.abs(cheeseLoc.x - myLoc.x);
                int dy = Math.abs(cheeseLoc.y - myLoc.y);

                // Can pick up if within reach (adjacent to our 3x3 body)
                if (dx <= 2 && dy <= 2) {
                    // Pick up ALL cheese at this location (no cooldown!)
                    while (rc.canPickUpCheese(cheeseLoc)) {
                        rc.pickUpCheese(cheeseLoc);
                    }
                }
            }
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
//
//        // figure out the closest cheese mine to go to
//        // mapdata should have it, since it gets cheese mines from our vision, as well as if any are in the shared
//        array
//        MapLocation closestCheeseMine = MapData.getClosestCheeseMine(myLoc);
//        if (closestCheeseMine != null) {
//            mineLocation = closestCheeseMine;
//        }
//
//        // If we have a mine location, adjust our distance to it
//        if (mineLocation != null) {
//            int currentDist = Util.chebyshevDistanceTo(myLoc, mineLocation);
//
//            if (currentDist == TARGET_DISTANCE_FROM_MINE) {
//                // We're at the right distance, mob
//                return;
//            }
//
//            // Calculate a position at the correct distance and move towards it
//            MapLocation targetPos = calculatePositionAtDistance(mineLocation, myLoc, TARGET_DISTANCE_FROM_MINE);
//            if (targetPos != null && !myLoc.equals(targetPos)) {
//                MovementManager.bugnavMoveTo(targetPos, true, false);
//            }
//        }

//        // No cheesemine found yet, explore
//        if (exploreLoc == null || rc.canSenseLocation(exploreLoc)) {
//            exploreLoc = chooseNewExploreTarget(myLoc);
//        }
//        MovementManager.bugnavMoveTo(exploreLoc, true, false);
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
