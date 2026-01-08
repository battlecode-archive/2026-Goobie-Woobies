package v02_Colt.States.RatKing;

import battlecode.common.GameActionException;
import v02_Colt.Movement.MovementManager;
import v02_Colt.RatKing;
import v02_Colt.Robot;
import v02_Colt.States.State;
import v02_Colt.UnitModules.CheeseManager;
import v02_Colt.UnitModules.MapData;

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

