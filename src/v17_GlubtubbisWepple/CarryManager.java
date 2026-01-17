package v17_GlubtubbisWepple;

import battlecode.common.*;

public class CarryManager {
    static int pickupRound;

    static void tryThrow() throws GameActionException {
        if (Robot.rc.getCarrying() == null || !Robot.rc.canThrowRat())
            return;

        if (Robot.rc.getRoundNum() - pickupRound >= 8 && attemptThrow(Robot.rc.getDirection()))
            return;

        MapLocation me = Robot.rc.getLocation();

        MapLocation cat = getCat();
        if (cat != null)
            attemptThrow(me.directionTo(cat));

        Direction enemyDir = findEnemyThrowDirection(me);
        if (attemptThrow(enemyDir))
            return;

        Direction terrainDir = findObstacleThrowDirection(me);
        if (attemptThrow(terrainDir))
            return;

    }

    static boolean attemptThrow(Direction dir) throws GameActionException {
        if (dir == null)
            return false;

        if (dir != Robot.rc.getDirection()) {
            if (!Robot.rc.canTurn())
                return false;
            Robot.rc.turn(dir);
        }

        if (Robot.rc.canThrowRat()) {
            Robot.rc.throwRat();
            return true;
        }

        return false;
    }

    static Direction findEnemyThrowDirection(MapLocation me) throws GameActionException {
        RobotInfo[] robots = Robot.rc.senseNearbyRobots(Robot.visionRadiusSquared);

        for (RobotInfo r : robots) {
            if (r.getTeam() == Robot.team)
                continue;

            return me.directionTo(r.getLocation());
        }

        return null;
    }

    static Direction findObstacleThrowDirection(MapLocation me) throws GameActionException {
        MapInfo[] infos = Robot.rc.senseNearbyMapInfos(Robot.visionRadiusSquared);

        for (MapInfo info : infos) {
            if (info.isPassable())
                continue;

            MapLocation loc = info.getMapLocation();
            RobotInfo r = Robot.rc.senseRobotAtLocation(loc);

            if (r != null && r.getTeam() == Robot.team)
                continue;

            return me.directionTo(loc);
        }

        return null;
    }

    static MapLocation getCat() throws GameActionException {
        RobotInfo[] robots = Robot.rc.senseNearbyRobots(Robot.visionRadiusSquared);

        for (RobotInfo r : robots) {
            if (r.getType() != UnitType.CAT)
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
}
