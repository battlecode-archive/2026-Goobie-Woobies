package v01_JohnBattlecode;

import battlecode.common.*;

public class RobotPlayer {
    @SuppressWarnings("unused")
    public static void run(RobotController rc) throws GameActionException {
        Robot r = switch (rc.getType()) {
            case BABY_RAT -> new BabyRat(rc);
            case RAT_KING -> new RatKing(rc);
            case CAT -> throw new RuntimeException("We own a cat now apparently.");
        };

        while (true) {
            Robot.turnCount++;
            try {
                r.generalBeforeTurn();
                r.beforeTurn();
                r.runTurn();
                r.afterTurn();
                r.generalAfterTurn();
            } catch (GameActionException e) {
                System.out.println("GameActionException");
                e.printStackTrace();
            } catch (Exception e) {
                System.out.println("Exception");
                e.printStackTrace();
            } finally {
                Clock.yield();
            }
        }
    }
}
