package v04_CatKite.States.RatKing;

import battlecode.common.GameActionException;
import v04_CatKite.Movement.MovementManager;
import v04_CatKite.RatKing;
import v04_CatKite.Robot;
import v04_CatKite.States.State;
import v04_CatKite.UnitModules.CheeseManager;
import v04_CatKite.UnitModules.MapData;

/**
 * Cheesing state for rat kings.
 * Moving to cheese mine and collecting cheese.
 */
public class CheesingState implements State {
    private final RatKing unit;

    public CheesingState(RatKing unit) {
        this.unit = unit;
    }

    @Override
    public void transitionTo() throws GameActionException {
    }

    @Override
    public void runState() throws GameActionException {
        if (unit.mineLocation == null) {
            unit.transitionTo(unit.exploringState, false);
            return;
        }

        if (!Robot.rc.getLocation().equals(unit.mineLocation)) {
            MovementManager.fuzzyMove(unit.mineLocation);
        }

        if (Robot.rc.isActionReady()) {
            for (var info : MapData.getMapInfos()) {
                if (info.getCheeseAmount() > 0) {
                    CheeseManager.tryGrabCheese(info.getMapLocation());
                }
            }
        }
    }
}

