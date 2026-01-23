package bot2;

import battlecode.common.*;

public class Util {
    static int locationToInt(MapLocation loc) {
        return (loc.x << 6) | loc.y;
    }

    static MapLocation intToLocation(int encoded) {
        int y = encoded & 0x3F;
        int x = (encoded >> 6) & 0x3F;
        if (x >= 60 || y >= 60) {
            return null;
        }
        return new MapLocation(x, y);
    }

    static int locationToInt3x3(MapLocation loc) {
        int blockX = loc.x / 3;
        int blockY = loc.y / 3;

        int blocksWide = (Robot.W + 2) / 3;

        return blockY * blocksWide + blockX;
    }

    static MapLocation intToLocation3x3(int code) {
        int blocksWide = (Robot.W + 2) / 3;

        int blockX = code % blocksWide;
        int blockY = code / blocksWide;

        int x = blockX * 3 + 1;
        int y = blockY * 3 + 1;

        if (x >= Robot.W)
            x = Robot.W - 1;
        if (y >= Robot.H)
            y = Robot.H - 1;

        return new MapLocation(x, y);
    }

    static MapLocation getClosestEnemy(RobotInfo[] robots) {
        MapLocation target = null;
        MapLocation me = Robot.rc.getLocation();
        int minDist = Constants.INF;

        for (RobotInfo r : robots) {
            MapLocation rloc = r.getLocation();
            int dist = me.distanceSquaredTo(rloc);
            if (target == null || dist < minDist) {
                target = rloc;
                minDist = dist;
            }
        }

        return target;
    }
}
