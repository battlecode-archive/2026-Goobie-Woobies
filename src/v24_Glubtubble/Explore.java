package v24_Glubtubble;

import battlecode.common.*;

public class Explore {
    static RobotController rc;
    static MapLocation earlyExploreTarget;
    static MapLocation exploreTarget;
    static int targetsExplored = 0;
    static Direction exploreDir = null;
    static MapLocation closestMine = null;
    static int closestMineDist = Constants.INF;

    static final Direction[] directions = Direction.values();

    static void init() throws GameActionException {
        rc = Robot.rc;
        getExploreDir();
    }

    static void getExploreDir() throws GameActionException {
        MapLocation ratKing = CommsArray.getClosestVisibleRatKing(rc.getLocation());
        if (ratKing != null) {
            assignExploreDir(ratKing.directionTo(rc.getLocation()));
        } else {
            assignExploreDir(directions[(int) (Math.random() * 8)]);
        }
    }

    static MapLocation getEarlySymTarget() {
        if (Robot.turnCount == 0 && rc.getRoundNum() < 5) {
            MapLocation symmetryTarget = SymmetryManager.getTarget();
            if (symmetryTarget != null) {
                Debug.addIndicatorString("explore sym: " + symmetryTarget + " ");
                targetsExplored++;
                return symmetryTarget;
            }
        }
        return null;
    }

    static void assignExploreDir(Direction dir) {
        exploreDir = dir;
        int diffX = Constants.INF, diffY = Constants.INF;
        if (dir.dx > 0)
            diffX = Robot.W - rc.getLocation().x - 1;
        else if (dir.dx < 0)
            diffX = rc.getLocation().x;
        if (dir.dy > 0)
            diffY = Robot.H - rc.getLocation().y - 1;
        else if (dir.dy < 0)
            diffY = rc.getLocation().y;
        int diff = diffX;
        if (diffY < diffX)
            diff = diffY;
        exploreTarget = rc.getLocation().translate(diff * dir.dx, diff * dir.dy);
    }

    static void checkDirection() {
        if (!movingOutOfMap(exploreDir))
            return;

        Direction[] possibleDirs = new Direction[8];
        int cont = 0;
        Direction d = exploreDir.rotateLeft().rotateLeft();
        if (!movingOutOfMap(d))
            possibleDirs[cont++] = d;
        d = d.rotateLeft();
        if (!movingOutOfMap(d))
            possibleDirs[cont++] = d;
        d = d.rotateLeft();
        if (!movingOutOfMap(d))
            possibleDirs[cont++] = d;
        d = d.rotateLeft();
        if (!movingOutOfMap(d))
            possibleDirs[cont++] = d;
        d = d.rotateLeft();
        if (!movingOutOfMap(d))
            possibleDirs[cont++] = d;
        if (cont == 0) {
            d = d.rotateLeft();
            if (!movingOutOfMap(d))
                possibleDirs[cont++] = d;
            d = d.rotateLeft();
            d = d.rotateLeft();
            if (!movingOutOfMap(d))
                possibleDirs[cont++] = d;
        }

        int randomDir = (int) (Math.random() * cont);

        assignExploreDir(possibleDirs[randomDir]);

    }

    static MapLocation getExploreTarget() throws GameActionException {
        if (earlyExploreTarget != null) {
            return earlyExploreTarget;
        }

        checkDirection();
        if (exploreTarget == null) {
            if (exploreDir != null) {
                assignExploreDir(exploreDir);
            } else {
                getExploreDir();
            }
            targetsExplored++;
        }
        return exploreTarget;
    }

    // static MapLocation getExploitTarget() {
    // return MapData.getClosestNonBlacklistedCheeseMine(rc.getLocation());
    // }

    static boolean shouldExploitOverExplore() throws GameActionException {
        // TODO: figure out a smarter condition
        // return CommsArray.isSymmetryGloballyKnown() && Robot.rc.getRoundNum() > 100;
        return targetsExplored > 0 && Robot.rc.getRoundNum() > (Robot.W + Robot.H) * 0.75
                && MapData.getClosestNonBlacklistedCheeseMine(rc.getLocation()) != null;
    }

    static boolean movingOutOfMap(Direction dir) {
        try {
            MapLocation loc = rc.getLocation().add(dir);
            if (!rc.onTheMap(loc)) {
                return true;
            }
            loc = loc.add(dir);
            if (!rc.onTheMap(loc)) {
                return true;
            }
            loc = loc.add(dir);
            if (!rc.onTheMap(loc)) {
                return true;
            }
            loc = loc.add(dir);
            if (rc.canSenseLocation(loc) && !rc.onTheMap(loc)) {
                return true;
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return false;
    }

    static void updateExploreTarget() {
        if (earlyExploreTarget != null) {
            if (MapData.hasSeen(earlyExploreTarget)) {
                Debug.println("cleared earlyExploreTarget");
                earlyExploreTarget = null;
            }
        }

        if (exploreTarget != null) {
            if (MapData.hasSeen(exploreTarget)) {
                exploreTarget = null;
            }
        }
    }

    static void updateClosestMineTarget() throws GameActionException {
        MapLocation me = Robot.rc.getLocation();
        int now = Robot.rc.getRoundNum();

        MapLocation[] kings = CommsArray.getRatKings();
        // If we can sense our current target mine, we've arrived — blacklist it
        if (closestMine != null && (me.distanceSquaredTo(closestMine) <= 4 || MapData.hasRatKing(closestMine, kings))) {
            MapData.blacklistCheeseMineForExploration(closestMine);
        }

        // Find the closest non-blacklisted mine
        closestMine = null;
        closestMineDist = Constants.INF;

        MapData.knownCheeseMines.updateIterable();
        for (int i = 0; i < MapData.knownCheeseMines.size; i++) {
            MapLocation loc = MapData.knownCheeseMines.locs[i];
            if (loc == null)
                continue;
            if (MapData.hasRatKing(loc, kings))
                continue;

            Integer until = MapData.exploreBlacklistCheeseMines.get(loc);
            if (until != null) {
                if (until > now)
                    continue;
                MapData.exploreBlacklistCheeseMines.remove(loc);
            }

            int d = me.distanceSquaredTo(loc);
            if (closestMine == null || d < closestMineDist) {
                closestMine = loc;
                closestMineDist = d;
            }
        }
    }
}
