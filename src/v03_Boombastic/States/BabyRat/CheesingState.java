package v03_Boombastic.States.BabyRat;

import battlecode.common.Direction;
import battlecode.common.GameActionException;
import battlecode.common.GameConstants;
import battlecode.common.MapLocation;
import v03_Boombastic.BabyRat;
import v03_Boombastic.Constants;
import v03_Boombastic.Movement.MovementManager;
import v03_Boombastic.Robot;
import v03_Boombastic.States.State;
import v03_Boombastic.UnitModules.CheeseManager;
import v03_Boombastic.UnitModules.MapData;

/**
 * Cheesing state for baby rats.
 * Going to and collecting cheese from a mine.
 */
public class CheesingState implements State {
    private final BabyRat unit;
    private boolean rotatingForCheese = false;
    private int rotationsForCheese = 0;
    private MapLocation currentCheeseTarget = null;

    public CheesingState(BabyRat unit) {
        this.unit = unit;
    }

    @Override
    public void transitionTo() throws GameActionException {
        rotatingForCheese = false;
        rotationsForCheese = 0;
        currentCheeseTarget = null;
    }

    @Override
    public void runState() throws GameActionException {
        if (Robot.rc.getRawCheese() > Constants.cheeseThresholdToGoTransfer) {
            unit.transitionTo(unit.returnCheeseState, false);
            return;
        }

        MapLocation myLoc = Robot.rc.getLocation();
        MapLocation nearestCheese = CheeseManager.findNearestCheese();

        if (nearestCheese != null) {
            rotatingForCheese = false;
            rotationsForCheese = 0;
            currentCheeseTarget = nearestCheese;

            if (myLoc.distanceSquaredTo(nearestCheese) <= GameConstants.BUILD_DISTANCE_SQUARED) {
                CheeseManager.tryGrabCheese(nearestCheese);
            } else {
                MovementManager.bugnavMoveTo(nearestCheese);
            }
        } else {
            // No cheese in vision - rotate to search
            if (!rotatingForCheese) {
                rotatingForCheese = true;
                rotationsForCheese = 0;
            }

            if (Robot.rc.canTurn()) {
                Direction fDir = Robot.rc.getDirection();
                Direction rotateDir = Robot.clockwisePriority ? fDir.rotateRight().rotateRight():
                    fDir.rotateLeft().rotateLeft();
                Robot.rc.turn(rotateDir);
                rotationsForCheese++;
                MapData.updateTurn();
            }

            nearestCheese = CheeseManager.findNearestCheese();
            if (nearestCheese != null) {
                rotatingForCheese = false;
                rotationsForCheese = 0;
                currentCheeseTarget = nearestCheese;
            } else if (rotationsForCheese >= 4) {
                // Completed full rotation without finding cheese - return to exploring
                unit.transitionTo(unit.exploringState, false);
            }
        }
    }
}

