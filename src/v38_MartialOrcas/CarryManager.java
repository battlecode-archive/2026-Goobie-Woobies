package v38_MartialOrcas;

import battlecode.common.*;

public class CarryManager {
    static int pickupRound;
    static MapLocation ratKing;
    static MapLocation enemy;

    static void tryThrow() throws GameActionException {
        if (Robot.rc.getCarrying() == null || !Robot.rc.isActionReady())
            return;

        MapLocation me = Robot.rc.getLocation();

        if (Robot.rc.getRoundNum() - pickupRound >= 9) {
            attemptThrow(me.add(Robot.rc.getDirection()));
            return;
        }

        updateEnemy(me);

        MapLocation target = chooseThrowTarget(me);
        if (target == null)
            return;
        attemptThrow(target);
    }

    static MapLocation chooseThrowTarget(MapLocation me) throws GameActionException {
        if (ratKing != null) {
            Debug.addIndicatorString("Throw Target: RAT KING at " + ratKing);
            return ratKing;
        }

        MapLocation cat = getCat();
        if (cat != null) {
            Debug.addIndicatorString("Throw Target: CAT at " + cat);
            return cat;
        }

        MapLocation wall = findWall(me);

        if (enemy == null) {
            Debug.addIndicatorString("Throw Target: WALL at " + wall + " (no enemy)");
            return wall;
        }

        if (wall == null) {
            Debug.addIndicatorString("Throw Target: ENEMY at " + enemy + " (no wall)");
            return enemy;
        }

        int d1 = me.distanceSquaredTo(enemy);
        int d2 = me.distanceSquaredTo(wall);

        if (d1 <= d2) {
            Debug.addIndicatorString("Throw Target: ENEMY at " + enemy + " (closer than wall)");
            return enemy;
        } else {
            Debug.addIndicatorString("Throw Target: WALL at " + wall + " (closer than enemy)");
            return wall;
        }
    }

    static boolean attemptThrow(MapLocation loc) throws GameActionException {
        if (loc == null)
            return false;

        MapLocation me = Robot.rc.getLocation();
        Direction dir = me.directionTo(loc);

        boolean aligned = loc.equals(ratKing)
            ? isAlignedRatKing(me, loc)
            : isAligned(me, loc);

        if (!aligned) {
            if (!Robot.rc.canTurn())
                return false;
            Robot.rc.turn(dir);
        }

        if (Robot.rc.getDirection() != dir) {
            if (!Robot.rc.canTurn(dir))
                return false;
            Robot.rc.turn(dir);
        }

        if (me.isAdjacentTo(loc)) {
            Direction d = dir.opposite();
            if (!Robot.rc.canMove(d))
                return false;
            Robot.rc.move(d);
        }

        if (!Robot.rc.canThrowRat())
            return false;

        Robot.rc.throwRat();
        return true;
    }

    static void tryPickup() throws GameActionException {
        if (!Robot.rc.isActionReady() || Robot.rc.getCarrying() != null)
            return;

        RobotInfo target = null;

        Debug.println("len:" + MapData.cachedAttackableRats.length);
        RobotInfo r;
        for (int i = MapData.cachedAttackableRats.length; --i >= 0; ) {
            if (i < MapData.cachedAttackableRatsPointer) break;
            r = MapData.cachedAttackableRats[i];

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

    static RobotInfo compare(RobotInfo A, RobotInfo B) {
        if (A == null)
            return B;
        if (B == null)
            return A;

        if (A.getCarryingRobot() != null
            && A.getCarryingRobot().getTeam() == Robot.team)
            return A;
        if (B.getCarryingRobot() != null
            && B.getCarryingRobot().getTeam() == Robot.team)
            return B;

        if (A.getHealth() < B.getHealth())
            return A;
        return B;
    }

    static void updateEnemy(MapLocation me) throws GameActionException {
        enemy = null;
        ratKing = null;

        int minDist = Constants.INF;

        RobotInfo r;
        MapLocation loc;
        int d;
//        for (RobotInfo r : MapData.cachedAttackableEnemies) {
        for (int i = MapData.cachedAttackableRats.length; --i >= 0; ) {
            if (i < MapData.cachedAttackableRatsPointer) break;
            r = MapData.cachedAttackableRats[i];
            loc = MapData.cachedAttackableRats[i].getLocation();

            if (r.getType().isRatKingType()) {
                ratKing = loc;
                continue;
            }

            d = me.distanceSquaredTo(loc);
            if (enemy == null || d < minDist) {
                enemy = loc;
                minDist = d;
            }
        }
    }

    static MapLocation getCat() throws GameActionException {
        if (MapData.cachedAttackableRats.length > 0) {
            return MapData.cachedAttackableRats[0].getLocation();
        }
        return null;
    }

    static MapLocation findWall(MapLocation me) throws GameActionException {
        MapLocation wall = MapData.getClosestWall(me);
        if (wall != null)
            return wall;

        int minDist = Constants.INF;
        MapLocation cWall = null;

        MapInfo info;
        MapLocation loc;
        int d;
        MapData.cachedMapInfos = Robot.rc.senseNearbyMapInfos();
        for (int i = MapData.cachedMapInfos.length; --i >= 0; ) {
            info = MapData.cachedMapInfos[i];
            if (info.isPassable())
                continue;

            loc = info.getMapLocation();
            d = me.distanceSquaredTo(loc);
            if (cWall == null || d < minDist) {
                cWall = loc;
                minDist = d;
            }
        }

        return cWall;
    }

    static boolean isAligned(MapLocation me, MapLocation target) {
        int dx = target.x - me.x;
        int dy = target.y - me.y;

        if (dx == 0 || dy == 0)
            return true;
        return Math.abs(dx) == Math.abs(dy);
    }

    static boolean isAlignedRatKing(MapLocation me, MapLocation center) {
        if (center == null)
            return false;

        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                if (isAligned(me,
                    new MapLocation(center.x + dx, center.y + dy)))
                    return true;
            }
        }
        return false;
    }
}
