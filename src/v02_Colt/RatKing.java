package v02_Colt;

import battlecode.common.*;

public class RatKing extends Robot {

    public State state;
    public MapLocation mineLocation;

    public enum State {
        EXPLORING,
        CHEESING
    }

    public RatKing(RobotController rc) throws GameActionException {
        super(rc);
        state = State.EXPLORING;
    }

    @Override
    void beforeTurn() throws GameActionException {

    }

    @Override
    public void turn() throws GameActionException {
//        state = calculateState();
        switch (state) {
            case State.EXPLORING -> runExploration();
            case State.CHEESING -> runCheesing();
        }
    }

    public State calculateState() {
        return State.EXPLORING;
    }

    public void runExploration() throws GameActionException {
        if (mineLocation != null && !rc.getLocation().equals(mineLocation)) {
            fuzzyMove(dirTo(mineLocation));
        }
        MapInfo[] infos = rc.senseNearbyMapInfos();
        for (MapInfo info : infos) {
            if (info.hasCheeseMine()) {
                mineLocation = info.getMapLocation();
                fuzzyMove(dirTo(mineLocation));
                state = State.CHEESING;
            }
        }
    }

    public void runCheesing() throws GameActionException {
        if (mineLocation != null && !rc.getLocation().equals(mineLocation)) {
            fuzzyMove(dirTo(mineLocation));
        } else if (mineLocation == null) {
            state = State.EXPLORING;
        }
        MapInfo[] infos = rc.senseNearbyMapInfos();
        if (rc.isActionReady()) {
            for (MapInfo info : infos) {
                if (info.getCheeseAmount() > 0) {
                    tryGrabCheese(info.getMapLocation());
                }
            }
        }
    }

    @Override
    void afterTurn() throws GameActionException {
        comms.writeLocation(Comms.ratKingIndex);
    }

    /**********************
     * RAT KING FUNCTIONS *
     **********************/
}
