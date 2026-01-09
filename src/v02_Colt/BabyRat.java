package v02_Colt;

import battlecode.common.*;
import v02_Colt.Movement.MovementManager;
import v02_Colt.UnitModules.*;

import java.util.Random;

/**
 * Baby rat unit implementation.
 */
public class BabyRat extends Robot {
    public enum State {
        EXPLORING,
        CHEESING,
        COMBAT,
        RETURNING,
        RUSHING
    }

    State currentState;

    // CHEESING
    private boolean rotatingForCheese = false;
    private int rotationsForCheese = 0;
    private MapLocation currentCheeseTarget = null;

    /**
     * Constructs a new BabyRat.
     *
     * @param rc The RobotController for this robot
     * @throws GameActionException if initialization fails
     */
    public BabyRat(RobotController rc) throws GameActionException {
        super(rc);

        currentState = State.EXPLORING;
    }

    /**
     * Called before each turn for baby rat specific logic.
     *
     * @throws GameActionException if an action fails
     */
    @Override
    void beforeTurn() throws GameActionException {
        // On first turn, identify which rat king spawned us
        if (Robot.turnCount == 0 || Robot.turnCount == 1) {
            identifySpawnerRatKing();
        }
    }

    /**
     * Identifies which rat king spawned this baby rat by checking which rat king
     * is within build distance of our spawn location.
     */
    private void identifySpawnerRatKing() throws GameActionException {
        MapLocation myLoc = Robot.rc.getLocation();

        // Check all rat king locations in shared array
        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            MapLocation kingLoc = Comms.readRatKingLoc(i);
            if (kingLoc != null) {
                int distSq = myLoc.distanceSquaredTo(kingLoc);
                // If within build distance, this our guy
                if (distSq <= 8) {
                    spawnerRatKingIndex = i;
                    Debug.addIndicatorString("rk index: " + spawnerRatKingIndex);
//                    Debug.println("Identified spawner rat king at index " + spawnerRatKingIndex);
                    return;
                }
            }
        }
    }

    /**
     * Called after each turn for baby rat specific logic.
     *
     * @throws GameActionException if an action fails
     */
    @Override
    void afterTurn() throws GameActionException {
        MapLocation myLoc = Robot.rc.getLocation();

        // no matter the state, if we are close to a cat, try cat trapping it
        for (RobotInfo cat : MapData.getCats()) {
            // is cat close enough?
            int tilesToCat = Util.chebyshevDistanceTo2x2(myLoc, cat.getLocation());
            Debug.addIndicatorString("toCat: " + tilesToCat);
            Debug.setIndicatorLine(myLoc, cat.getLocation(), 255, 0, 0);


            if (tilesToCat <= 2) {
                // place trap fuzzy towards cat
                BuildManager.fuzzyBuild(myLoc, myLoc.directionTo(cat.getLocation()), Robot.Buildable.CAT_TRAP);
            }
        }

        // also no matter the state, if still have action cooldown, try biting a cat, then an enemy rat
        if (Robot.rc.isActionReady()) {
            for (RobotInfo cat : MapData.getCats()) {
                if (Robot.rc.canAttack(cat.getLocation())) {
                    Robot.rc.attack(cat.getLocation());
                    Debug.addIndicatorString("bit cat at: " + cat.getLocation());
                    break;
                }
            }

            if (Robot.rc.isActionReady()) {
                for (RobotInfo enemyRat : MapData.getEnemyBots()) {
                    if (Robot.rc.canAttack(enemyRat.getLocation())) {
                        Robot.rc.attack(enemyRat.getLocation());
                        Debug.addIndicatorString("bit rat at: " + enemyRat.getLocation());
                        break;
                    }
                }
            }
        }
    }

    /**
     * Main turn logic for baby rat.
     *
     * @throws GameActionException if an action fails
     */
    @Override
    public void turn() throws GameActionException {
        switch (decideTurnStartingState()) {
            case CHEESING -> runCheesing();
            case COMBAT -> runCombat();
            case EXPLORING -> runExploring();
            case RETURNING -> runReturning();
            case RUSHING -> runRushing();
        }
    }

    /**
     * Decide whether to stay in current state, or switch to a different state.
     * <p>
     * While state transitions are still handled within states themselves, this acts as a global override for
     * switching states, for conditions that require switching states REGARDLESS of what state we are currently in.
     */
    private State decideTurnStartingState() {
        return currentState;
    }

    public void runExploring() throws GameActionException {
        MapLocation nearestCheese = CheeseManager.findNearestCheese();
        if (nearestCheese != null) {
            rotatingForCheese = false;
            rotationsForCheese = 0;
            currentCheeseTarget = null;
            currentState = State.CHEESING;
            return;
        }

        MapLocation myLoc = Robot.rc.getLocation();

        if (exploreTarget == null || myLoc.isWithinDistanceSquared(exploreTarget, 4)) {
            exploreTarget = chooseNewExploreTarget(myLoc);
        }

        MovementManager.bugnavMoveTo(exploreTarget, true, true);
    }

    public void runCheesing() throws GameActionException {
        if (Robot.rc.getRawCheese() > Constants.cheeseThresholdToGoTransfer) {
            currentState = State.RETURNING;
            return;
        }

        MapLocation myLoc = Robot.rc.getLocation();
        MapLocation nearestCheese = CheeseManager.findNearestCheese();

        if (nearestCheese != null) {
            rotatingForCheese = false;
            rotationsForCheese = 0;
            currentCheeseTarget = nearestCheese;

            if (myLoc.distanceSquaredTo(nearestCheese) <= GameConstants.BUILD_DISTANCE_SQUARED) {
                CheeseManager.tryGrabCheese(nearestCheese);
            } else {
                MovementManager.bugnavMoveTo(nearestCheese, true, true);
            }
        } else {
            // No cheese in vision, spinning rat to find cheese
            if (!rotatingForCheese) {
                rotatingForCheese = true;
                rotationsForCheese = 0;
            }

            if (Robot.rc.canTurn()) {
                Direction fDir = Robot.rc.getDirection();
                Direction rotateDir = Robot.clockwisePriority ? fDir.rotateRight().rotateRight() :
                    fDir.rotateLeft().rotateLeft();
                Robot.rc.turn(rotateDir);
                rotationsForCheese++;
                MapData.updateTurn();
            }

            nearestCheese = CheeseManager.findNearestCheese();
            if (nearestCheese != null) {
                rotatingForCheese = false;
                rotationsForCheese = 0;
                currentCheeseTarget = nearestCheese;
            } else if (rotationsForCheese >= 4) {
                // Completed full rotation without finding cheese, return to exploring
                currentState = State.EXPLORING;
            }
        }
    }

    public void runCombat() throws GameActionException {
    }

    public void runReturning() throws GameActionException {
        MapLocation myLoc = Robot.rc.getLocation();
        MapLocation closestKing = Comms.getClosestRatKing(myLoc);
        assert closestKing != null;

        if (Robot.rc.canTransferCheese(closestKing, Robot.rc.getRawCheese())) {
            Robot.rc.transferCheese(closestKing, Robot.rc.getRawCheese());
            currentState = State.EXPLORING;
        } else {
            MovementManager.bugnavMoveTo(closestKing, true, true);
        }
    }

    public void runRushing() throws GameActionException {
    }
}
