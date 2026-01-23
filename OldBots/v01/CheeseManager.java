package v01;

import battlecode.common.GameActionException;
import battlecode.common.MapInfo;
import battlecode.common.MapLocation;

public class CheeseManager {
    static void tryGrabCheese(MapLocation loc) throws GameActionException {
        if (!Robot.rc.canPickUpCheese(loc))
            return;

        Robot.rc.pickUpCheese(loc);
    }

    static MapLocation findNearestCheeseMine() {
        MapLocation me = Robot.rc.getLocation();
        MapLocation target = null;
        int minDist = Constants.INF;
        MapInfo[] infos = Robot.rc.senseNearbyMapInfos();

        for (MapInfo info : infos) {
            if (!info.hasCheeseMine())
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
