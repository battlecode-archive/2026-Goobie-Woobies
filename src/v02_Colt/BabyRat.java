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
        RUSHING,
        KITING
    }

    State currentState;

    private static String stateStr(State s) {
        return switch (s) {
            case EXPLORING -> "EX";
            case CHEESING -> "CH";
            case COMBAT -> "CB";
            case RETURNING -> "RT";
            case RUSHING -> "RU";
            case KITING -> "KT";
        };
    }

    private boolean rotatingForCheese = false;
    private int rotationsForCheese = 0;
    private MapLocation currentCheeseTarget = null;

    // KITING
    private RobotInfo targetCat = null;
    private MapLocation lastKnownCatLocation = null;
    private int turnsWithoutCat = 0;
    private static final int MAX_TURNS_WITHOUT_CAT = 3;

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
            case KITING -> runKiting();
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

        // Check if we should enter kiting state
        if (currentState != State.KITING && shouldKite()) {
            Debug.println("SWITCHING TO KITING!");
            targetCat = null;
            lastKnownCatLocation = null;
            turnsWithoutCat = 0;
            currentState = State.KITING;
        }

        Debug.addIndicatorString("State:" + currentState);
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

    /**
     * Runs the kiting state logic.
     * Attempts to become the cat's target and lead it away from important assets
     * while staying outside scratch range.
     */
    public void runKiting() throws GameActionException {
        // Find cats in vision
        RobotInfo[] enemies = MapData.getEnemyBots();
        RobotInfo closestCat = findClosestCat(enemies);

        if (closestCat == null) {
            turnsWithoutCat++;
            Debug.addIndicatorString("No cat visible (" + turnsWithoutCat + "/" + MAX_TURNS_WITHOUT_CAT + ")");

            // If we've lost the cat for too long, exit
            if (turnsWithoutCat >= MAX_TURNS_WITHOUT_CAT) {
                Debug.println("No cat found for " + MAX_TURNS_WITHOUT_CAT + " turns, exiting kiting");
                exitKiting();
                return;
            }

            // Try to turn to find the cat again
            if (lastKnownCatLocation != null && Robot.rc.canTurn()) {
                MapLocation myLoc = Robot.rc.getLocation();
                Direction toLastCat = myLoc.directionTo(lastKnownCatLocation);
                Robot.rc.turn(toLastCat);
                MapData.updateTurn(); // Update vision

                // Check again after turning
                enemies = MapData.getEnemyBots();
                closestCat = findClosestCat(enemies);
            }

            // Still no cat after turning, continue avoiding last known position
            if (closestCat == null && lastKnownCatLocation != null) {
                MapLocation myLoc = Robot.rc.getLocation();
                int distToLastCat = myLoc.distanceSquaredTo(lastKnownCatLocation);
                performKiting(myLoc, lastKnownCatLocation, distToLastCat);
                return;
            }
        } else {
            // Cat found
            turnsWithoutCat = 0;
            targetCat = closestCat;
            lastKnownCatLocation = targetCat.getLocation();
        }

        if (closestCat != null) {
            MapLocation myLoc = Robot.rc.getLocation();
            MapLocation catLoc = targetCat.getLocation();
            int distToCat = myLoc.distanceSquaredTo(catLoc);

            Debug.setIndicatorLine(myLoc, catLoc, 255, 100, 0); // Orange line to cat

            // Show line to rat king if we know where it is
            MapLocation kingLoc = getRatKingLocation();
            if (kingLoc != null) {
                Debug.setIndicatorLine(myLoc, kingLoc, 0, 255, 0); // Green line to rat king
            }

            Debug.addIndicatorString("KITING cat dist:" + distToCat);

            // Execute kiting behavior
            performKiting(myLoc, catLoc, distToCat);
        }
    }

    /**
     * Find the closest cat to our position.
     */
    private RobotInfo findClosestCat(RobotInfo[] enemies) {
        MapLocation myLoc = Robot.rc.getLocation();
        RobotInfo closest = null;
        int minDist = Integer.MAX_VALUE;

        for (RobotInfo enemy : enemies) {
            if (enemy.getType() == UnitType.CAT) {
                int dist = myLoc.distanceSquaredTo(enemy.getLocation());
                if (dist < minDist) {
                    minDist = dist;
                    closest = enemy;
                }
            }
        }

        return closest;
    }

    /**
     * Stay between KITE_SAFE_DISTANCE_MIN and KITE_SAFE_DISTANCE_MAX from the cat,
     * while leading it away from our rat king.
     */
    private void performKiting(MapLocation myLoc, MapLocation catLoc, int distToCat) throws GameActionException {
        if (!Robot.rc.isMovementReady()) {
            // If we can't move but can turn, face the cat
            if (Robot.rc.canTurn()) {
                Direction toCat = myLoc.directionTo(catLoc);
                Direction currentDir = Robot.rc.getDirection();
                if (!currentDir.equals(toCat)) {
                    Robot.rc.turn(toCat);
                    MapData.updateTurn();
                }
            }
            return;
        }

        // Get rat king location to kite away from it
        MapLocation ratKingLoc = getRatKingLocation();

        // Determine movement direction based on distance and rat king position
        Direction moveDir;

        // If too close to cat, move away urgently (priority override)
        if (distToCat < Constants.KITE_SAFE_DISTANCE_MIN) {
            moveDir = myLoc.directionTo(catLoc).opposite();

            // Bias the direction away from rat king if possible
            if (ratKingLoc != null) {
                Direction awayFromKing = myLoc.directionTo(ratKingLoc).opposite();
                moveDir = blendDirections(moveDir, awayFromKing);
            }
        }
        // If too far, move closer
        else if (distToCat > Constants.KITE_SAFE_DISTANCE_MAX) {
            Direction towardCat = myLoc.directionTo(catLoc);

            if (ratKingLoc != null) {
                Direction awayFromKing = myLoc.directionTo(ratKingLoc).opposite();
                moveDir = blendDirections(towardCat, awayFromKing);
            } else {
                moveDir = towardCat;
            }

            Debug.addIndicatorString(" TOO_FAR->APPROACH");
        }
        // In the sweet spot - lead the cat away from rat king
        else {
            if (ratKingLoc != null) {
                Direction awayFromKing = myLoc.directionTo(ratKingLoc).opposite();
                Direction awayFromCat = myLoc.directionTo(catLoc).opposite();

                // Move in a direction that's away from both cat and king
                moveDir = blendDirections(awayFromCat, awayFromKing);

                Debug.addIndicatorString(" KITE_AWAY_FROM_KING");
            } else {
                // No rat king info, default to perpendicular movement
                Direction awayDir = myLoc.directionTo(catLoc).opposite();
                moveDir = awayDir.rotateLeft();
                if (Robot.RNG.nextBoolean()) {
                    moveDir = awayDir.rotateRight();
                }
                Debug.addIndicatorString(" KITING_NO_KING");
            }
        }

        // Try to move in the chosen direction, using fuzzy movement if direct path blocked
        Direction moved = MovementManager.fuzzyMove(moveDir);

        // After moving, try to turn to face the cat to keep it in vision
        if (Robot.rc.canTurn()) {
            MapLocation newLoc = Robot.rc.getLocation();
            Direction toCat = newLoc.directionTo(catLoc);
            Direction currentDir = Robot.rc.getDirection();

            // Only turn if we're not already facing roughly toward the cat
            if (!currentDir.equals(toCat) &&
                !currentDir.rotateLeft().equals(toCat) &&
                !currentDir.rotateRight().equals(toCat)) {
                Robot.rc.turn(toCat);
                MapData.updateTurn();
            }
        }
    }

    /**
     * Get the location of the rat king that spawned this baby rat.
     * @return MapLocation of the rat king, or null if not found
     */
    private MapLocation getRatKingLocation() {
        try {
            if (spawnerRatKingIndex != null) {
                return Comms.readRatKingLoc(spawnerRatKingIndex);
            }
        } catch (GameActionException e) {
            // Failed to read, return null
        }
        return null;
    }

    /**
     * Blend two directions to find a compromise direction.
     */
    private Direction blendDirections(Direction dir1, Direction dir2) {
        if (dir1.equals(dir2)) {
            return dir1;
        }

        // Calculate the difference in ordinals
        int ord1 = dir1.ordinal();
        int ord2 = dir2.ordinal();

        // Find the direction between them
        int diff = (ord2 - ord1 + 8) % 8;

        if (diff <= 2) {
            // Close together, rotate dir1 toward dir2
            return dir1.rotateRight();
        } else if (diff >= 6) {
            // Close together on the other side
            return dir1.rotateLeft();
        } else if (diff == 4) {
            // Opposite directions, pick one randomly
            return Robot.RNG.nextBoolean() ? dir1.rotateRight() : dir1.rotateLeft();
        } else {
            // Blend toward the closer one
            return diff < 4 ? dir1.rotateRight() : dir1.rotateLeft();
        }
    }

    /**
     * Exit kiting and return to appropriate state.
     */
    private void exitKiting() throws GameActionException {
        // If carrying cheese, return it
        if (Robot.rc.getRawCheese() > 0) {
            currentState = State.RETURNING;
        }
        else {
            currentState = State.EXPLORING;
        }
    }

    /**
     * Check if this baby rat should kite a cat.
     * @return true if there's a cat nearby and conditions are right for kiting
     */
    private boolean shouldKite() {
        int currentCheese = Robot.rc.getRawCheese();

        // Don't kite if carrying too much cheese
        if (currentCheese > Constants.KITE_MAX_CHEESE) {
            Debug.addIndicatorString(" NoKite:Cheese=" + currentCheese);
            return false;
        }

        // Check if there's a cat nearby
        RobotInfo[] enemies = MapData.getEnemyBots();

        if (enemies.length == 0) {
            return false; // No enemies at all
        }

        int catCount = 0;
        int closestCatDist = Integer.MAX_VALUE;
        RobotInfo closestCat = null;

        for (RobotInfo enemy : enemies) {
            if (enemy.getType() == UnitType.CAT) {
                catCount++;
                MapLocation myLoc = Robot.rc.getLocation();
                int dist = myLoc.distanceSquaredTo(enemy.getLocation());

                if (dist < closestCatDist) {
                    closestCatDist = dist;
                    closestCat = enemy;
                }
            }
        }

        // Debug output for cat detection
        if (catCount > 0) {
            Debug.println("Detected " + catCount + " cat(s), closest at dist " + closestCatDist);
        }

        // If we found a close enough cat, check if we should kite it
        if (closestCat != null && closestCatDist <= Constants.KITE_THREAT_DISTANCE) {
            MapLocation myLoc = Robot.rc.getLocation();
            MapLocation catLoc = closestCat.getLocation();

            // Check if we're positioned to lead cat away from king
            if (!isPositionedToKiteAway(myLoc, catLoc)) {
                Debug.addIndicatorString(" NoKite:BetweenCatKing");
                Debug.println("Not kiting - between cat and king");
                return false;
            }

            Debug.println("SHOULD KITE! Cat at dist " + closestCatDist);
            return true;
        }

        if (catCount > 0) {
            Debug.addIndicatorString(" Cat@" + closestCatDist + " (far)");
        }

        return false;
    }

    /**
     * Check if we're between the cat and our rat king.
     * Simple rule: Don't kite if we're closer to king than cat is.
     */
    private boolean isPositionedToKiteAway(MapLocation myLoc, MapLocation catLoc) {
        try {
            // Check all rat kings
            for (int i = 0; i < 5; i++) {
                MapLocation kingLoc = Comms.readRatKingLoc(i);
                if (kingLoc != null) {
                    int myToKing = myLoc.distanceSquaredTo(kingLoc);
                    int catToKing = catLoc.distanceSquaredTo(kingLoc);

                    // If I'm closer to king than cat is, I'm between them - DON'T KITE
                    if (myToKing < catToKing) {
                        Debug.setIndicatorLine(myLoc, kingLoc, 255, 0, 0); // Red = danger
                        return false;
                    }
                }
            }
        } catch (GameActionException e) {
            // Can't read comms, assume safe
        }
        return true;
    }
}
