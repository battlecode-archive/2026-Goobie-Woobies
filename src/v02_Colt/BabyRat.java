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

    private static String stateStr(State s) {
        return switch (s) {
            case EXPLORING -> "EX";
            case CHEESING -> "CH";
            case COMBAT -> "CB";
            case RETURNING -> "RT";
            case RUSHING -> "RU";
        };
    }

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

        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            MapLocation kingLoc = Comms.readRatKingLoc(i);
            if (kingLoc != null) {
                int distSq = myLoc.distanceSquaredTo(kingLoc);
                if (distSq <= 8) {
                    spawnerRatKingIndex = i;
                    Debug.addIndicatorString("rk index: " + spawnerRatKingIndex);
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

        for (RobotInfo cat : MapData.getCats()) {
            int tilesToCat = Util.chebyshevDistanceTo2x2(myLoc, cat.getLocation());
            Debug.setIndicatorLine(myLoc, cat.getLocation(), 255, 0, 0);

            if (tilesToCat <= 2) {
                BuildManager.fuzzyBuild(myLoc, myLoc.directionTo(cat.getLocation()), Robot.Buildable.CAT_TRAP);
            }
        }

        if (Robot.rc.isActionReady()) {
            for (RobotInfo cat : MapData.getCats()) {
                if (Robot.rc.canAttack(cat.getLocation())) {
                    Robot.rc.attack(cat.getLocation());
                    Debug.addIndicatorString("bitC");
                    break;
                }
            }

            if (Robot.rc.isActionReady()) {
                for (RobotInfo enemyRat : MapData.getEnemyBots()) {
                    if (Robot.rc.canAttack(enemyRat.getLocation())) {
                        Robot.rc.attack(enemyRat.getLocation());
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
        State startState = currentState;
        State activeState = decideTurnStartingState();

        if (startState != activeState) {
            Debug.addIndicatorString(stateStr(startState) + "->" + stateStr(activeState));
        } else {
            Debug.addIndicatorString("s:" + stateStr(activeState));
        }

        switch (activeState) {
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
        RobotInfo[] cachedEnemies = MapData.getEnemyBots();
        if (cachedEnemies.length > 0) {
            currentState = State.COMBAT;
            return State.COMBAT;
        }

        // BYTECODE OPTIMIZATION: On early rounds, skip semi-persistent queries.
        int round = Robot.rc.getRoundNum();
        if (round <= 2) {
            return currentState;
        }

        MapLocation myLoc = Robot.rc.getLocation();
        MapLocation[] enemyRats = MapData.getSemiEnemyBabyRats(myLoc, 17);

        if (enemyRats.length > 0) {
            currentState = State.COMBAT;
            return State.COMBAT;
        }

        return currentState;
    }

    public void runExploring() throws GameActionException {
        MapLocation nearestCheese = CheeseManager.findNearestCheese();

        if (nearestCheese != null) {
            rotatingForCheese = false;
            rotationsForCheese = 0;
            currentCheeseTarget = null;
            Debug.addIndicatorString("->CH");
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
            Debug.addIndicatorString("->RT");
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
            if (!rotatingForCheese) {
                rotatingForCheese = true;
                rotationsForCheese = 0;
            }

            if (Robot.rc.canTurn()) {
                Direction fDir = Robot.rc.getDirection();
                Direction rotateDir = Robot.clockwisePriority ? fDir.rotateRight().rotateRight():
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
                Debug.addIndicatorString("->EX");
                currentState = State.EXPLORING;
            }
        }
    }

    public void runCombat() throws GameActionException {
        MapLocation myLoc = Robot.rc.getLocation();

        RobotInfo[] cachedEnemies = MapData.getEnemyBots();
        if (cachedEnemies.length > 0) {
            MapLocation nearestEnemy = null;
            int minDistSq = Integer.MAX_VALUE;
            for (RobotInfo enemy : cachedEnemies) {
                int distSq = myLoc.distanceSquaredTo(enemy.getLocation());
                if (distSq < minDistSq) {
                    minDistSq = distSq;
                    nearestEnemy = enemy.getLocation();
                }
            }

            if (nearestEnemy != null) {
                if (Robot.rc.isActionReady() && Robot.rc.canAttack(nearestEnemy)) {
                    Robot.rc.attack(nearestEnemy);
                    Debug.addIndicatorString("atk:" + nearestEnemy.x + "," + nearestEnemy.y);
                }

                Direction dirToEnemy = myLoc.directionTo(nearestEnemy);
                if (Robot.rc.isMovementReady() && Robot.rc.canTurn(dirToEnemy)) {
                    Robot.rc.turn(dirToEnemy);
                }
                if (Robot.rc.isMovementReady()) {
                    MovementManager.bugnavMoveTo(nearestEnemy, true, true);
                }
            }
            return;
        }

        // BYTECODE OPTIMIZATION: On early rounds, no stale data exists.
        int round = Robot.rc.getRoundNum();
        if (round <= 2) {
            Debug.addIndicatorString("->EX");
            currentState = State.EXPLORING;
            return;
        }

        MapLocation[] enemyRats = MapData.getSemiEnemyBabyRats(myLoc, 17);

        if (enemyRats.length == 0) {
            Debug.addIndicatorString("->EX");
            currentState = State.EXPLORING;
            return;
        }

        // Find the nearest enemy rat
        MapLocation nearestEnemy = null;
        int minDistSq = Integer.MAX_VALUE;
        for (MapLocation enemyLoc : enemyRats) {
            int distSq = myLoc.distanceSquaredTo(enemyLoc);
            if (distSq < minDistSq) {
                minDistSq = distSq;
                nearestEnemy = enemyLoc;
            }
        }

        if (nearestEnemy == null) {
            Debug.addIndicatorString("->EX");
            currentState = State.EXPLORING;
            return;
        }

        if (Robot.rc.isActionReady() && Robot.rc.canAttack(nearestEnemy)) {
            Robot.rc.attack(nearestEnemy);
            Debug.addIndicatorString("atk:" + nearestEnemy.x + "," + nearestEnemy.y);
        }

        Direction dirToEnemy = myLoc.directionTo(nearestEnemy);

        if (Robot.rc.isMovementReady() && Robot.rc.canTurn(dirToEnemy)) {
            Robot.rc.turn(dirToEnemy);
        }

        if (Robot.rc.isMovementReady()) {
            MovementManager.bugnavMoveTo(nearestEnemy, true, true);
        }
    }

    public void runReturning() throws GameActionException {
        MapLocation myLoc = Robot.rc.getLocation();
        MapLocation closestKing = Comms.getClosestRatKing(myLoc);
        assert closestKing != null;

        if (Robot.rc.canTransferCheese(closestKing, Robot.rc.getRawCheese())) {
            Robot.rc.transferCheese(closestKing, Robot.rc.getRawCheese());
            Debug.addIndicatorString("->EX");
            currentState = State.EXPLORING;
        } else {
            MovementManager.bugnavMoveTo(closestKing, true, true);
        }
    }

    public void runRushing() throws GameActionException {
    }
}
