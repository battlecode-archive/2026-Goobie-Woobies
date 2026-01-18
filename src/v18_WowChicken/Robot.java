package v18_WowChicken;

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

    protected MapLocation exploreTarget;
    protected boolean useDenseExploration = false;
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

    protected Random getSeededRNG() {
        long seed = (long) rc.getID() * 10000L + rc.getRoundNum();
        return new Random(seed);
    }

    // protected MapLocation chooseSparseExploreTarget(MapLocation myLoc) throws
    // GameActionException {
    // if (turnCount == 0 && rc.getRoundNum() < 5) {
    // MapLocation symmetryTarget = SymmetryManager.getTarget();
    // if (symmetryTarget != null) {
    // Debug.addIndicatorString("explore sym: " + symmetryTarget + " ");
    // return symmetryTarget;
    // }
    // }
    //
    // MapLocation closestCheeseMine =
    // MapData.getClosestNonBlacklistedCheeseMine(myLoc);
    // if (closestCheeseMine != null) {
    // // DEBUG: Verify the selected location actually has a cheese mine
    // if (!MapData.hasCheeseMine(closestCheeseMine)) {
    // Debug.println("ERROR: Selected cheese mine location " + closestCheeseMine
    // + " but hasCheeseMine() returns false!");
    // if (Debug.FAIL_FAST) {
    // throw new IllegalStateException("Selected cheese mine location " +
    // closestCheeseMine);
    // }
    // }
    // // Debug.addIndicatorString("explore cm: " + closestCheeseMine + " ");
    // // Debug.println("explore: cheese mine: " + closestCheeseMine);
    // // Blacklist when selected as explore target to prevent multiple rats from
    // // selecting same location
    // MapData.blacklistCheeseMineForExploration(closestCheeseMine);
    // return closestCheeseMine;
    // }
    //
    // // Fall back to random exploration if no symmetry/mine targets available.
    // // Use a per-robot seeded RNG and enforce minimum distance so we don't just
    // // jitter locally.
    // Random rng = getSeededRNG();
    // MapLocation target = null;
    // int attempts = 0;
    // final int MAX_ATTEMPTS = 50;
    //
    // while (attempts < MAX_ATTEMPTS) {
    // target = new MapLocation(rng.nextInt(Robot.W), rng.nextInt(Robot.H));
    // if (myLoc.distanceSquaredTo(target) >= Constants.EXPLORE_MIN_DISTANCE_SQ) {
    // Debug.addIndicatorString("explore rng: " + target + " ");
    // return target;
    // }
    // attempts++;
    // }
    //
    // if (target == null) {
    // target = new MapLocation(rng.nextInt(Robot.W), rng.nextInt(Robot.H));
    // }
    // Debug.addIndicatorString("explore rng: " + target + " ");
    // return target;
    // }

    // protected MapLocation chooseDenseExploreTarget(MapLocation myLoc, Direction
    // specialDirFromRatKingToEdge)
    // throws GameActionException {
    // if (spawnerRatKingIndex == null) {
    // return chooseSparseExploreTarget(myLoc);
    // }
    //
    // Comms.TaggedRatKingLocation tagged =
    // Comms.readTaggedRatKingLoc(spawnerRatKingIndex);
    // if (tagged == null) {
    // return chooseSparseExploreTarget(myLoc);
    // }
    // MapLocation kingLoc = tagged.location();
    //
    // int roundNum = Robot.rc.getRoundNum();
    // int currentRadiusSq = calculateDenseExploreRadiusSq(roundNum);
    //
    // Random rng = getSeededRNG();
    //
    // MapLocation exploreLoc = kingLoc;
    // Direction dirFromRatToKing = myLoc.directionTo(kingLoc);
    // Direction dirFromKingToRadiusEdge = dirFromRatToKing;
    //
    // if (specialDirFromRatKingToEdge != null) {
    // dirFromKingToRadiusEdge = specialDirFromRatKingToEdge;
    // } else {
    // int randomDir = rng.nextInt(-2, 3);
    // if (randomDir < 0) {
    // for (int i = 0; i < -randomDir; i++) {
    // dirFromKingToRadiusEdge = dirFromRatToKing.rotateLeft();
    // }
    // } else if (randomDir > 0) {
    // for (int i = 0; i < randomDir; i++) {
    // dirFromKingToRadiusEdge = dirFromRatToKing.rotateRight();
    // }
    // }
    // }
    //
    // while (kingLoc.distanceSquaredTo(exploreLoc) < currentRadiusSq) {
    // exploreLoc = exploreLoc.add(dirFromKingToRadiusEdge);
    // if (!rc.onTheMap(exploreLoc)) {
    // exploreLoc = exploreLoc.add(dirFromKingToRadiusEdge.opposite());
    // break;
    // }
    //
    // }
    //
    // Debug.addIndicatorString("exp d: " + exploreLoc);
    // return exploreLoc;
    // }

    // protected int calculateDenseExploreRadiusSq(int roundNum) {
    // if (roundNum >= GameConstants.GAME_MAX_NUMBER_OF_ROUNDS) {
    // return Constants.DENSE_EXPLORE_END_RADIUS_SQ;
    // }
    //
    // double progress = (double) roundNum /
    // GameConstants.GAME_MAX_NUMBER_OF_ROUNDS;
    // int startRadiusSq = Constants.DENSE_EXPLORE_START_RADIUS_SQ;
    // int endRadiusSq = Constants.DENSE_EXPLORE_END_RADIUS_SQ;
    //
    // return (int) (startRadiusSq + (endRadiusSq - startRadiusSq) * progress);
    // }
}
