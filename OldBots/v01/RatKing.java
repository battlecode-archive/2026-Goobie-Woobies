package v01;

import battlecode.common.GameActionException;
import battlecode.common.RobotController;

public class RatKing extends Robot {
    int estimatedMinRats;
    int estimatedMaxRats;

    RatKing(RobotController rc) throws GameActionException {
        super(rc);
        rkManager.getMyIndex();
    }

    @Override
    void startTurn() throws GameActionException {
        calculateRatCountRange();
    }

    @Override
    void runTurn() throws GameActionException {
        trySpawn();
    }

    @Override
    void endTurn() throws GameActionException {
    }

    void trySpawn() throws GameActionException {
        if (estimatedMaxRats > Constants.MAX_RAT_SPAWNS)
            return;
        BuildManager.tryBuildRatAround();
    }

    void calculateRatCountRange() {
        int currentCost = rc.getCurrentRatCost();
        int costIncrement = (currentCost - 10) / 10;
        estimatedMinRats = costIncrement * 4;
        estimatedMaxRats = estimatedMinRats + 3;
    }
}
