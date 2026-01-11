package v05_AlreadyUp;

import java.util.ArrayList;
import java.util.Random;

import battlecode.common.*;
import v05_AlreadyUp.Movement.MovementManager;
import v05_AlreadyUp.UnitModules.Comms;
import v05_AlreadyUp.UnitModules.MapData;
import v05_AlreadyUp.UnitModules.Symmetry;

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
    protected boolean useDenseExploration = true;
    public Integer spawnerRatKingIndex = null;

    Robot(RobotController rc) throws GameActionException {
        Robot.rc = rc;
        H = rc.getMapHeight();
        W = rc.getMapWidth();
        team = rc.getTeam();
        opponent = team.opponent();
        visionRadiusSquared = rc.getType().visionConeRadiusSquared;
        visionAngle = rc.getType().getVisionAngle();
        centerLoc = new MapLocation(W / 2, H / 2);

        MovementManager.init(clockwisePriority);
        MapData.init();
        Symmetry.init();
        Comms.init();
    }

    public void generalBeforeTurn() throws GameActionException {
        MapData.updateTurn();
        Debug.addIndicatorString("Chirality:" + rc.senseRobotAtLocation(rc.getLocation()).chirality);
        if (turnCount > 3) {
//            Debug.println("Bytecode before sync:" + Clock.getBytecodeNum());
            MapData.syncTaggedLocationsFromComms();
//            Debug.println("Bytecode after sync:" + Clock.getBytecodeNum());
        }

        // Check broken symmetries from shared array first (cheap operation)
        // Apply any broken symmetries that are in shared array but not yet in local state
        if (!Symmetry.isKnown()) {
            int sharedBrokenBits = Comms.readBrokenSymmetries();
            if (sharedBrokenBits != 0) {
                // Apply broken symmetries from shared array to local state
                boolean changed = Symmetry.applyBrokenBits(sharedBrokenBits);
                if (changed) {
                    Debug.println("Applied broken symmetries from shared array: " + 
                        Comms.formatSymmBitsRuledOut(sharedBrokenBits) + " (bits=" + sharedBrokenBits + ")");
                }
            }
            
            // Always try to determine symmetry after reading from shared array
            // (Even if we didn't apply new bits, we might have enough info now)
            if (Symmetry.tryDetermineSymmetry()) {
                int confirmedSymm = Symmetry.getSymmetry();
                Debug.println("*** SYMMETRY CONFIRMED: " + Symmetry.getSymmetryName(confirmedSymm) + " ***");
            }
            
            // Do local detection if symmetry still unknown
            if (!Symmetry.isKnown() && turnCount > 0) {
                Symmetry.update();
                // Try to determine symmetry again after local detection
                if (Symmetry.tryDetermineSymmetry()) {
                    int confirmedSymm = Symmetry.getSymmetry();
                    Debug.println("*** SYMMETRY CONFIRMED: " + Symmetry.getSymmetryName(confirmedSymm) + " ***");
                }
                // Update pending symm info buffer after local detection (for baby rats to squeak)
                Comms.updatePendingSymmInfo();
            }
        } else {
            if (rc.getID() == 1) {
                Debug.println("SYMMTRY KNOWNNNNNNNNN");
                rc.resign();
            }
        }

        // Process incoming squeaks
        // Rat kings: process tagged locations + symm info (to read or write)
        // Baby rats: process locations + symm info (to read)
        Comms.processAllSqueaks(rc.getType().isRatKingType());

        calculateRatCountRange();
    }

    public void generalAfterTurn() throws GameActionException {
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
        long seed = (long) Robot.rc.getID() * 10000L + Robot.rc.getRoundNum();
        return new Random(seed);
    }


    protected MapLocation chooseNewExploreTarget(MapLocation myLoc) throws GameActionException {
        if (Robot.turnCount == 0 || Robot.turnCount == 1) {
            return chooseTurn1ExploreTarget(myLoc);
        } else {
            if (useDenseExploration) {
                return chooseDenseExploreTarget(myLoc, null);
            } else {
                return chooseSparseExploreTarget(myLoc);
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
        Random rng = getSeededRNG();
        MapLocation target = null;
        int attempts = 0;
        final int MAX_ATTEMPTS = 50;

        while (attempts < MAX_ATTEMPTS) {
            target = new MapLocation(rng.nextInt(Robot.W), rng.nextInt(Robot.H));
            if (myLoc.distanceSquaredTo(target) >= Constants.EXPLORE_MIN_DISTANCE_SQ) {
                Debug.addIndicatorString("exp s: " + target + " ");
                return target;
            }
            attempts++;
        }

        if (target == null) {
            target = new MapLocation(rng.nextInt(Robot.W), rng.nextInt(Robot.H));
        }
        Debug.addIndicatorString("exp s: " + target + " ");
        return target;
    }

    protected MapLocation chooseDenseExploreTarget(MapLocation myLoc, Direction specialDirFromRatKingToEdge) throws GameActionException {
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

    public boolean tryBite(RobotInfo robot, boolean useCheeseIfAvailable) throws GameActionException {
        if (rc.canAttack(robot.location)) {
            if (useCheeseIfAvailable) {
//                int availableCheese = rc.getAllCheese();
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
            rc.attack(robot.location);
            return true;
        }
        return false;
    }

    public boolean tryBite(MapLocation loc, boolean useCheeseIfAvailable) throws GameActionException {
        if (rc.canAttack(loc)) {
            if (useCheeseIfAvailable) {
                RobotInfo robot = rc.senseRobotAtLocation(loc);
//                int availableCheese = rc.getAllCheese();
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
}
