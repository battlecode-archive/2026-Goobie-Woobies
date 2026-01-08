package v02_Colt.States.BabyRat;

import battlecode.common.*;
import v02_Colt.BabyRat;
import v02_Colt.Movement.MovementManager;
import v02_Colt.Robot;
import v02_Colt.States.State;
import v02_Colt.UnitModules.CheeseManager;
import v02_Colt.UnitModules.MapData;

/**
 * Exploring state for baby rats.
 * Moves to random targets on the map.
 */
public class ExploringState implements State {
    private final BabyRat unit;
    private MapLocation exploreTarget;

    public ExploringState(BabyRat unit) {
        this.unit = unit;
    }

    @Override
    public void transitionTo() throws GameActionException {
        exploreTarget = null;
    }

    @Override
    public void runState() throws GameActionException {
        MapLocation nearestCheese = CheeseManager.findNearestCheese();
        if (nearestCheese != null) {
            unit.transitionTo(unit.cheesingState, false);
            return;
        }

        if (exploreTarget == null || Robot.rc.getLocation().isWithinDistanceSquared(exploreTarget, 4)) {
            exploreTarget = new MapLocation(Robot.RNG.nextInt(Robot.W), Robot.RNG.nextInt(Robot.H));
        }
        MovementManager.bugnavMoveTo(exploreTarget);
    }
}

