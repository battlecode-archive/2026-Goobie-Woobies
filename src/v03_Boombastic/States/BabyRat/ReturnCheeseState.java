package v03_Boombastic.States.BabyRat;

import battlecode.common.GameActionException;
import battlecode.common.MapLocation;
import v03_Boombastic.BabyRat;
import v03_Boombastic.Movement.MovementManager;
import v03_Boombastic.Robot;
import v03_Boombastic.States.State;
import v03_Boombastic.UnitModules.Comms;

/**
 * Return cheese state for baby rats.
 * Bringing cheese back to a rat king.
 */
public class ReturnCheeseState implements State {
    private final BabyRat unit;

    public ReturnCheeseState(BabyRat unit) {
        this.unit = unit;
    }

    @Override
    public void transitionTo() throws GameActionException {
    }

    @Override
    public void runState() throws GameActionException {
        MapLocation myLoc = Robot.rc.getLocation();
        MapLocation closestKing = Comms.getClosestKing(myLoc);
        assert closestKing != null;

        if (Robot.rc.canTransferCheese(closestKing, Robot.rc.getRawCheese())) {
            Robot.rc.transferCheese(closestKing, Robot.rc.getRawCheese());
            unit.transitionTo(unit.exploringState, false);
        } else {
            MovementManager.bugnavMoveTo(closestKing);
        }
    }
}

