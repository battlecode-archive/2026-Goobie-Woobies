package bot2;

import battlecode.common.*;
import bot2.Fast.FastIntSet;

public class Comms {
    static final FastIntSet processedSqueaks = new FastIntSet();

    static void squeakEnemy() throws GameActionException {
        MapLocation closest = Util
                .getClosestEnemy(Robot.rc.senseNearbyRobots(Robot.visionRadiusSquared, Robot.opponent));
        if (closest == null)
            return;

        int loc = Util.locationToInt(closest);
        Robot.rc.squeak(loc | Constants.ENEMY_PING_FLAG);
    }

    static void processLoc(int msg) throws GameActionException {
        if (msg == 0)
            return;

        boolean isEnemyPing = (msg & Constants.ENEMY_PING_FLAG) != 0;
        msg &= ~Constants.ENEMY_PING_FLAG;

        MapLocation loc = Util.intToLocation(msg);

        if (isEnemyPing) {
            Robot.helpTarget = loc;
        }
    }

    static void squeakSym() throws GameActionException {
        int sym = Symmetry.getSym();
        if (sym == 0 || Robot.rc.readSharedArray(Constants.SYM_ARRAY_INDEX) != 0)
            return;

        MapLocation me = Robot.rc.getLocation();
        MapLocation ratKingLoc = Robot.rkManager.getClosestRatKing(me);
        if (me.distanceSquaredTo(ratKingLoc) > GameConstants.SQUEAK_RADIUS_SQUARED)
            return;

        sym = sym << Constants.SYM_SHIFT;
        Robot.rc.squeak(sym);
    }

    static int getSymFromArray() throws GameActionException {
        return Robot.rc.readSharedArray(Constants.SYM_ARRAY_INDEX);
    }

    static void readSqueaks() throws GameActionException {
        Message[] squeaks = Robot.rc.readSqueaks(-1);
        for (int i = squeaks.length; --i >= 0;) {
            if (squeaks[i].getSenderID() == Robot.rc.getID()) {
                continue;
            }

            int content = squeaks[i].getBytes();
            if (!processedSqueaks.contains(content)) {
                processedSqueaks.add(content);
                if (getSymFromArray() == 0 && Robot.rc.getType() == UnitType.RAT_KING)
                    Robot.rkManager.writeSym(content);
            }
        }
    }
}
