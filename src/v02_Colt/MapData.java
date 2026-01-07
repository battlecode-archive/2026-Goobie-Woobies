package v02_Colt;

import battlecode.common.GameActionException;
import battlecode.common.MapInfo;
import battlecode.common.MapLocation;
import battlecode.common.RobotController;

public class MapData {
    RobotController rc;
    int[][] map;

    MapData(RobotController rc, int width, int height) {
        this.rc = rc;
        map = new int[width][height];
    }

    final static int SEEN_BIT = 1;
    final static int CHEESE_MINE_BIT = 2;

    public void fill() throws GameActionException {
        MapInfo[] locs = rc.senseNearbyMapInfos();
        for (MapInfo mi : locs) {
            MapLocation mloc = mi.getMapLocation();
            int x = mloc.x;
            int y = mloc.y;
            map[x][y] |= SEEN_BIT; // Set the seen bit

            int cm = map[x][y] & CHEESE_MINE_BIT; // Grab the cheese mine bit value
            if (mi.hasCheeseMine() && cm == 0) {
                map[x][y] |= CHEESE_MINE_BIT; // Set the cheese mine bit
            }
        }
    }

    public boolean visited(int x, int y) {
        return (map[x][y] & SEEN_BIT) == SEEN_BIT;
    }

    public void debugBits(int x, int y) {
        int value = map[x][y];

        System.out.println("Debug for location (" + x + ", " + y + "):");
        System.out.println("Raw Value: " + value);
        System.out.println("Seen Bit: " + ((value & SEEN_BIT) == SEEN_BIT ? "TRUE" : "FALSE"));
        System.out.println("Cheese Mine Bit: " + ((value & CHEESE_MINE_BIT) == CHEESE_MINE_BIT ? "TRUE" : "FALSE"));
    }
}
