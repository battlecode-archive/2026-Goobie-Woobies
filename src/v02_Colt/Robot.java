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
}
