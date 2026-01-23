package EXPERIMENTAL_v35_Pathfinder;

import battlecode.common.*;

public class MicroManager {
    static final int MAX_SENSED_CATS = 10;

    static RobotController rc;
    static int myRange;
    static boolean alwaysInRange = false;
    static MicroInfo[] microInfo;
    static Direction[] dirs = Direction.values();
    static int rangeExtended = 8;
    static RobotInfo[] sensedCats = new RobotInfo[MAX_SENSED_CATS];
    static int sensedCatsIdx = 0;

    static boolean hurt() {
        return rc.getHealth() <= Constants.HURT_HP;
    }

    static void init() {
        rc = Robot.rc;
        myRange = GameConstants.ATTACK_DISTANCE_SQUARED;
    }

    static boolean doMicro() throws GameActionException {
        if (!rc.isMovementReady())
            return false;

        if (rc.senseNearbyRobots(Robot.visionRadiusSquared, Robot.opponent).length == 0 && CommsSqueak.enemies.size == 0)
            return false;

        alwaysInRange = !rc.isActionReady() || rc.getCarrying() != null;

        MicroInfo bestMicro = microInfo[8];

        for (int i = 8; i >= 0; --i) {
            if (microInfo[i].isBetter(bestMicro))
                bestMicro = microInfo[i];
        }
        Debug.addIndicatorString("best micro: " + bestMicro.dir);

        if (rc.canTurn())
            rc.turn(rc.getLocation().directionTo(bestMicro.closestEnemy));

        if (bestMicro.dir == Direction.CENTER) {
            MapLocation myLoc = rc.getLocation();
            Direction myDir = rc.getDirection();
            MapLocation l1 = myLoc.add(myDir);
            MapLocation l2 = myLoc.add(myDir.rotateLeft());
            MapLocation l3 = myLoc.add(myDir.rotateRight());
            return (rc.onTheMap(l1) && rc.sensePassability(l1)) || (rc.onTheMap(l2) && rc.sensePassability(l2))
                    || (rc.onTheMap(l3) && rc.sensePassability(l3));
        }

        if (rc.canMove(bestMicro.dir)) {
            rc.move(bestMicro.dir);
            return true;
        }

        return false;
    }

    static void computeMicroArray() throws GameActionException {
        RobotInfo[] robots = rc.senseNearbyRobots(Robot.visionRadiusSquared);
        sensedCatsIdx = 0;
        microInfo = new MicroInfo[9];
        for (int i = 0; i < 9; i++)
            microInfo[i] = new MicroInfo(dirs[i]);

        for (RobotInfo r : robots) {
            if (r.getTeam() == Robot.team)
                continue;
            if (r.getType().isCatType())
                sensedCats[sensedCatsIdx++] = r;

            microInfo[0].updateEnemy(r);
            microInfo[1].updateEnemy(r);
            microInfo[2].updateEnemy(r);
            microInfo[3].updateEnemy(r);
            microInfo[4].updateEnemy(r);
            microInfo[5].updateEnemy(r);
            microInfo[6].updateEnemy(r);
            microInfo[7].updateEnemy(r);
            microInfo[8].updateEnemy(r);
        }

        CommsSqueak.enemies.updateIterable();
        for (int i = 0; i < CommsSqueak.enemies.size; i++) {
            MapLocation r = CommsSqueak.enemies.locs[i];
            microInfo[0].updateLoc(r);
            microInfo[1].updateLoc(r);
            microInfo[2].updateLoc(r);
            microInfo[3].updateLoc(r);
            microInfo[4].updateLoc(r);
            microInfo[5].updateLoc(r);
            microInfo[6].updateLoc(r);
            microInfo[7].updateLoc(r);
            microInfo[8].updateLoc(r);
        }

        if (robots.length == 0 && CommsSqueak.enemies.size == 0)
            return;

        robots = rc.senseNearbyRobots(Robot.visionRadiusSquared, Robot.team);
        for (RobotInfo r : robots) {
            microInfo[0].updateAlly(r);
            microInfo[1].updateAlly(r);
            microInfo[2].updateAlly(r);
            microInfo[3].updateAlly(r);
            microInfo[4].updateAlly(r);
            microInfo[5].updateAlly(r);
            microInfo[6].updateAlly(r);
            microInfo[7].updateAlly(r);
            microInfo[8].updateAlly(r);
        }

        microInfo[0].checkIfInCatExclusionZone();
        microInfo[1].checkIfInCatExclusionZone();
        microInfo[2].checkIfInCatExclusionZone();
        microInfo[3].checkIfInCatExclusionZone();
        microInfo[4].checkIfInCatExclusionZone();
        microInfo[5].checkIfInCatExclusionZone();
        microInfo[6].checkIfInCatExclusionZone();
        microInfo[7].checkIfInCatExclusionZone();
        microInfo[8].checkIfInCatExclusionZone();

//        for (MicroInfo info : microInfo) {
//            int safe = info.safe();
//            Debug.setIndicatorDot(info.loc, (int)(-Math.max(-5, safe) / 5.0 * 255), (int)(Math.min(5, safe) / 5.0 * 255), 0);
//        }
    }

    static class MicroInfo {
        Direction dir;
        MapLocation loc;
        int minDistToEnemy = Constants.INF;
        MapLocation closestEnemy;
        boolean ratNapThreat = false;
        boolean catInRange = false;
        boolean inCatExclusionZone = false;
        int enemiesInRange = 0;
        int enemiesInMoveRange = 0;
        int alliesDist2 = 1 + CommsSqueak.allies2;
        int alliesDist5 = 1 + CommsSqueak.allies5;

        boolean canMove = true;

        MicroInfo(Direction dir) {
            this.dir = dir;
            this.loc = rc.getLocation().add(dir);
            if (dir != Direction.CENTER && !rc.canMove(dir))
                canMove = false;
        }

        void updateEnemy(RobotInfo r) {
            int dist = r.location.distanceSquaredTo(loc);
            if (dist < minDistToEnemy) {
                minDistToEnemy = dist;
                closestEnemy = r.location;
            }
            if (dist <= myRange)
                ++enemiesInRange;
            if (dist <= rangeExtended) {
                ++enemiesInMoveRange;
                if (r.getType().isCatType()) {
                    catInRange = true;
                }
            }
        }

        void updateLoc(MapLocation r) {
            int dist = r.distanceSquaredTo(loc);
            if (dist < minDistToEnemy) {
                minDistToEnemy = dist;
                closestEnemy = r;
            }
            if (dist <= myRange)
                ++enemiesInRange;
            if (dist <= rangeExtended)
                ++enemiesInMoveRange;
        }

        void updateAlly(RobotInfo r) {
            int dist = r.getLocation().distanceSquaredTo(loc);
            if (dist <= myRange)
                ++alliesDist2;
            if (dist <= rangeExtended)
                ++alliesDist5;
        }

        int safe() {
            int score = 0;
            if (!canMove)
                score -= 5;
            if (inCatExclusionZone)
                score -= 2;
//            if (catInRange)
//                score -= 1;
//            if (alliesDist2 <= 1 && enemiesInRange > 1)
//                return 0;
//            if (enemiesInRange > 2)
//                return 0;
            if (alliesDist2 > enemiesInRange)
                score += 1;
            if (enemiesInMoveRange > alliesDist5)
                score += 1;
            return score;
        }

        boolean inRange() {
            if (alwaysInRange)
                return true;
            return minDistToEnemy <= myRange;
        }

        // M is current best micro
        boolean isBetter(MicroInfo M) {
            if (safe() > M.safe())
                return true;
            if (safe() < M.safe())
                return false;

            if (inRange() && !M.inRange())
                return true;
            if (!inRange() && M.inRange())
                return false;

            if (!inRange()) {
                if (minDistToEnemy < M.minDistToEnemy)
                    return true;
                if (minDistToEnemy > M.minDistToEnemy)
                    return false;
            }

            if (enemiesInRange < M.enemiesInRange)
                return true;
            if (enemiesInRange > M.enemiesInRange)
                return false;

            if (enemiesInMoveRange < M.enemiesInMoveRange)
                return true;
            if (enemiesInMoveRange > M.enemiesInMoveRange)
                return false;

            if (minDistToEnemy < M.minDistToEnemy)
                return true;
            if (minDistToEnemy > M.minDistToEnemy)
                return false;

            if (dir == Direction.CENTER)
                return true;
            if (M.dir == Direction.CENTER)
                return false;

            return true;
        }

        void checkIfInCatExclusionZone() {
            for (int i = 0; i < sensedCatsIdx; i++) {
                // Maybe change vision angle to CAT instead of BABY_RAT?
                if (sensedCats[i].location.isWithinDistanceSquared(loc, UnitType.CAT.visionConeRadiusSquared, sensedCats[i].direction, UnitType.CAT.visionConeAngle, true)) {
                    inCatExclusionZone = true;
                    return;
                }
            }
            inCatExclusionZone = false;
        }

        void checkIfInCatExclusionZoneB() {
            for (int i = 0; i < sensedCatsIdx; i++) {
                RobotInfo cat = sensedCats[i];
                int deltaX = loc.x - cat.location.x;
                int deltaY = loc.y - cat.location.y;

                inCatExclusionZone = switch (cat.direction) {
                    case NORTH -> deltaX >= 0 && deltaX <= 1 && deltaY >= 0 && deltaY <= 3;
                    case SOUTH -> deltaX >= 0 && deltaX <= 1 && deltaY >= -2 && deltaY <= 0;
                    case EAST -> deltaX >= 0 && deltaX <= 3 && deltaY >= 0 && deltaY <= 1;
                    case WEST -> deltaX >= -3 && deltaX <= 0 && deltaY >= 0 && deltaY <= 1;
                    case NORTHEAST -> deltaX >= 1 && deltaX <= 3 && deltaY >= 1 && deltaY <= 3;
                    case SOUTHEAST -> deltaX >= 1 && deltaX <= 3 && deltaY >= -2 && deltaY <= 0;
                    case SOUTHWEST -> deltaX >= -2 && deltaX <= 0 && deltaY >= -2 && deltaY <= 0;
                    case NORTHWEST -> deltaX >= -2 && deltaX <= 0 && deltaY >= 1 && deltaY <= 3;
                    default -> false;
                };

                if (inCatExclusionZone) return;
            }
        }
    }
}
