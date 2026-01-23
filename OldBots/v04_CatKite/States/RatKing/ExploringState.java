package v04_CatKite.States.RatKing;

import battlecode.common.GameActionException;
import v04_CatKite.Movement.MovementManager;
import v04_CatKite.RatKing;
import v04_CatKite.Robot;
import v04_CatKite.States.State;
import v04_CatKite.UnitModules.MapData;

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
        unit.mineLocation = null;
    }

    @Override
    public void runState() throws GameActionException {
        if (unit.mineLocation != null && !Robot.rc.getLocation().equals(unit.mineLocation)) {
            MovementManager.fuzzyMove(unit.mineLocation);
        }

        for (var info : MapData.getMapInfos()) {
            if (info.hasCheeseMine()) {
                unit.mineLocation = info.getMapLocation();
                MovementManager.fuzzyMove(unit.mineLocation);
                unit.transitionTo(unit.cheesingState, false);
                return;
            }
        }
    }
}

