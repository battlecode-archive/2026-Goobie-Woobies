package v01_JohnBattlecode;

import battlecode.common.Direction;
import battlecode.common.GameActionException;
import battlecode.common.MapLocation;
import battlecode.common.RobotController;

public class RatKing extends Robot {

    RatKing(RobotController rc) throws GameActionException {
        super(rc);
    }

    @Override
    void beforeTurn() throws GameActionException {
    }

    @Override
    void runTurn() throws GameActionException {
        spawn(Direction.SOUTHEAST);
    }

    @Override
    void afterTurn() throws GameActionException {
        Robot.commsking.writeLocation(CommsKing.ratKingIndex);
    }

    /**********************
     * RAT KING FUNCTIONS *
     **********************/

    boolean spawn(Direction dir) throws GameActionException {
        return spawn(Robot.rc.getLocation().add(dir).add(dir));
    }

    boolean spawn(MapLocation loc) throws GameActionException {
        if (rc.canBuildRat(loc)) {
            rc.buildRat(loc);
            return true;
        }
        return false;
    }
}
