package v02_Colt.States.RatKing;

import battlecode.common.GameActionException;
import v02_Colt.Movement.MovementManager;
import v02_Colt.RatKing;
import v02_Colt.Robot;
import v02_Colt.States.State;
import v02_Colt.UnitModules.MapData;

/**
 * Exploring state for rat kings.
 * Searching for cheese mines and moving towards them.
 */
public class ExploringState implements State {
    private final RatKing unit;

    public ExploringState(RatKing unit) {
        this.unit = unit;
    }

    @Override
    public void transitionTo() throws GameActionException {
        // Reset mine location when entering exploration
        unit.mineLocation = null;
    }

    @Override
    public void runState() throws GameActionException {
        if (unit.mineLocation != null && !Robot.rc.getLocation().equals(unit.mineLocation)) {
            MovementManager.fuzzyMove(unit.mineLocation);
        }

        // Search for cheese mines in vision
        for (var info : MapData.getMapInfos()) {
            if (info.hasCheeseMine()) {
                unit.mineLocation = info.getMapLocation();
                MovementManager.fuzzyMove(unit.mineLocation);
                // Transition to cheesing state (will happen next turn or can be called immediately)
                unit.transitionTo(unit.cheesingState, false);
                return;
            }
        }
    }
}

