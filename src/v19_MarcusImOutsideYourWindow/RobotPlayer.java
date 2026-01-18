package v19_MarcusImOutsideYourWindow;

import battlecode.common.GameActionException;
import battlecode.common.RobotController;

public class RobotPlayer {
    static RobotController rc;

    @SuppressWarnings("unused")
    public static void run(RobotController rc) throws GameActionException {
        RobotPlayer.rc = rc;
        Debug.init();

        Robot r = switch (rc.getType()) {
            case BABY_RAT -> new BabyRat(rc);
            case RAT_KING -> new RatKing(rc);
            case CAT -> throw new RuntimeException("We own a cat now apparently.");
        };
        r.run();
    }
}
