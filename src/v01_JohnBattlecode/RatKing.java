package v01_JohnBattlecode;

import battlecode.common.*;

public class RatKing extends Robot {
    public State state;

    public enum State {
        EXPLORING,
        CHEESING
    }

    public RatKing(RobotController rc) {
        super(rc);
    }

    @Override
    public void turn() throws GameActionException {
        state = calculateState();
        switch (state) {
            case State.EXPLORING -> runExploration();
            case State.CHEESING -> runCheesing();
        }
        runStatelessActions();
    }

    public boolean tryBuild(Direction dir) throws GameActionException {
        return tryBuild(rc.getLocation().add(dir).add(dir));
    }

    public boolean tryBuild(MapLocation loc) throws GameActionException {
        if (rc.canBuildRobot(loc)) {
            rc.buildRobot(loc);
            return true;
        }
        return false;
    }

    public Direction fuzzyBuild(Direction dir) throws GameActionException {
        for (Direction d : fuzzyDirs(dir)) {
            if (tryBuild(d)) {
                return d;
            }
        }

        return Direction.CENTER;
    }

    public State calculateState() {
        return State.EXPLORING;
    }

    public void runStatelessActions() {

    }

    public void runExploration() {

    }

    public void runCheesing() {

    }

}
