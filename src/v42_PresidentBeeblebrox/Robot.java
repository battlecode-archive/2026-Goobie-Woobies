package v42_PresidentBeeblebrox;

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

    public int avg;

    static boolean right;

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
        right = rc.getID() % 2 == 0;

        avg = 0;

        Debug.printBytecode("BEFORE INIT", Debug.CHECK_BYTECODE_ID);
        MapData.init();
        CommsArray.init();
        Debug.printBytecode("AFTER INIT", Debug.CHECK_BYTECODE_ID);
    }

    public void generalBeforeTurn() throws GameActionException {
        Debug.printBytecode("BEFORE GENERAL TURN", Debug.CHECK_BYTECODE_ID);
        Debug.printBytecode("BEFORE REWRITE ARRAY", Debug.CHECK_BYTECODE_ID);
        CommsArray.checkForRewriteAndResetPointer();
        Debug.printBytecode("AFTER REWRITE ARRAY", Debug.CHECK_BYTECODE_ID);
        CommsArray.updateLivingRatKings();

        if (rc.getType().isRatKingType()) {
            if (CommsArray.isCheeseMinesInitialized()) {
                CommsArray.readCheeseMinesFromSharedArray();
            }
        } else {
            Debug.printBytecode("BEFORE CHEESE SHARED ARRAY", Debug.CHECK_BYTECODE_ID);
            CommsArray.readCheeseMinesFromSharedArray();
            Debug.printBytecode("AFTER CHEESE SHARED ARRAY", Debug.CHECK_BYTECODE_ID);
        }

        CommsArray.syncSymmetryFromGlobalArray();
        calculateRatCountRange();
        Debug.printBytecode("AFTER GENERAL TURN", Debug.CHECK_BYTECODE_ID);
    }

    public void generalAfterTurn() throws GameActionException {
        // Re-read cheese mines after rewrite with spare bytecode
        int spareBytecode = Clock.getBytecodesLeft() - 500;
        if (spareBytecode > 1000 && CommsArray.isCheeseMinesRewritten()) {
            CommsArray.rereadCheeseMinesAfterRewrite(spareBytecode);
        }

        avg += UnitType.BABY_RAT.bytecodeLimit - Clock.getBytecodesLeft();

        Debug.addIndicatorString("Avg BC: " + (avg / (turnCount + 1)));

        Debug.addIndicatorString("c: " + rc.getRawCheese());
        Debug.flush();
    }

    public void runOneTurn() throws GameActionException {
        generalBeforeTurn();
        beforeTurn();
        turn();
        afterTurn();
        generalAfterTurn();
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
