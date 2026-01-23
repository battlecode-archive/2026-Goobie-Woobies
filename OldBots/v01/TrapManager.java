package v01;

import battlecode.common.Direction;
import battlecode.common.GameActionException;
import battlecode.common.MapInfo;
import battlecode.common.MapLocation;
import battlecode.common.RobotInfo;
import battlecode.common.TrapType;

public class TrapManager {
    static int getMinEnemies() {
        if (Robot.rc.getAllCheese() > 1000)
            return 1;
        if (Robot.rc.getAllCheese() > 500)
            return 2;
        return 3;
    }

    static void placeRatTrap() throws GameActionException {
        RobotInfo[] robots = Robot.rc.senseNearbyRobots(Robot.visionRadiusSquared, Robot.opponent);
        if (robots.length < getMinEnemies())
            return;
        MapLocation target = getClosestEnemy(robots);
        MapLocation me = Robot.rc.getLocation();
        MapLocation trap = me.add(me.directionTo(target));
        if (isTrapAdjacentToOther(trap))
            return;
        if (!Robot.rc.canPlaceRatTrap(trap))
            return;
        Robot.rc.placeRatTrap(trap);
    }

    // TODO: Remove this for micro later
    static MapLocation getClosestEnemy(RobotInfo[] robots) {
        MapLocation target = null;
        MapLocation me = Robot.rc.getLocation();
        int minDist = Constants.INF;

        for (RobotInfo r : robots) {
            MapLocation rloc = r.getLocation();
            int dist = me.distanceSquaredTo(rloc);
            if (target == null || dist < minDist) {
                target = rloc;
                minDist = dist;
            }
        }

        return target;
    }

    static private boolean isTrapAdjacentToOther(MapLocation loc) throws GameActionException {
        for (Direction d : Robot.directions) {
            MapLocation adj = loc.add(d);
            if (!Robot.rc.onTheMap(adj))
                continue;

            if (!Robot.rc.canSenseLocation(adj))
                continue;

            MapInfo info = Robot.rc.senseMapInfo(adj);
            if (info.getTrap() == TrapType.NONE)
                continue;

            return true;
        }

        return false;
    }
}
