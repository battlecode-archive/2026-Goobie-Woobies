package bot2;

import battlecode.common.*;
import bot2.Fast.FastIterableLocSet;

public class MapData {
    static int[][] map;

    static void init() {
        map = new int[Robot.W][Robot.H];
    }

    static FastIterableLocSet mines = new FastIterableLocSet();
    static int closestMineDist;
    static MapLocation closestMine;
    static MapLocation prevClosestMine;

    final static int SEEN_BIT = 1;
    final static int CHEESE_MINE_BIT = 2;
    final static int WALL_BIT = 3;

    static void update() throws GameActionException {
        MapInfo[] infos = Robot.rc.senseNearbyMapInfos();
        for (MapInfo info : infos) {
            MapLocation loc = info.getMapLocation();
            int x = loc.x;
            int y = loc.y;
            map[x][y] |= SEEN_BIT;

            int cm = map[x][y] & CHEESE_MINE_BIT;
            if (info.hasCheeseMine() && cm == 0) {
                map[x][y] |= CHEESE_MINE_BIT;
                mines.add(loc);
                mines.updateIterable();
            }

            if (info.isWall())
                map[x][y] |= WALL_BIT;
        }

    }

    static void updateClosestMine() throws GameActionException {
        checkCurrentMine();

        MapLocation me = Robot.rc.getLocation();
        if (closestMine != null)
            closestMineDist = me.distanceSquaredTo(closestMine);

        MapInfo[] infos = Robot.rc.senseNearbyMapInfos(Robot.visionRadiusSquared);

        for (MapInfo info : infos) {
            if (!info.hasCheeseMine())
                continue;

            MapLocation loc = info.getMapLocation();
            int d = me.distanceSquaredTo(loc);

            if (closestMine == null) {
                closestMine = loc;
                closestMineDist = d;
                continue;
            }

            if (d < closestMineDist) {
                closestMine = loc;
                closestMineDist = d;
            }
        }

        if (closestMine == null)
            closestMine = prevClosestMine;
    }

    static void checkCurrentMine() {
        prevClosestMine = closestMine;
        closestMine = null;
        if (prevClosestMine == null)
            return;
        if (!Robot.rc.canSenseLocation(prevClosestMine))
            return;
        prevClosestMine = null;
    }

    static boolean hasSeen(int x, int y) {
        return (map[x][y] & SEEN_BIT) == SEEN_BIT;
    }

    static boolean hasSeen(MapLocation loc) {
        return hasSeen(loc.x, loc.y);
    }

    static boolean isWall(int x, int y) {
        return (map[x][y] & WALL_BIT) == WALL_BIT;
    }

    static boolean isWall(MapLocation loc) {
        return isWall(loc.x, loc.y);
    }

    static void debugBits(int x, int y) {
        int value = map[x][y];
        Debug.println("Persistent @ (" + x + "," + y + "): seen=" + ((value & SEEN_BIT) != 0) +
                " cheese=" + ((value & CHEESE_MINE_BIT) != 0) + " wall=" + ((value & WALL_BIT) != 0));
    }
}
