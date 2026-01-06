package v01_JohnBattlecode;

import battlecode.common.*;

public class BabyRat extends Robot {
    public State state;


    public enum State {
        EXPLORING,
        COMBAT,
        CHEESING,
        RUSHING
    }

    public BabyRat(RobotController rc) {
        super(rc);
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
        runStatelessActions();
    }

    public State calculateState() {
        return State.EXPLORING;
    }

    public void runStatelessActions() {

    }

    public void runExploration() {

    }

    public void runCombat() {

    }

    public void runCheesing() {

    }

    public void runRushing() {

    }
}
