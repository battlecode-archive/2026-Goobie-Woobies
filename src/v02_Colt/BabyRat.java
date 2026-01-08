package v02_Colt;

import battlecode.common.*;
import v02_Colt.Movement.MovementManager;
import v02_Colt.UnitModules.CheeseManager;
import v02_Colt.UnitModules.Comms;
import v02_Colt.UnitModules.MapData;
import v02_Colt.UnitModules.Util;

import java.util.Random;

/**
 * Baby rat unit implementation.
 */
public class BabyRat extends Robot {
    public enum State {
        EXPLORING,
        CHEESING,
        COMBAT,
        RETURNING,
        RUSHING
    }

    State currentState;
    public Integer spawnerRatKingIndex = null; // Index in shared array of the rat king that spawned us

    // CHEESING
    private boolean rotatingForCheese = false;
    private int rotationsForCheese = 0;
    private MapLocation currentCheeseTarget = null;

    // EXPLORING
    private MapLocation exploreTarget;
    private final boolean useDenseExploration = true; // Toggle between sparse and dense exploration

    /**
     * Constructs a new BabyRat.
     *
     * @param rc The RobotController for this robot
     * @throws GameActionException if initialization fails
     */
    public BabyRat(RobotController rc) throws GameActionException {
        super(rc);

        currentState = State.EXPLORING;
    }

    /**
     * Called before each turn for baby rat specific logic.
     *
     * @throws GameActionException if an action fails
     */
    @Override
    void beforeTurn() throws GameActionException {
        // On first turn, identify which rat king spawned us
        if (Robot.turnCount == 0 || Robot.turnCount == 1) {
            identifySpawnerRatKing();
        }
    }

    /**
     * Identifies which rat king spawned this baby rat by checking which rat king
     * is within build distance of our spawn location.
     */
    private void identifySpawnerRatKing() throws GameActionException {
        MapLocation myLoc = Robot.rc.getLocation();

        // Check all rat king locations in shared array
        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            MapLocation kingLoc = v02_Colt.UnitModules.Comms.readLocation(i);
            if (kingLoc != null) {
                int distSq = myLoc.distanceSquaredTo(kingLoc);
                // If within build distance, this our guy
                if (distSq <= 8) {
                    spawnerRatKingIndex = i;
                    Debug.addIndicatorString("rk index: " + spawnerRatKingIndex);
                    Debug.println("Identified spawner rat king at index " + spawnerRatKingIndex);
                    return;
                }
            }
        }
    }

    /**
     * Called after each turn for baby rat specific logic.
     *
     * @throws GameActionException if an action fails
     */
    @Override
    void afterTurn() throws GameActionException {

    }

    /**
     * Main turn logic for baby rat.
     *
     * @throws GameActionException if an action fails
     */
    @Override
    public void turn() throws GameActionException {
        switch (decideTurnStartingState()) {
            case CHEESING -> runCheesing();
            case COMBAT -> runCombat();
            case EXPLORING -> runExploring();
            case RETURNING -> runReturning();
            case RUSHING -> runRushing();
        }
    }

    /**
     * Decide whether to stay in current state, or switch to a different state.
     * <p>
     * While state transitions are still handled within states themselves, this acts as a global override for
     * switching states, for conditions that require switching states REGARDLESS of what state we are currently in.
     */
    private State decideTurnStartingState() {
        return currentState;
    }

    public void runCheesing() throws GameActionException {
        if (Robot.rc.getRawCheese() > Constants.cheeseThresholdToGoTransfer) {
            currentState = State.RETURNING;
            return;
        }

        MapLocation myLoc = Robot.rc.getLocation();
        MapLocation nearestCheese = CheeseManager.findNearestCheese();

        if (nearestCheese != null) {
            rotatingForCheese = false;
            rotationsForCheese = 0;
            currentCheeseTarget = nearestCheese;

            if (myLoc.distanceSquaredTo(nearestCheese) <= GameConstants.BUILD_DISTANCE_SQUARED) {
                CheeseManager.tryGrabCheese(nearestCheese);
            } else {
                MovementManager.bugnavMoveTo(nearestCheese);
            }
        } else {
            // No cheese in vision, spinning rat to find cheese
            if (!rotatingForCheese) {
                rotatingForCheese = true;
                rotationsForCheese = 0;
            }

            if (Robot.rc.canTurn()) {
                Direction fDir = Robot.rc.getDirection();
                Direction rotateDir = Robot.clockwisePriority ? fDir.rotateRight().rotateRight():
                    fDir.rotateLeft().rotateLeft();
                Robot.rc.turn(rotateDir);
                rotationsForCheese++;
                MapData.updateTurn();
            }

            nearestCheese = CheeseManager.findNearestCheese();
            if (nearestCheese != null) {
                rotatingForCheese = false;
                rotationsForCheese = 0;
                currentCheeseTarget = nearestCheese;
            } else if (rotationsForCheese >= 4) {
                // Completed full rotation without finding cheese, return to exploring
                currentState = State.EXPLORING;
            }
        }
    }

    public void runExploring() throws GameActionException {
        MapLocation nearestCheese = CheeseManager.findNearestCheese();
        if (nearestCheese != null) {
            rotatingForCheese = false;
            rotationsForCheese = 0;
            currentCheeseTarget = null;
            currentState = State.CHEESING;
            return;
        }

        MapLocation myLoc = Robot.rc.getLocation();

        if (exploreTarget == null || myLoc.isWithinDistanceSquared(exploreTarget, 4)) {
            exploreTarget = chooseNewExploreTarget(myLoc);
        }

        MovementManager.bugnavMoveTo(exploreTarget);
    }

    public void runCombat() throws GameActionException {
    }

    public void runReturning() throws GameActionException {
        MapLocation myLoc = Robot.rc.getLocation();
        MapLocation closestKing = Comms.getClosestKing(myLoc);
        assert closestKing != null;

        if (Robot.rc.canTransferCheese(closestKing, Robot.rc.getRawCheese())) {
            Robot.rc.transferCheese(closestKing, Robot.rc.getRawCheese());
            currentState = State.EXPLORING;
        } else {
            MovementManager.bugnavMoveTo(closestKing);
        }
    }

    public void runRushing() throws GameActionException {
    }

    //region EXPLORE HELPERS

    /**
     * Chooses a new exploration target based on turn number and exploration mode.
     */
    private MapLocation chooseNewExploreTarget(MapLocation myLoc) throws GameActionException {
        if (Robot.turnCount == 1) {
            return chooseTurn1ExploreTarget(myLoc);
        } else {
            if (useDenseExploration) {
                return chooseDenseExploreTarget(myLoc);
            } else {
                return chooseSparseExploreTarget(myLoc);
            }
        }
    }

    private MapLocation chooseTurn1ExploreTarget(MapLocation myLoc) throws GameActionException {
        System.out.println("choosing turn 1 target");

        if (spawnerRatKingIndex == null) {
            // Fallback if we couldn't identify spawner
            return chooseSparseExploreTarget(myLoc);
        }


        // TODO: change this to be based on spawned num rats from rat kings instead (to guarantee distribution)
        if (Robot.rc.getID() % 2 == 0) {
            Debug.println("SPARSE SLIME");
            System.out.println("turn 1 target is sparse");
            return chooseSparseExploreTarget(myLoc);
        } else {
            Debug.println("DENSE SLIME");
            return chooseDenseExploreTarget(myLoc);
        }
    }

    /**
     * Sparse exploration: choose random location on map, >= EXPLORE_MIN_DISTANCE_SQ away.
     */
    private MapLocation chooseSparseExploreTarget(MapLocation myLoc) throws GameActionException {
        Random rng = getSeededRNG();
        MapLocation target = null;
        int attempts = 0;
        final int MAX_ATTEMPTS = 50;

        // Try to find a location far enough away
        while (attempts < MAX_ATTEMPTS) {
            target = new MapLocation(rng.nextInt(Robot.W), rng.nextInt(Robot.H));
            if (myLoc.distanceSquaredTo(target) >= Constants.EXPLORE_MIN_DISTANCE_SQ) {
                Debug.addIndicatorString("exp s: " + target + " ");
                return target;
            }
            attempts++;
        }

        // Fallback: return a location at least some distance away, or just return any valid location
        if (target == null) {
            target = new MapLocation(rng.nextInt(Robot.W), rng.nextInt(Robot.H));
        }
        Debug.addIndicatorString("exp s: " + target + " ");
        return target;
    }

    /**
     * Dense exploration: choose random location within radius around spawner rat king.
     * Gets rat king location from shared array to account for movement.
     */
    private MapLocation chooseDenseExploreTarget(MapLocation myLoc) throws GameActionException {
        if (spawnerRatKingIndex == null) {
            return chooseSparseExploreTarget(myLoc);
        }

        // Get current rat king location from shared array (in case it moved)
        MapLocation kingLoc = Comms.readLocation(spawnerRatKingIndex);
        if (kingLoc == null) {
            return chooseSparseExploreTarget(myLoc);
        }

        // Calculate current radius based on round number
        int roundNum = Robot.rc.getRoundNum();
        int currentRadiusSq = calculateDenseExploreRadiusSq(roundNum);

        Random rng = getSeededRNG();


        // Generate points using directions and distances
        for (int attempt = 0; attempt < 10; attempt++) {
            // Pick a random direction
            Direction dir = Robot.DIRECTIONS[rng.nextInt(8)];

            // Pick a random distance (1 to maxOffset)
            int maxDist = 11;
            if (currentRadiusSq <= 50) maxDist = 8;
            else if (currentRadiusSq <= 65) maxDist = 9;
            else if (currentRadiusSq <= 85) maxDist = 10;

            int dist = rng.nextInt(maxDist) + 1;
            int offsetX = dir.dx * dist;
            int offsetY = dir.dy * dist;
            int distSq = offsetX * offsetX + offsetY * offsetY;

            // Check if within radius
            if (distSq <= currentRadiusSq) {
                int x = Math.max(0, Math.min(Robot.W - 1, kingLoc.x + offsetX));
                int y = Math.max(0, Math.min(Robot.H - 1, kingLoc.y + offsetY));
                MapLocation candidate = new MapLocation(x, y);

                // Check if far enough from current location
                if (myLoc.distanceSquaredTo(candidate) >= Constants.EXPLORE_MIN_DISTANCE_SQ) {
                    Debug.addIndicatorString("exp d: " + candidate + " ");
                    return candidate;
                }
            }
        }

        // Fallback: return any location within radius (ignore distance requirement)
        for (int attempt = 0; attempt < 10; attempt++) {
            Direction dir = Robot.DIRECTIONS[rng.nextInt(8)];
            int maxDist = 11;
            if (currentRadiusSq <= 50) maxDist = 8;
            else if (currentRadiusSq <= 65) maxDist = 9;
            else if (currentRadiusSq <= 85) maxDist = 10;

            int dist = rng.nextInt(maxDist) + 1;
            int offsetX = dir.dx * dist;
            int offsetY = dir.dy * dist;
            int distSq = offsetX * offsetX + offsetY * offsetY;

            if (distSq <= currentRadiusSq) {
                int x = Math.max(0, Math.min(Robot.W - 1, kingLoc.x + offsetX));
                int y = Math.max(0, Math.min(Robot.H - 1, kingLoc.y + offsetY));
                MapLocation candidate = new MapLocation(x, y);
                Debug.addIndicatorString("exp d fallback: " + candidate + " ");
                return candidate;
            }
        }

        // Last resort: return king location
        Debug.addIndicatorString("exp d last: " + kingLoc + " ");
        return kingLoc;
    }


    /**
     * Calculates the exploration radius squared based on round number.
     * Linearly interpolates from start radius to end radius over max rounds.
     */
    private int calculateDenseExploreRadiusSq(int roundNum) {
        if (roundNum >= GameConstants.GAME_MAX_NUMBER_OF_ROUNDS) {
            return Constants.DENSE_EXPLORE_END_RADIUS_SQ;
        }

        // Linear interpolation
        double progress = (double) roundNum / GameConstants.GAME_MAX_NUMBER_OF_ROUNDS;
        int startRadiusSq = Constants.DENSE_EXPLORE_START_RADIUS_SQ;
        int endRadiusSq = Constants.DENSE_EXPLORE_END_RADIUS_SQ;

        int radiusSq = (int) (startRadiusSq + (endRadiusSq - startRadiusSq) * progress);
        return radiusSq;
    }

    //endregion
}
