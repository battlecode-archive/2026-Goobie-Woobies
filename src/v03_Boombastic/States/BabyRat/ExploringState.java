package v03_Boombastic.States.BabyRat;

import battlecode.common.GameActionException;
import battlecode.common.MapLocation;
import v03_Boombastic.BabyRat;
import v03_Boombastic.Movement.MovementManager;
import v03_Boombastic.Robot;
import v03_Boombastic.States.State;
import v03_Boombastic.UnitModules.CheeseManager;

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

