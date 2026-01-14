package v01;

import java.util.Random;

import battlecode.common.Direction;
import battlecode.common.GameActionException;
import battlecode.common.MapLocation;
import battlecode.common.RobotController;
import battlecode.common.Team;

public abstract class Robot {
    enum Buildable {
        BABY_RAT,
        RAT_TRAP,
        CAT_TRAP
    }

    static final Random rng = new Random(6147);
    static final Direction[] directions = {
            Direction.NORTH,
            Direction.NORTHEAST,
            Direction.EAST,
            Direction.SOUTHEAST,
            Direction.SOUTH,
            Direction.SOUTHWEST,
            Direction.WEST,
            Direction.NORTHWEST,
    };

    static RobotController rc;
    static int H, W;
    static Team opponent;
    static Team team;
    static int visionRadiusSquared;
    static int visionAngle;
    static MapLocation centerLoc;

    static RatKingManager rkManager;
    static Pathfinding pathfinding;
    static Explore explore;

    Robot(RobotController rc) throws GameActionException {
        Robot.rc = rc;
        H = rc.getMapHeight();
        W = rc.getMapWidth();
        team = rc.getTeam();
        opponent = team.opponent();
        visionRadiusSquared = rc.getType().visionConeRadiusSquared;
        visionAngle = rc.getType().visionConeAngle;
        centerLoc = new MapLocation(W / 2, H / 2);

        rkManager = new RatKingManager();
        pathfinding = new Pathfinding();
        explore = new Explore();

        MapData.init();
    }

    abstract void startTurn() throws GameActionException;

    abstract void endTurn() throws GameActionException;

    abstract void runTurn() throws GameActionException;
}
