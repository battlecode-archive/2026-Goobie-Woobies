package v02_Colt;

import battlecode.common.Direction;
import battlecode.common.GameActionException;
import battlecode.common.MapLocation;
import battlecode.common.RobotController;
import v02_Colt.States.RatKing.CheesingState;
import v02_Colt.States.RatKing.ExploringState;
import v02_Colt.States.State;
import v02_Colt.UnitModules.Comms;

/**
 * Rat king unit implementation.
 * Handles exploration and cheese collection, and can build baby rats.
 */
public class RatKing extends Robot {
    State currentState;
    public MapLocation mineLocation;

    // State instances
    public final ExploringState exploringState;
    public final CheesingState cheesingState;

    /**
     * Constructs a new RatKing.
     *
     * @param rc The RobotController for this robot
     * @throws GameActionException if initialization fails
     */
    public RatKing(RobotController rc) throws GameActionException {
        super(rc);

        // Initialize all states
        exploringState = new ExploringState(this);
        cheesingState = new CheesingState(this);

        // Start in exploring state
        currentState = exploringState;
        currentState.transitionTo();
    }

    /**
     * Called before each turn for rat king specific logic.
     *
     * @throws GameActionException if an action fails
     */
    @Override
    void beforeTurn() throws GameActionException {

    }

    /**
     * Called after each turn for rat king specific logic.
     *
     * @throws GameActionException if an action fails
     */
    @Override
    void afterTurn() throws GameActionException {
        Debug.addIndicatorString("slime");

        // Attempt to build a baby rat towards the center of the map
        MapLocation myLoc = rc.getLocation();
        Direction toCenter = myLoc.directionTo(Robot.centerLoc);
        MapLocation potentialBuildLoc = myLoc.add(toCenter).add(toCenter);

        if (rc.isActionReady() && rc.canBuildRat(potentialBuildLoc)) {
            rc.buildRat(potentialBuildLoc);
            Debug.addIndicatorString("build loc: " + potentialBuildLoc);

        }

        // Update my (rat king) location in shared array
        Comms.writeLocation(Comms.ratKingIndex);
    }

    /**
     * Main turn logic for rat king.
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
    private void decideTurnStartingState() {
        boolean evilAhhCondition = false;
        if (evilAhhCondition) {
            currentState = cheesingState;
        }
    }

    /**
     * Transitions to a new state.
     * <p>
     * When transitioning, calling code MUST RETURN IMMEDIATELY AFTER THIS CALL.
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
