package v01_JohnBattlecode;

import battlecode.common.Direction;
import battlecode.common.GameActionException;
import battlecode.common.MapLocation;
import battlecode.common.Message;
import battlecode.common.RobotController;

public class RatKing extends Robot {

    public RatKing(RobotController rc) {
        super(rc);
    }

    @Override
    public void beforeTurn() throws GameActionException {
    }

    @Override
    public void runTurn() throws GameActionException {
        spawn(Direction.SOUTHEAST);
    }

    @Override
    public void afterTurn() throws GameActionException {
    }

    /**********************
     * RAT KING FUNCTIONS *
     **********************/

    public boolean spawn(Direction dir) throws GameActionException {
        return spawn(Robot.rc.getLocation().add(dir).add(dir));
    }

    public boolean spawn(MapLocation loc) throws GameActionException {
        if (rc.canBuildRat(loc)) {
            rc.buildRat(loc);
            return true;
        }
        return false;
    }

}
