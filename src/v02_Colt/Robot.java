package v02_Colt;

import java.util.ArrayList;
import java.util.Random;

import battlecode.common.*;
import v02_Colt.Movement.MovementManager;
import v02_Colt.UnitModules.Comms;
import v02_Colt.UnitModules.MapData;
import v02_Colt.UnitModules.Symmetry;

/**
 * Base class for all game units.
 */
public abstract class Robot {
    public static final Random RNG = new Random(6767);
    public static final Direction[] DIRECTIONS = {
        Direction.NORTH,
        Direction.NORTHEAST,
        Direction.EAST,
        Direction.SOUTHEAST,
        Direction.SOUTH,
        Direction.SOUTHWEST,
        Direction.WEST,
        Direction.NORTHWEST,
    };

    /**
     * Enumeration of buildable objects in the game.
     */
    public enum Buildable {
        BABY_RAT,
        RAT_TRAP,
        CAT_TRAP
    }

    // Basic robot attributes
    public static RobotController rc;
    public static int turnCount = 0;
    public static int H, W;
    public static Team team;
    public static Team opponent;
    public static int visionRadiusSquared;
    public static int visionAngle;
    public static MapLocation centerLoc;

    // Moreso game specific attributes
    public static boolean clockwisePriority = true;

    // Rat count estimation (calculated from current rat cost)
    // Formula: cost = 10 + 10 * floor(numRats/4)
    // So if cost = 10, we have 0-3 rats. If cost = 20, we have 4-7 rats, etc.
    public static int estimatedMinRats;
    public static int estimatedMaxRats;

    // EXPLORING
    protected MapLocation exploreTarget;
    protected boolean useDenseExploration = true; // Toggle between sparse and dense exploration
    public Integer spawnerRatKingIndex = null; // Index in shared array of the rat king that spawned us

    /**
     * Constructs a new Robot and initializes all modules.
     *
     * @param rc The RobotController for this robot
     * @throws GameActionException if initialization fails
     */
    Robot(RobotController rc) throws GameActionException {
        Robot.rc = rc;
        H = rc.getMapHeight();
        W = rc.getMapWidth();
        team = rc.getTeam();
        opponent = team.opponent();
        visionRadiusSquared = rc.getType().visionConeRadiusSquared;
        visionAngle = rc.getType().getVisionAngle();
        centerLoc = new MapLocation(W / 2, H / 2);

        MovementManager.init(clockwisePriority);
        MapData.init();
        Symmetry.init();
        Comms.init();
    }

    /**
     * Called before each turn for all units.
     * Initializes debug, updates movement, and updates map data.
     *
     * @throws GameActionException if an action fails
     */
    public void generalBeforeTurn() throws GameActionException {
        Debug.init();
//        MovementManager.update();
        MapData.updateTurn();
        Symmetry.update();

        calculateRatCountRange();
    }

    /**
     * Called after each turn for all units.
     * Flushes debug output.
     *
     * @throws GameActionException if an action fails
     */
    public void generalAfterTurn() throws GameActionException {
        Debug.addIndicatorString("cheese: " + rc.getRawCheese() + "|" + rc.getGlobalCheese());

        Debug.flush();
    }

    /**
     * Main game loop. Runs continuously until the game ends.
     * Handles exceptions and ensures proper turn progression.
     */
    public void run() {
        while (true) {
            try {
                generalBeforeTurn();
                beforeTurn();
                turn();
                afterTurn();
                generalAfterTurn();
            } catch (GameActionException e) {
                Debug.println("GameActionException");
                e.printStackTrace();
            } catch (Exception e) {
                Debug.println("Exception");
                e.printStackTrace();
            } finally {
                turnCount++;
                Clock.yield();
            }
        }
    }

    /**
     * Implemented by each unit separately, for any before turn specific logic the unit needs that another doesn't
     */
    abstract void beforeTurn() throws GameActionException;

    /**
     * Implemented by each unit separately, for any after turn specific logic the unit needs that another doesn't
     */
    abstract void afterTurn() throws GameActionException;

    /**
     * Implemented by each unit separately, for the main logic of the unit (running it's state machine)
     */
    abstract void turn() throws GameActionException;


    /**
     * Calculates the estimated range of baby rats alive based on current rat cost.
     * Cost formula: cost = 10 + 10 * floor(numRats/4)
     * Reverse: if cost = 10, we have 0-3 rats. If cost = 20, we have 4-7 rats, etc.
     */
    private void calculateRatCountRange() {
        int currentCost = rc.getCurrentRatCost();
        int costIncrement = (currentCost - 10) / 10; // How many increments of 10 above base
        estimatedMinRats = costIncrement * 4;
        estimatedMaxRats = estimatedMinRats + 3;
    }

    /**
     * Gets a seeded RNG based on robot ID and round number for consistent randomness.
     */
    protected Random getSeededRNG() {
        long seed = (long) Robot.rc.getID() * 10000L + Robot.rc.getRoundNum();
        return new Random(seed);
    }


    //region EXPLORE HELPERS

    /**
     * Chooses a new exploration target based on turn number and exploration mode.
     */
    protected MapLocation chooseNewExploreTarget(MapLocation myLoc) throws GameActionException {
        if (Robot.turnCount == 0 || Robot.turnCount == 1) {
            return chooseTurn1ExploreTarget(myLoc);
        } else {
            if (useDenseExploration) {
                return chooseDenseExploreTarget(myLoc, null);
            } else {
                return chooseSparseExploreTarget(myLoc);
            }
        }
    }

    protected MapLocation chooseTurn1ExploreTarget(MapLocation myLoc) throws GameActionException {
        if (spawnerRatKingIndex == null) {
            // Fallback if we couldn't identify spawner
            return chooseSparseExploreTarget(myLoc);
        }

        MapLocation spawnerRatKingLoc = Comms.readRatKingLoc(spawnerRatKingIndex);
        assert spawnerRatKingLoc != null;
        Direction dirAwayFromRatKingThatSpawnedMe = spawnerRatKingLoc.directionTo(myLoc);

        return chooseDenseExploreTarget(myLoc, dirAwayFromRatKingThatSpawnedMe);


//        // TODO: change this to be based on spawned num rats from rat kings instead (to guarantee distribution)
//        if (Robot.rc.getID() % 4 == 0) {
//            Debug.println("SPARSE SLIME");
//            System.out.println("turn 1 target is sparse");
//            return chooseSparseExploreTarget(myLoc);
//        } else {
//            Debug.println("DENSE SLIME");
//            return chooseDenseExploreTarget(myLoc);
//        }
    }

    /**
     * Sparse exploration: choose random location on map, >= EXPLORE_MIN_DISTANCE_SQ away.
     */
    protected MapLocation chooseSparseExploreTarget(MapLocation myLoc) throws GameActionException {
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
     */
    protected MapLocation chooseDenseExploreTarget(MapLocation myLoc, Direction specialDirFromRatKingToEdge) throws GameActionException {
        if (spawnerRatKingIndex == null) {
            return chooseSparseExploreTarget(myLoc);
        }

        // Get current rat king location from shared array (in case it moved)
        MapLocation kingLoc = Comms.readRatKingLoc(spawnerRatKingIndex);
        if (kingLoc == null) {
            return chooseSparseExploreTarget(myLoc);
        }

        // Calculate current radius based on round number
        int roundNum = Robot.rc.getRoundNum();
        int currentRadiusSq = calculateDenseExploreRadiusSq(roundNum);

        Random rng = getSeededRNG();

        MapLocation exploreLoc = kingLoc;
        Direction dirFromRatToKing = myLoc.directionTo(kingLoc);
        Direction dirFromKingToRadiusEdge = dirFromRatToKing;

        if (specialDirFromRatKingToEdge != null) {
            // for turn 1, spawn loc determines explore dir, so use that to project to radius edge!
            dirFromKingToRadiusEdge = specialDirFromRatKingToEdge;
        } else {
            // randomly rotate the king to edge of radius direction, so explore loc isn't just "behind" king always
            int randomDir = rng.nextInt(-2, 3);
            if (randomDir < 0) {
                for (int i = 0; i < -randomDir; i++) {
                    dirFromKingToRadiusEdge = dirFromRatToKing.rotateLeft();
                }
            } else if (randomDir > 0) {
                for (int i = 0; i < randomDir; i++) {
                    dirFromKingToRadiusEdge = dirFromRatToKing.rotateRight();
                }
            }
        }

        // project from rat king loc outwards by one .add(), until we are outside currentRadiusSq
        while (kingLoc.distanceSquaredTo(exploreLoc) < currentRadiusSq) {
            exploreLoc = exploreLoc.add(dirFromKingToRadiusEdge);
            if (!rc.onTheMap(exploreLoc)) {
                exploreLoc = exploreLoc.add(dirFromKingToRadiusEdge.opposite());
                break;
            }

        }

        Debug.addIndicatorString("exp d: " + exploreLoc);
        return exploreLoc;
    }

    /**
     * Calculates the exploration radius squared based on round number.
     * Linearly interpolates from start radius to end radius over max rounds.
     */
    protected int calculateDenseExploreRadiusSq(int roundNum) {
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
