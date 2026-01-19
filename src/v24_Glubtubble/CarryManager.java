package v24_Glubtubble;

import battlecode.common.*;

public class CarryManager {
    static int pickupRound;
    static MapLocation ratKing;
    static MapLocation enemy;

    static void tryThrow() throws GameActionException {
        if (Robot.rc.getCarrying() == null)
            return;

        MapLocation me = Robot.rc.getLocation();

        if (Robot.rc.getRoundNum() - pickupRound >= 9) {
            attemptThrow(me.add(Robot.rc.getDirection()));
            return;
        }

        updateEnemy(me);

        if (attemptThrow(ratKing))
            return;

        MapLocation loc = getCat();
        if (attemptThrow(loc))
            return;

        loc = findWall(me);
        if (attemptThrow(loc))
            return;

        if (attemptThrow(enemy))
            return;
    }

    static boolean attemptThrow(MapLocation loc) throws GameActionException {
        if (loc == null)
            return false;

        MapLocation me = Robot.rc.getLocation();
        if (loc.equals(ratKing)) {
            if (!isAlignedRatKing(me, loc))
                return false;
        } else {
            if (!isAligned(me, loc))
                return false;
        }

        Direction dir = me.directionTo(loc);

        if (dir != Robot.rc.getDirection()) {
            if (Robot.rc.canTurn(dir))
                Robot.rc.turn(dir);
            else
                return false;
        }

        // idk if this actually helps
        moveAway(me, loc);

        if (Robot.rc.canThrowRat()) {
            Robot.rc.throwRat();
            return true;
        }

        return false;
    }

    static void updateEnemy(MapLocation me) throws GameActionException {
        RobotInfo[] robots = Robot.rc.senseNearbyRobots(Robot.visionRadiusSquared, Robot.opponent);

        for (RobotInfo r : robots) {
            MapLocation loc = r.getLocation();

            if (r.getType().isRatKingType()) {
                ratKing = loc;
                continue;
            }

            if (me.distanceSquaredTo(loc) <= GameConstants.ATTACK_DISTANCE_SQUARED)
                continue;

            enemy = loc;
        }
    }

    static MapLocation findWall(MapLocation me) throws GameActionException {
        MapLocation wall = MapData.getClosestWall(me);
        Debug.addIndicatorString("closest wall: " + wall);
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
        if (!Robot.rc.isActionReady() || Robot.rc.getCarrying() != null)
            return;

        RobotInfo target = null;
        RobotInfo[] robots = Robot.rc.senseNearbyRobots(GameConstants.ATTACK_DISTANCE_SQUARED, Robot.opponent);

        for (RobotInfo r : robots) {
            if (!Robot.rc.canCarryRat(r.getLocation()))
                continue;
            if (r.getHealth() < 20)
                return;
            target = compare(target, r);
        }

        if (target == null)
            return;

        Robot.rc.carryRat(target.getLocation());
        pickupRound = Robot.rc.getRoundNum();
    }

    static void moveAway(MapLocation me, MapLocation loc) throws GameActionException {
        if (me.distanceSquaredTo(loc) > GameConstants.ATTACK_DISTANCE_SQUARED)
            return;
        Pathfinding.moveTo(me.add(loc.directionTo(me)).add(loc.directionTo(me)).add(loc.directionTo(me)));
    }

    static RobotInfo compare(RobotInfo A, RobotInfo B) {
        if (A == null)
            return B;
        if (B == null)
            return A;
        if (A.getCarryingRobot() != null && A.getCarryingRobot().getTeam() == Robot.team)
            return A;
        if (B.getCarryingRobot() != null && B.getCarryingRobot().getTeam() == Robot.team)
            return B;
        if (A.getHealth() < B.getHealth())
            return A;
        return B;
    }

    static boolean isAligned(MapLocation me, MapLocation target) {
        int dx = target.x - me.x;
        int dy = target.y - me.y;

        if (dx == 0)
            return true;
        if (dy == 0)
            return true;
        if (Math.abs(dx) == Math.abs(dy))
            return true;

        return false;
    }

    static boolean isAlignedRatKing(MapLocation me, MapLocation center) {
        if (center == null)
            return false;

        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                MapLocation tile = new MapLocation(center.x + dx, center.y + dy);
                if (isAligned(me, tile)) {
                    return true;
                }
            }
        }
        return false;
    }

}
