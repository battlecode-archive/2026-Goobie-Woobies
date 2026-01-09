package v04_CatKite.States.BabyRat;

import battlecode.common.GameActionException;
import battlecode.common.MapLocation;
import v04_CatKite.BabyRat;
import v04_CatKite.Movement.MovementManager;
import v04_CatKite.Robot;
import v04_CatKite.States.State;
import v04_CatKite.UnitModules.CheeseManager;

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

