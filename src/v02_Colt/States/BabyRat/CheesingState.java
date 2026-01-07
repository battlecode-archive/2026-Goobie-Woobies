package v02_Colt.States.BabyRat;

import battlecode.common.*;
import v02_Colt.Movement.MovementManager;
import v02_Colt.Robot;
import v02_Colt.States.State;


/**
 * Cheesing state for baby rats.
 * Going to and collecting cheese from a mine.
 */
public class CheesingState implements State {
    public CheesingState() {
    }

    /**
     * Transition to cheesing state, resetting anything needed, etc.
     *
     * @throws GameActionException
     */
    @Override
    public void transitionTo() throws GameActionException {
    }

    @Override
    public void runState() throws GameActionException {
        // TODO: Implement cheese collection logic
    }
}

