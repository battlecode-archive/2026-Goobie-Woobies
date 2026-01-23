package v03_Boombastic.States;

import battlecode.common.GameActionException;

/**
 * Base interface for all state implementations.
 * Each state must implement transition logic and execution logic.
 */
public interface State {
    /**
     * Called when transitioning into this state.
     * Use this to initialize state-specific data, reset counters, etc.
     *
     * @throws GameActionException if an action fails during transition
     */
    void transitionTo() throws GameActionException;

    /**
     * Executes the state's main logic.
     * This is called each turn while in this state.
     *
     * @throws GameActionException if an action fails during execution
     */
    void runState() throws GameActionException;
}

