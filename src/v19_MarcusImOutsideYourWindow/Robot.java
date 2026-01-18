package v19_MarcusImOutsideYourWindow;

import battlecode.common.*;

import java.util.Random;

public abstract class Robot {
    public static final Random RNG = new Random(6767);
    public static final Direction[] DIRECTIONS = {
        Direction.NORTH,
        Direction.NORTHEAST,
        Direction.EAST,
        Direction.SOUTHEAST,
        Direction.SOUTH,
        Direction.SOUTHWEST,
        Direction.WEST,
        Direction.NORTHWEST,
    };

    /**
     * Enumeration of buildable objects in the game.
     */
    public enum Buildable {
        BABY_RAT,
        RAT_TRAP,
        CAT_TRAP
    }

    public static RobotController rc;
    public static int ID;
    public static int turnCount = 0;
    public static int H, W;
    public static Team team;
    public static Team opponent;
    public static int visionRadiusSquared;
    public static int visionAngle;
    public static MapLocation centerLoc;
    public static MapLocation helpTarget;

    public static boolean clockwisePriority = true;

    public static int estimatedMinRats;
    public static int estimatedMaxRats;

    public Integer spawnerRatKingIndex = null;


    Robot(RobotController rc) throws GameActionException {
        Robot.rc = rc;
        ID = rc.getID();
        H = rc.getMapHeight();
        W = rc.getMapWidth();
        team = rc.getTeam();
        opponent = team.opponent();
        visionRadiusSquared = rc.getType().visionConeRadiusSquared;
        visionAngle = rc.getType().getVisionAngle();
        centerLoc = new MapLocation(W / 2, H / 2);

        MapData.init();
        Pathfinding.init();
        CommsArray.init();
    }

    public void generalBeforeTurn() throws GameActionException {
        if (rc.getType().isRatKingType()) {
            if (CommsArray.isCheeseMinesInitialized()) {
                CommsArray.readCheeseMinesFromSharedArray();
            }
        } else {
            CommsArray.readCheeseMinesFromSharedArray();
        }
        CommsArray.checkForRewriteAndResetPointer();

        calculateRatCountRange();
    }

    public void generalAfterTurn() throws GameActionException {
        // Re-read cheese mines after rewrite with spare bytecode
        int spareBytecode = Clock.getBytecodesLeft() - 500;
        if (spareBytecode > 1000 && CommsArray.isCheeseMinesRewritten()) {
            CommsArray.rereadCheeseMinesAfterRewrite(spareBytecode);
        }

        Debug.addIndicatorString("c: " + rc.getRawCheese());
        Debug.flush();
    }

    public void run() {
        while (true) {
            try {
                Debug.startBytecodeCheck();
                Debug.init();
                generalBeforeTurn();
                beforeTurn();
                turn();
                afterTurn();
                generalAfterTurn();

                Debug.checkBytecode();
            } catch (GameActionException e) {
                Debug.println("GameActionException");
                e.printStackTrace();
            } catch (Exception e) {
                Debug.println("Exception");
                e.printStackTrace();
            } finally {
                turnCount++;
                Clock.yield();
            }
        }
    }

    abstract void beforeTurn() throws GameActionException;

    abstract void afterTurn() throws GameActionException;

    abstract void turn() throws GameActionException;

    private void calculateRatCountRange() {
        int currentCost = rc.getCurrentRatCost();
        int costIncrement = (currentCost - 10) / 10;
        estimatedMinRats = costIncrement * 4;
        estimatedMaxRats = estimatedMinRats + 3;
    }
}
