package v20;

import battlecode.common.Clock;
import battlecode.common.GameActionException;
import battlecode.common.RobotController;

public class RobotPlayer {
    @SuppressWarnings("unused")
    public static void run(RobotController rc) throws GameActionException {
        Robot r = switch (rc.getType()) {
            case BABY_RAT -> new BabyRat(rc);
            case RAT_KING -> new RatKing(rc);
            case CAT -> throw new RuntimeException("We own a cat now apparently.");
        };

        while (true) {
            Debug.init();
            r.startTurn();
            r.runTurn();
            r.endTurn();
            Debug.flush();
            Clock.yield();
        }
    }
}
