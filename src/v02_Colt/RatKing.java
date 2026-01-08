package v02_Colt;

import battlecode.common.GameActionException;
import battlecode.common.MapLocation;
import battlecode.common.RobotController;
import v02_Colt.Movement.MovementManager;
import v02_Colt.UnitModules.BuildManager;
import v02_Colt.UnitModules.CheeseManager;
import v02_Colt.UnitModules.Comms;
import v02_Colt.UnitModules.MapData;

/**
 * Rat king unit implementation.
 */
public class RatKing extends Robot {
    public enum State {
        EXPLORING,
        CHEESING
    }

    State currentState;
    public MapLocation mineLocation;

    // amount of rats we want alive, limits spawning
    // prob just change in increments of 4 due to calc of estimating rat count
    public static int maxRatsToHave = 12;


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
        Comms.writeLocation(Comms.ratKingIndex);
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
            case CHEESING -> runCheesing();
        }
    }

    /**
     * Decide whether to stay in current state, or switch to a different state.
     * <p>
     * While state transitions are still handled within states themselves, this acts as a global override for
     * switching states, for conditions that require switching states REGARDLESS of what state we are currently in.
     */
    private State decideTurnStartingState() {
        boolean evilAhhCondition = false;
        if (evilAhhCondition) {
            currentState = State.CHEESING;
        }
        return currentState;
    }

    //region STATE METHODS

    public void runCheesing() throws GameActionException {
        if (mineLocation == null) {
            System.err.println();
            currentState = State.EXPLORING;
            return;
        }

        if (!Robot.rc.getLocation().equals(mineLocation)) {
            MovementManager.fuzzyMove(mineLocation);
        }

        if (Robot.rc.isActionReady()) {
            for (var info : MapData.getMapInfos()) {
                if (info.getCheeseAmount() > 0) {
                    CheeseManager.tryGrabCheese(info.getMapLocation());
                }
            }
        }
    }

    public void runExploring() throws GameActionException {
        if (mineLocation != null && !Robot.rc.getLocation().equals(mineLocation)) {
            MovementManager.fuzzyMove(mineLocation);
        }

        for (var info : MapData.getMapInfos()) {
            if (info.hasCheeseMine()) {
                mineLocation = info.getMapLocation();
                MovementManager.fuzzyMove(mineLocation);
                currentState = State.CHEESING;
                return;
            }
        }
    }

    //endregion
}
