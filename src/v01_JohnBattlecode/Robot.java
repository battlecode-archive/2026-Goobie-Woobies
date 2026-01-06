package v01_JohnBattlecode;

import java.util.Random;

import battlecode.common.Direction;
import battlecode.common.GameActionException;
import battlecode.common.MapLocation;
import battlecode.common.RobotController;
import battlecode.common.Team;

public abstract class Robot {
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
    static String indicatorString = ""; // append to this through the turn
    static int turnCount = 0;
    static RobotController rc;
    static int H, W;
    static Team opponent;
    static Team team;
    static int visionRadiusSquared;
    static int visionAngle;

    static MapLocation centerLoc;

    static Explore explore;
    static CommsKing commsking;

    Robot(RobotController rc) throws GameActionException {
        Robot.rc = rc;
        H = rc.getMapHeight();
        W = rc.getMapWidth();
        team = rc.getTeam();
        opponent = team.opponent();
        visionRadiusSquared = rc.getType().visionConeRadiusSquared;
        visionAngle = rc.getType().getVisionAngle();

        centerLoc = new MapLocation(W / 2, H / 2);

        explore = new Explore();
        commsking = new CommsKing();
    }

    void generalBeforeTurn() throws GameActionException {
        indicatorString = "";
        explore.mapData.fill();
    }

    void generalAfterTurn() throws GameActionException {
        rc.setIndicatorString(indicatorString);
    }

    abstract void beforeTurn() throws GameActionException;

    abstract void afterTurn() throws GameActionException;

    abstract void runTurn() throws GameActionException;

    static void write(int index, int value) throws GameActionException {
        rc.writeSharedArray(index, value);
    }
}
