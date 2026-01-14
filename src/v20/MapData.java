package v20;

import battlecode.common.GameActionException;
import battlecode.common.MapInfo;
import battlecode.common.MapLocation;

public class MapData {
    static int[][] map;

    static void init() {
        map = new int[Robot.W][Robot.H];
    }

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
            }

            if (info.isWall())
                map[x][y] |= WALL_BIT;
        }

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
