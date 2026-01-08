package v03_Boombastic.States.RatKing;

import battlecode.common.GameActionException;
import v03_Boombastic.Movement.MovementManager;
import v03_Boombastic.RatKing;
import v03_Boombastic.Robot;
import v03_Boombastic.States.State;
import v03_Boombastic.UnitModules.MapData;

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

