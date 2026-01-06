package v01_JohnBattlecode;

import java.util.Random;

import battlecode.common.Direction;
import battlecode.common.GameActionException;
import battlecode.common.MapLocation;
import battlecode.common.RobotController;
import battlecode.common.Team;

public abstract class Robot {
    public static final Random rng = new Random(6147);
    public static final Direction[] directions = {
            Direction.NORTH,
            Direction.NORTHEAST,
            Direction.EAST,
            Direction.SOUTHEAST,
            Direction.SOUTH,
            Direction.SOUTHWEST,
            Direction.WEST,
            Direction.NORTHWEST,
    };
    public static String indicatorString = ""; // append to this through the turn
    public static int turnCount = 0;
    public static RobotController rc;
    public static int H, W;
    public static Team opponent;
    public static Team team;
    public static int visionRadiusSquared;
    public static int visionAngle;

    public static MapLocation centerLoc;

    public static Explore explore;

    public Robot(RobotController rc) {
        Robot.rc = rc;
        H = rc.getMapHeight();
        W = rc.getMapWidth();
        team = rc.getTeam();
        opponent = team.opponent();
        visionRadiusSquared = rc.getType().visionConeRadiusSquared;
        visionAngle = rc.getType().getVisionAngle();

        centerLoc = new MapLocation(W / 2, H / 2);

        explore = new Explore();
    }

    public void generalBeforeTurn() throws GameActionException {
        indicatorString = "";
        explore.mapData.fill();
    }

    public void generalAfterTurn() throws GameActionException {
        rc.setIndicatorString(indicatorString);
    }

    public abstract void beforeTurn() throws GameActionException;

    public abstract void afterTurn() throws GameActionException;

    public abstract void runTurn() throws GameActionException;
}
