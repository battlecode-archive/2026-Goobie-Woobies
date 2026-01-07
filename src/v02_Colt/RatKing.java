package v02_Colt;

import battlecode.common.*;
import v02_Colt.UnitModules.CheeseManager;
import v02_Colt.UnitModules.Comms;
import v02_Colt.UnitModules.MapData;
import v02_Colt.Movement.MovementManager;

/**
 * Rat king unit implementation.
 * Handles exploration and cheese collection, and can build baby rats.
 */
public class RatKing extends Robot {

    public State state;
    public MapLocation mineLocation;

    /**
     * Enumeration of possible states for a rat king.
     */
    public enum State {
        /** Exploring the map for cheese mines */
        EXPLORING,
        /** Collecting cheese from a mine */
        CHEESING,
    }

    /**
     * Constructs a new RatKing.
     * @param rc The RobotController for this robot
     * @throws GameActionException if initialization fails
     */
    public RatKing(RobotController rc) throws GameActionException {
        super(rc);
        state = State.EXPLORING;
    }

    /**
     * Called before each turn for rat king specific logic.
     * @throws GameActionException if an action fails
     */
    @Override
    void beforeTurn() throws GameActionException {

    }

    /**
     * Main turn logic for rat king.
     * Executes the appropriate behavior based on current state.
     * @throws GameActionException if an action fails
     */
    @Override
    public void turn() throws GameActionException {
//        state = calculateState();
        switch (state) {
            case State.EXPLORING -> runExploration();
            case State.CHEESING -> runCheesing();
        }
    }

    /**
     * Calculates the current state based on game conditions.
     * @return The state the rat king should be in
     */
    public State calculateState() {
        return State.EXPLORING;
    }

    /**
     * Executes exploration behavior.
     * Searches for cheese mines and moves towards them.
     * @throws GameActionException if movement fails
     */
    public void runExploration() throws GameActionException {
        if (mineLocation != null && !rc.getLocation().equals(mineLocation)) {
            MovementManager.fuzzyMove(mineLocation);
        }
        for (MapInfo info : MapData.getMapInfos()) {
            if (info.hasCheeseMine()) {
                mineLocation = info.getMapLocation();
                MovementManager.fuzzyMove(mineLocation);
                state = State.CHEESING;
            }
        }
    }

    /**
     * Executes cheese collection behavior.
     * Moves to the cheese mine and collects cheese when ready.
     * @throws GameActionException if movement or action fails
     */
    public void runCheesing() throws GameActionException {
        if (mineLocation != null && !rc.getLocation().equals(mineLocation)) {
            MovementManager.fuzzyMove(mineLocation);
        } else if (mineLocation == null) {
            state = State.EXPLORING;
        }
        if (rc.isActionReady()) {
            for (MapInfo info : MapData.getMapInfos()) {
                if (info.getCheeseAmount() > 0) {
                    CheeseManager.tryGrabCheese(info.getMapLocation());
                }
            }
        }
    }

    /**
     * Called after each turn for rat king specific logic.
     * Writes location to shared array and attempts to build baby rats.
     * @throws GameActionException if an action fails
     */
    @Override
    void afterTurn() throws GameActionException {
        Debug.addIndicatorString("slime");

        MapLocation myLoc = rc.getLocation();
        Direction toCenter = myLoc.directionTo(Robot.centerLoc);
        MapLocation potentialBuildLoc = myLoc.add(toCenter).add(toCenter);

        if (rc.isActionReady() && rc.canBuildRat(potentialBuildLoc)) {
            rc.buildRat(potentialBuildLoc);
            Debug.addIndicatorString("build loc: " + potentialBuildLoc);

        }

        Comms.writeLocation(Comms.ratKingIndex);
    }

}
