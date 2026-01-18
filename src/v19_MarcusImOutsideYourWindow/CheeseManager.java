package v19_MarcusImOutsideYourWindow;

import battlecode.common.*;

public class CheeseManager {
    static void tryGrabCheese() throws GameActionException {
        if (Robot.rc.getType().isRatKingType()) {
            if (Robot.rc.canPickUpCheese(Robot.rc.getLocation()))
                Robot.rc.pickUpCheese(Robot.rc.getLocation());
            return;
        }

        MapInfo[] infos = Robot.rc.senseNearbyMapInfos(GameConstants.CHEESE_PICK_UP_RADIUS_SQUARED);
        for (MapInfo info : infos) {
            if (info.getCheeseAmount() <= 0)
                continue;

            MapLocation loc = info.getMapLocation();
            if (!Robot.rc.canPickUpCheese(loc))
                continue;

            Robot.rc.pickUpCheese(loc);
        }
    }

    static MapLocation findNearestCheese() {
        MapLocation me = Robot.rc.getLocation();
        MapLocation target = null;
        int minDist = Constants.INF;

        MapInfo[] infos = Robot.rc.senseNearbyMapInfos();
        for (MapInfo info : infos) {
            if (info.getCheeseAmount() <= 0)
                continue;

            MapLocation loc = info.getMapLocation();
            int dist = me.distanceSquaredTo(loc);
            if (target == null || dist < minDist) {
                minDist = dist;
                target = loc;
            }
        }

        return target;
    }
}
