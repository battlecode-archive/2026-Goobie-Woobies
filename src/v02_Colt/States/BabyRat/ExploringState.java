package v02_Colt.States.BabyRat;

import battlecode.common.*;
import v02_Colt.Movement.MovementManager;
import v02_Colt.Robot;
import v02_Colt.States.State;

/**
 * Exploring state for baby rats.
 * Moves to random targets on the map.
 */
public class ExploringState implements State {
    private MapLocation exploreTarget;

    public ExploringState() {
    }

    /**
     * Transition to exploring state, resetting anything needed, etc.
     *
     * @throws GameActionException
     */
    @Override
    public void transitionTo() throws GameActionException {
        exploreTarget = null; // Reset target when entering exploration
    }

    @Override
    public void runState() throws GameActionException {
        if (exploreTarget == null || Robot.rc.getLocation().isWithinDistanceSquared(exploreTarget, 4)) {
            exploreTarget = new MapLocation(Robot.RNG.nextInt(Robot.W), Robot.RNG.nextInt(Robot.H));
        }
        MovementManager.bugnavMoveTo(exploreTarget);
    }
}

