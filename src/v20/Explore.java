package v20;

import battlecode.common.Direction;
import battlecode.common.GameActionException;
import battlecode.common.MapLocation;
import battlecode.common.RobotController;

public class Explore {
    RobotController rc;
    MapLocation exploreTarget;
    Direction exploreDir = null;

    static final Direction[] directions = Direction.values();

    Explore() throws GameActionException {
        this.rc = Robot.rc;
        getExploreDir();
    }

    void getExploreDir() throws GameActionException {
        // TODO: Change this to visible ratking
        MapLocation ratKing = Robot.rkManager.getClosestRatKing(rc.getLocation());
        if (ratKing != null) {
            assignExploreDir(ratKing.directionTo(rc.getLocation()));
        } else {
            assignExploreDir(directions[(int) (Math.random() * 8)]);
        }
    }

    MapLocation getExploreTarget() {
        checkDirection();
        return exploreTarget;
    }

    void assignExploreDir(Direction dir) {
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

    void checkDirection() {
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

    boolean movingOutOfMap(Direction dir) {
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
