package v02_Colt;

import battlecode.common.*;
import v02_Colt.Movement.MovementManager;

/**
 * Baby rat unit implementation.
 * Handles exploration, combat, cheese collection, and rushing behaviors.
 */
public class BabyRat extends Robot {
    public State state;

    MapLocation exploreTarget;

    /**
     * Enumeration of possible states for a baby rat.
     */
    public enum State {
        /** Exploring the map */
        EXPLORING,
        /** Engaging in combat */
        COMBAT,
        /** Collecting cheese */
        CHEESING,
        /** Rushing to a target */
        RUSHING
    }

    /**
     * Constructs a new BabyRat.
     * @param rc The RobotController for this robot
     * @throws GameActionException if initialization fails
     */
    public BabyRat(RobotController rc) throws GameActionException {
        super(rc);
    }

    /**
     * Called before each turn for baby rat specific logic.
     * @throws GameActionException if an action fails
     */
    @Override
    void beforeTurn() throws GameActionException {

    }

    /**
     * Main turn logic for baby rat.
     * Calculates state and executes the appropriate behavior.
     * @throws GameActionException if an action fails
     */
    @Override
    public void turn() throws GameActionException {
        state = calculateState();
        switch (state) {
            case State.EXPLORING -> runExploration();
            case State.COMBAT -> runCombat();
            case State.CHEESING -> runCheesing();
            case State.RUSHING -> runRushing();
        }
    }

    /**
     * Calculates the current state based on game conditions.
     * @return The state the baby rat should be in
     */
    public State calculateState() {
        return State.EXPLORING;
    }

    /**
     * Executes exploration behavior.
     * Moves to random targets on the map.
     * @throws GameActionException if movement fails
     */
    public void runExploration() throws GameActionException {
        if (exploreTarget == null || rc.getLocation().isWithinDistanceSquared(exploreTarget, 4)) {
            exploreTarget = new MapLocation(RNG.nextInt(W), RNG.nextInt(H));
        }
        MovementManager.bugnavMoveTo(exploreTarget);
    }

    /**
     * Executes combat behavior.
     */
    public void runCombat() {

    }

    /**
     * Executes cheese collection behavior.
     */
    public void runCheesing() {

    }

    /**
     * Executes rushing behavior.
     */
    public void runRushing() {

    }

    /**
     * Called after each turn for baby rat specific logic.
     * @throws GameActionException if an action fails
     */
    @Override
    void afterTurn() throws GameActionException {

    }
}
