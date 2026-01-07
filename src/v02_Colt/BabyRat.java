package v02_Colt;

import battlecode.common.GameActionException;
import battlecode.common.RobotController;

public class BabyRat extends Robot {
    public State state;

    public enum State {
        EXPLORING,
        COMBAT,
        CHEESING,
        RUSHING
    }

    public BabyRat(RobotController rc) throws GameActionException {
        super(rc);
    }

    @Override
    void beforeTurn() throws GameActionException {

    }

    @Override
    public void turn() throws GameActionException {
        state = calculateState();
        switch (state) {
            case State.EXPLORING -> runExploration();
            case State.COMBAT -> runCombat();
            case State.CHEESING -> runCheesing();
            case State.RUSHING -> runRushing();
        }
    }

    public State calculateState() {
        return State.EXPLORING;
    }

    public void runExploration() {

    }

    public void runCombat() {

    }

    public void runCheesing() {

    }

    public void runRushing() {

    }

    @Override
    void afterTurn() throws GameActionException {

    }




}
