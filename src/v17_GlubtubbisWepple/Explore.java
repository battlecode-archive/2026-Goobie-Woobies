package v17_GlubtubbisWepple;

import battlecode.common.*;

public class Explore {
    static RobotController rc;
    static MapLocation exploreTarget;
    static Direction exploreDir = null;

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

    static MapLocation getExploreTarget() {
        checkDirection();
        return exploreTarget;
    }

    static MapLocation getExploitTarget() {
        return MapData.getClosestNonBlacklistedCheeseMine(rc.getLocation());
    }

    static boolean shouldExploitOverExplore() throws GameActionException {
        // TODO: figure out a smarter condition
//        return CommsArray.isSymmetryGloballyKnown() && Robot.rc.getRoundNum() > 100;
        return MapData.getClosestNonBlacklistedCheeseMine(rc.getLocation()) != null;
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
}
