package v14_Pessi;

import battlecode.common.*;
import v14_Pessi.Movement.MovementManager;
import v14_Pessi.UnitModules.Comms;
import v14_Pessi.UnitModules.MapData;
import v14_Pessi.UnitModules.SymmetryManager;

import java.util.Random;

/**
 * Base class for all game units.
 */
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

    public static boolean clockwisePriority = true;

    public static int estimatedMinRats;
    public static int estimatedMaxRats;

    protected MapLocation exploreTarget;
    protected boolean useDenseExploration = false;
    public Integer spawnerRatKingIndex = null;

    public static MicroManager microManager;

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

        microManager = new MicroManager();

        MovementManager.init(clockwisePriority);
        MapData.init();
        Comms.init();
    }

    public void generalBeforeTurn() throws GameActionException {
        // if (rc.getType().isRatKingType()) {
        // Debug.println("Ratking general before turn start start: " +
        // Clock.getBytecodeNum());
        // }

        if (rc.getType().isBabyRatType() || (rc.getType().isRatKingType() && turnCount >= 3))
            MapData.updateTurn(); // insane bytecode usage for rat kings

        // if (rc.getType().isRatKingType()) {
        // Debug.println("Ratking general before turn start: " +
        // Clock.getBytecodeNum());
        // }

        if (turnCount > 3) {
            Comms.checkForRewriteAndResetPointer();
            Comms.readCheeseMinesFromSharedArray();
        }

        // if (rc.getType().isRatKingType()) {
        // Debug.println("Ratking general before turn mid: " + Clock.getBytecodeNum());
        // }

        // if (rc.getType().isRatKingType()) {
        // Debug.println("Ratking general before turn after: " +
        // Clock.getBytecodeNum());
        // }

        calculateRatCountRange();
    }

    public void generalAfterTurn() throws GameActionException {
        // Re-read cheese mines after rewrite with spare bytecode
        int spareBytecode = Clock.getBytecodesLeft() - 500;
        if (spareBytecode > 1000 && Comms.isCheeseMinesRewritten()) {
            Comms.rereadCheeseMinesAfterRewriteWithSpareBytecode(spareBytecode);
        }

        Debug.addIndicatorString("c: " + rc.getRawCheese() + "|" + rc.getGlobalCheese());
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

    protected MapLocation chooseNewExploreTarget(MapLocation myLoc) throws GameActionException {
        if (turnCount == 0) {
            if (rc.getRoundNum() < 5) {
                // first 3 baby rats use special symmetry getTarget() explore loc
                return chooseSparseExploreTarget(myLoc);
            } else {
                return chooseTurn1ExploreTarget(myLoc);
            }
        } else {
            if (rc.getType().isRatKingType() || !useDenseExploration) {
                // rat kings shouldn't dense explore, cuz that's for circling a rat king
                return chooseSparseExploreTarget(myLoc);
            } else {
                return chooseDenseExploreTarget(myLoc, null);
            }
        }
    }

    protected MapLocation chooseTurn1ExploreTarget(MapLocation myLoc) throws GameActionException {
        if (spawnerRatKingIndex == null) {
            return chooseSparseExploreTarget(myLoc);
        }

        Comms.TaggedRatKingLocation tagged = Comms.readTaggedRatKingLoc(spawnerRatKingIndex);
        assert tagged != null;
        MapLocation spawnerRatKingLoc = tagged.location();
        Direction dirAwayFromRatKingThatSpawnedMe = spawnerRatKingLoc.directionTo(myLoc);

        return chooseDenseExploreTarget(myLoc, dirAwayFromRatKingThatSpawnedMe);
    }

    protected MapLocation chooseSparseExploreTarget(MapLocation myLoc) throws GameActionException {
        if (rc.getRoundNum() < 5) {
            MapLocation symmetryTarget = SymmetryManager.getTarget();
            if (symmetryTarget != null) {
                Debug.addIndicatorString("explore sym: " + symmetryTarget + " ");
                return symmetryTarget;
            }
        }

        MapLocation closestCheeseMine = MapData.getClosestNonBlacklistedCheeseMine(myLoc);
        if (closestCheeseMine != null) {
            // DEBUG: Verify the selected location actually has a cheese mine
            if (!MapData.hasCheeseMine(closestCheeseMine)) {
                Debug.println("ERROR: Selected cheese mine location " + closestCheeseMine
                        + " but hasCheeseMine() returns false!");
                if (Debug.FAIL_FAST) {
                    throw new IllegalStateException("Selected cheese mine location " + closestCheeseMine);
                }
            }
            // Debug.addIndicatorString("explore cm: " + closestCheeseMine + " ");
            // Debug.println("explore: cheese mine: " + closestCheeseMine);
            // Blacklist when selected as explore target to prevent multiple rats from
            // selecting same location
            MapData.blacklistCheeseMineForExploration(closestCheeseMine);
            return closestCheeseMine;
        }

        // Fall back to random exploration if no symmetry/mine targets available.
        // Use a per-robot seeded RNG and enforce minimum distance so we don't just
        // jitter locally.
        Random rng = getSeededRNG();
        MapLocation target = null;
        int attempts = 0;
        final int MAX_ATTEMPTS = 50;

        while (attempts < MAX_ATTEMPTS) {
            target = new MapLocation(rng.nextInt(Robot.W), rng.nextInt(Robot.H));
            if (myLoc.distanceSquaredTo(target) >= Constants.EXPLORE_MIN_DISTANCE_SQ) {
                Debug.addIndicatorString("explore rng: " + target + " ");
                return target;
            }
            attempts++;
        }

        if (target == null) {
            target = new MapLocation(rng.nextInt(Robot.W), rng.nextInt(Robot.H));
        }
        Debug.addIndicatorString("explore rng: " + target + " ");
        return target;
    }

    protected MapLocation chooseDenseExploreTarget(MapLocation myLoc, Direction specialDirFromRatKingToEdge)
            throws GameActionException {
        if (spawnerRatKingIndex == null) {
            return chooseSparseExploreTarget(myLoc);
        }

        Comms.TaggedRatKingLocation tagged = Comms.readTaggedRatKingLoc(spawnerRatKingIndex);
        if (tagged == null) {
            return chooseSparseExploreTarget(myLoc);
        }
        MapLocation kingLoc = tagged.location();

        int roundNum = Robot.rc.getRoundNum();
        int currentRadiusSq = calculateDenseExploreRadiusSq(roundNum);

        Random rng = getSeededRNG();

        MapLocation exploreLoc = kingLoc;
        Direction dirFromRatToKing = myLoc.directionTo(kingLoc);
        Direction dirFromKingToRadiusEdge = dirFromRatToKing;

        if (specialDirFromRatKingToEdge != null) {
            dirFromKingToRadiusEdge = specialDirFromRatKingToEdge;
        } else {
            int randomDir = rng.nextInt(-2, 3);
            if (randomDir < 0) {
                for (int i = 0; i < -randomDir; i++) {
                    dirFromKingToRadiusEdge = dirFromRatToKing.rotateLeft();
                }
            } else if (randomDir > 0) {
                for (int i = 0; i < randomDir; i++) {
                    dirFromKingToRadiusEdge = dirFromRatToKing.rotateRight();
                }
            }
        }

        while (kingLoc.distanceSquaredTo(exploreLoc) < currentRadiusSq) {
            exploreLoc = exploreLoc.add(dirFromKingToRadiusEdge);
            if (!rc.onTheMap(exploreLoc)) {
                exploreLoc = exploreLoc.add(dirFromKingToRadiusEdge.opposite());
                break;
            }

        }

        Debug.addIndicatorString("exp d: " + exploreLoc);
        return exploreLoc;
    }

    protected int calculateDenseExploreRadiusSq(int roundNum) {
        if (roundNum >= GameConstants.GAME_MAX_NUMBER_OF_ROUNDS) {
            return Constants.DENSE_EXPLORE_END_RADIUS_SQ;
        }

        double progress = (double) roundNum / GameConstants.GAME_MAX_NUMBER_OF_ROUNDS;
        int startRadiusSq = Constants.DENSE_EXPLORE_START_RADIUS_SQ;
        int endRadiusSq = Constants.DENSE_EXPLORE_END_RADIUS_SQ;

        return (int) (startRadiusSq + (endRadiusSq - startRadiusSq) * progress);
    }

    /**
     * Tries to grab all cheese within the pickup radius (I don't think grabbing
     * cheese gives an action cooldown)
     *
     */
    public static void tryGrabCheese(int pickupRadiusSq) throws GameActionException {
        MapLocation[] locs = rc.getAllLocationsWithinRadiusSquared(rc.getLocation(), pickupRadiusSq);

        for (MapLocation loc : locs) {
            if (rc.canPickUpCheese(loc)) {
                rc.pickUpCheese(loc);
            }
        }
    }

    public boolean tryBite(RobotInfo robot, boolean useCheeseIfAvailable) throws GameActionException {
        if (rc.canAttack(robot.location)) {
            if (useCheeseIfAvailable) {
                // int availableCheese = rc.getAllCheese();
                int availableCheese = rc.getAllCheese() - Comms.livingRatKingCount();
                if (robot.health == 12 && availableCheese >= 2) {
                    rc.attack(robot.location, 2);
                    return true;
                }
                if (robot.health == 11 && availableCheese >= 1) {
                    rc.attack(robot.location, 1);
                    return true;
                }
            }
            rc.attack(robot.location);
            return true;
        }
        return false;
    }

    public boolean tryBite(MapLocation loc, boolean useCheeseIfAvailable) throws GameActionException {
        if (rc.canAttack(loc)) {
            if (useCheeseIfAvailable) {
                RobotInfo robot = rc.senseRobotAtLocation(loc);
                // int availableCheese = rc.getAllCheese();
                int availableCheese = rc.getAllCheese() - Comms.livingRatKingCount(); // TODO Fix isRatKingAlive method
                if (robot.health == 12 && availableCheese >= 2) {
                    rc.attack(robot.location, 2);
                    return true;
                }
                if (robot.health == 11 && availableCheese >= 1) {
                    rc.attack(robot.location, 1);
                    return true;
                }
            }
            rc.attack(loc);
            return true;
        }
        return false;
    }

    public boolean tryTurn(Direction dir) throws GameActionException {
        if (rc.getDirection() == dir) {
            return true;
        }
        if (rc.canTurn()) {
            rc.turn(dir);
            return true;
        }
        return false;
    }

    public boolean tryCarry(MapLocation loc) throws GameActionException {
        if (rc.canCarryRat(loc)) {
            rc.carryRat(loc);
            return true;
        }
        return false;
    }

    public boolean tryThrow() throws GameActionException {
        if (rc.canThrowRat()) {
            rc.throwRat();
            return true;
        }
        return false;
    }
}
