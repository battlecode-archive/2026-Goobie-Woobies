package v19_MarcusImOutsideYourWindow;

import battlecode.common.*;

public class CarryManager {
    static int pickupRound;

    static void tryThrow() throws GameActionException {
        if (Robot.rc.getCarrying() == null || !Robot.rc.canThrowRat())
            return;

        MapLocation me = Robot.rc.getLocation();

        if (Robot.rc.getRoundNum() - pickupRound >= 9) {
            attemptThrow(me.add(Robot.rc.getDirection()));
            return;
        }

        MapLocation loc = getCat();
        if (loc != null)
            attemptThrow(loc);

        loc = findWall(me);
        if (attemptThrow(loc))
            return;

        loc = findEnemy(me);
        if (attemptThrow(loc))
            return;

    }

    static boolean attemptThrow(MapLocation loc) throws GameActionException {
        if (loc == null)
            return false;
        MapLocation me = Robot.rc.getLocation();
        Direction dir = me.directionTo(loc);

        if (dir != Robot.rc.getDirection()) {
            if (!Robot.rc.canTurn())
                return false;
            Robot.rc.turn(dir);
        }

        moveAway(me, loc);

        if (Robot.rc.canThrowRat()) {
            Robot.rc.throwRat();
            return true;
        }

        return false;
    }

    static MapLocation findEnemy(MapLocation me) throws GameActionException {
        RobotInfo[] robots = Robot.rc.senseNearbyRobots(Robot.visionRadiusSquared, Robot.opponent);
        MapLocation target = null;

        for (RobotInfo r : robots) {
            if (Util.isBeingCarried(r))
                continue;

            MapLocation loc = r.getLocation();

            if (me.distanceSquaredTo(loc) <= GameConstants.ATTACK_DISTANCE_SQUARED)
                continue;

            if (r.getType().isRatKingType()) {
                target = loc;
                break;
            }

            target = loc;
        }
        return target;
    }

    static MapLocation findWall(MapLocation me) throws GameActionException {
        MapLocation wall = MapData.getAnyWall(me);
        if (wall != null && me.distanceSquaredTo(wall) > GameConstants.ATTACK_DISTANCE_SQUARED)
            return wall;

        MapInfo[] infos = Robot.rc.senseNearbyMapInfos(Robot.visionRadiusSquared);

        for (MapInfo info : infos) {
            if (info.isPassable())
                continue;

            MapLocation loc = info.getMapLocation();
            RobotInfo r = Robot.rc.senseRobotAtLocation(loc);

            if (r != null && r.getTeam() == Robot.team)
                continue;

            if (me.distanceSquaredTo(loc) <= GameConstants.ATTACK_DISTANCE_SQUARED)
                continue;

            return loc;
        }

        return null;
    }

    static MapLocation getCat() throws GameActionException {
        RobotInfo[] robots = Robot.rc.senseNearbyRobots(Robot.visionRadiusSquared);

        for (RobotInfo r : robots) {
            if (!r.getType().isCatType())
                continue;

            return r.getLocation();
        }

        return null;
    }

    static void tryPickup() throws GameActionException {
        MapLocation target = Util
                .getClosestEnemy(Robot.rc.senseNearbyRobots(Robot.visionRadiusSquared, Robot.opponent));
        if (target == null || !Robot.rc.canSenseRobotAtLocation(target))
            return;

        RobotInfo r = Robot.rc.senseRobotAtLocation(target);

        if (!Robot.rc.canCarryRat(target) || r.health <= 30)
            return;

        Robot.rc.carryRat(target);
        pickupRound = Robot.rc.getRoundNum();
    }

    static void moveAway(MapLocation me, MapLocation loc) throws GameActionException {
        if (me.distanceSquaredTo(loc) > GameConstants.ATTACK_DISTANCE_SQUARED)
            return;
        Pathfinding.moveTo(me.add(me.directionTo(loc).opposite()));
    }
}
