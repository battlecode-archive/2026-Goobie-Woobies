package v04_CatKite;

import battlecode.common.GameActionException;
import battlecode.common.GameConstants;
import battlecode.common.MapLocation;
import battlecode.common.RobotController;
import v04_CatKite.States.BabyRat.*;
import v04_CatKite.States.State;
import v04_CatKite.UnitModules.Comms;

/**
 * Baby rat unit implementation.
 */
public class BabyRat extends Robot {
    State currentState;

    public Integer spawnerRatKingIndex = null; // Index in shared array of the rat king that spawned us

    public final ExploringState exploringState;
    public final CombatState combatState;
    public final CheesingState cheesingState;
    public final RushingState rushingState;
    public final ReturnCheeseState returnCheeseState;
    public final KitingState kitingState;

    /**
     * Constructs a new BabyRat.
     *
     * @param rc The RobotController for this robot
     * @throws GameActionException if initialization fails
     */
    public BabyRat(RobotController rc) throws GameActionException {
        super(rc);

        exploringState = new ExploringState(this);
        combatState = new CombatState();
        cheesingState = new CheesingState(this);
        rushingState = new RushingState();
        returnCheeseState = new ReturnCheeseState(this);
        kitingState = new KitingState(this);

        currentState = exploringState;
        currentState.transitionTo();
    }

    /**
     * Called before each turn for baby rat specific logic.
     *
     * @throws GameActionException if an action fails
     */
    @Override
    void beforeTurn() throws GameActionException {
        // On turn 1, identify which rat king spawned us
        if (Robot.turnCount == 1 && spawnerRatKingIndex == null) {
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
            MapLocation kingLoc = Comms.readLocation(i);
            if (kingLoc != null) {
                int distSq = myLoc.distanceSquaredTo(kingLoc);
                // If within build distance, this our guy
                if (distSq <= GameConstants.BUILD_DISTANCE_SQUARED) {
                    spawnerRatKingIndex = i;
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
        decideTurnStartingState();

        currentState.runState();
    }

    /**
     * Decide whether to stay in current state, or switch to a different state.
     * <p>
     * While state transitions are still handled within states themselves, this acts as a global override for
     * switching states, for conditions that require switching states REGARDLESS of what state we are currently in.
     */
    private void decideTurnStartingState() throws GameActionException {
        if (currentState != kitingState && KitingState.shouldKite()) {
            Debug.println("SWITCHING TO KITING!");
            transitionTo(kitingState, false);
        }
    }

    /**
     * Transitions to a new state.
     *
     * @param newState       The state to transition to
     * @param runImmediately If true, runs the new state immediately this turn.
     *                       If false, only transitions (state will run next turn).
     * @throws GameActionException if transition fails
     */
    public void transitionTo(State newState, boolean runImmediately) throws GameActionException {
        currentState = newState;
        currentState.transitionTo();

        if (runImmediately) {
            currentState.runState();
        }
    }
}
