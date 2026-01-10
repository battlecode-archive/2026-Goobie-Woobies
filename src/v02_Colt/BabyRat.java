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
        EXPLORING("EX"),
        CHEESING("CH"),
        COMBAT("CB"),
        RETURNING("RT"),
        RUSHING("RU"),
        KITING("KT");

        private final String name;

        State(String name) {
            this.name = name;
        }

        public String toString() {
            return this.name;
        }
    }

    public enum KiteStrategy {
        AWAY_FROM_KING,      // Lead cat away from our rat king (default/defensive)
        TOWARD_ENEMY,        // Lead cat toward enemy base/king (aggressive)
        AWAY_FROM_ALLIES,    // Lead cat away from clusters of our rats
        PERPENDICULAR,       // Kite in neutral direction (no preference)
        TOWARD_MAP_EDGE,     // Lead cat to map edges/corners
        CUSTOM               // Use custom target location
    }

    State currentState;


    private boolean rotatingForCheese = false;
    private int rotationsForCheese = 0;
    private MapLocation currentCheeseTarget = null;

    // KITING - now using MapData's persistent cat tracking
    private static final int MAX_TURNS_WITHOUT_CAT = 3;
    private KiteStrategy currentKiteStrategy = KiteStrategy.AWAY_FROM_KING;
    private MapLocation customKiteTarget = null;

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
        
        checkSpawnRatKingAlive();
    }

    /**
     * Identifies which rat king spawned this baby rat by checking which rat king
     * is within build distance of our spawn location.
     */
    private void identifySpawnerRatKing() throws GameActionException {
        MapLocation myLoc = Robot.rc.getLocation();

        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            Comms.TaggedRatKingLocation tagged = Comms.readTaggedRatKingLoc(i);
            if (tagged != null) {
                MapLocation kingLoc = tagged.location();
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
     * Checks if the spawn rat king is still alive.
     * If not, swaps to the closest rat king.
     */
    private void checkSpawnRatKingAlive() throws GameActionException {
        if (spawnerRatKingIndex == null) return;
        
        Comms.TaggedRatKingLocation tagged = Comms.readTaggedRatKingLoc(spawnerRatKingIndex);
        if (tagged == null) {
            // Spawn rat king is dead, find closest
            MapLocation myLoc = Robot.rc.getLocation();
            MapLocation closestKing = Comms.getClosestRatKing(myLoc);
            if (closestKing != null) {
                // Find the index of the closest king
                for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
                    Comms.TaggedRatKingLocation otherTagged = Comms.readTaggedRatKingLoc(i);
                    if (otherTagged != null && otherTagged.location().equals(closestKing)) {
                        spawnerRatKingIndex = i;
                        Debug.addIndicatorString("switched to rk: " + spawnerRatKingIndex);
                        return;
                    }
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
            Debug.addIndicatorString(startState.name + "->" + activeState.name);
        } else {
            Debug.addIndicatorString("s:" + activeState.name);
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
        // PRIORITY 1: Check if we should kite a cat (BEFORE combat check)
        // Cats are more dangerous than enemy rats, so kiting takes priority
        if (currentState != State.KITING && shouldKite()) {
            Debug.println("SWITCHING TO KITING!");
            currentState = State.KITING;
            return State.KITING;
        }

        // PRIORITY 2: Check for enemy rats in vision (combat)
        RobotInfo[] cachedEnemies = MapData.getEnemyBots();

        // Only enter combat if enemies are rats (not cats - those are handled by kiting)
        boolean hasEnemyRats = false;
        for (RobotInfo enemy : cachedEnemies) {
            if (enemy.getType().isBabyRatType() || enemy.getType().isRatKingType()) {
                hasEnemyRats = true;
                break;
            }
        }

        if (hasEnemyRats) {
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

        // First check cached enemies (current vision)
        RobotInfo[] cachedEnemies = MapData.getEnemyBots();
        RobotInfo nearestEnemyInfo = Util.closestRobotInfo(myLoc, cachedEnemies);
        MapLocation nearestEnemy = null;

        if (nearestEnemyInfo != null) {
            nearestEnemy = nearestEnemyInfo.getLocation();
        } else {
            // If no cached enemies, check semi-persistent data
            MapLocation[] enemyRats = MapData.getSemiEnemyBabyRats(myLoc, 17);
            
            if (enemyRats.length == 0) {
                Debug.addIndicatorString("->EX");
                currentState = State.EXPLORING;
                return;
            }

            // Find the nearest enemy rat location directly
            int minDistSq = Integer.MAX_VALUE;
            for (MapLocation enemyLoc : enemyRats) {
                int distSq = myLoc.distanceSquaredTo(enemyLoc);
                if (distSq < minDistSq) {
                    minDistSq = distSq;
                    nearestEnemy = enemyLoc;
                }
            }

            if (nearestEnemy != null) {
                if (Robot.rc.isActionReady() && Robot.rc.canAttack(nearestEnemy)) {
                    Robot.rc.attack(nearestEnemy);
                    Debug.addIndicatorString("atk:" + nearestEnemy.x + "," + nearestEnemy.y);
                }

                Direction dirToEnemy = myLoc.directionTo(nearestEnemy);
                if (Robot.rc.isMovementReady() && Robot.rc.canTurn()) {
                    Robot.rc.turn(dirToEnemy);
                }
                if (Robot.rc.isMovementReady()) {
                    MovementManager.bugnavMoveTo(nearestEnemy, true, true);
                }
            }
            return;
        }

        MapLocation[] enemyRats = MapData.getSemiEnemyBabyRats(myLoc, 17);

        if (enemyRats.length == 0) {
            Debug.addIndicatorString("->EX");
            currentState = State.EXPLORING;
            return;
        }

        RobotInfo robotInfo = new RobotInfo(-1, Team.A, UnitType.BABY_RAT, 5, new MapLocation(6, 7), Direction.NORTH,
            1, 5, null);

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
     * OPTIMIZED: Caches cat location to avoid multiple expensive queries.
     */
    public void runKiting() throws GameActionException {
        MapLocation myLoc = Robot.rc.getLocation();

        // OPTIMIZATION: Use lighter-weight vision-only check first
        MapLocation closestCatLoc = MapData.getClosestVisibleCat(myLoc);

        // Only use expensive semi-persistent search if no cat in vision
        if (closestCatLoc == null) {
            closestCatLoc = MapData.getSemiClosestCat(myLoc);
        }

        if (closestCatLoc == null) {
            Debug.addIndicatorString("No cat found");
            exitKiting();
            return;
        }

        int distToCat = myLoc.distanceSquaredTo(closestCatLoc);

        Debug.setIndicatorLine(myLoc, closestCatLoc, 255, 100, 0); // Orange line to cat
        Debug.addIndicatorString("KITE d:" + distToCat);

        // Show line to rat king if we know where it is
        MapLocation kingLoc = getRatKingLocation();
        if (kingLoc != null) {
            Debug.setIndicatorLine(myLoc, kingLoc, 0, 255, 0); // Green line to rat king
        }

        // Try to turn toward cat to keep it in vision
        if (Robot.rc.canTurn()) {
            Direction toCat = myLoc.directionTo(closestCatLoc);
            Direction currentDir = Robot.rc.getDirection();

            // Only turn if not already facing roughly toward cat
            if (!currentDir.equals(toCat) &&
                !currentDir.rotateLeft().equals(toCat) &&
                !currentDir.rotateRight().equals(toCat)) {
                Robot.rc.turn(toCat);
                MapData.updateTurn(); // Update vision after turning

                // OPTIMIZATION: After turning, just check vision (cat likely visible now)
                MapLocation updatedCatLoc = MapData.getClosestVisibleCat(myLoc);
                if (updatedCatLoc != null) {
                    closestCatLoc = updatedCatLoc;
                    distToCat = myLoc.distanceSquaredTo(closestCatLoc);
                }
            }
        }

        // Execute kiting behavior
        performKiting(myLoc, closestCatLoc, distToCat);
    }

    /**
     * Stay between KITE_SAFE_DISTANCE_MIN and KITE_SAFE_DISTANCE_MAX from the cat,
     * using intelligent strategy selection for directional kiting.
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

        // Select the best kiting strategy based on current game state
        currentKiteStrategy = selectKiteStrategy(myLoc, catLoc);

        // Determine movement direction based on distance management
        Direction moveDir;

        // STEP 1: Distance Management - Safety is priority
        if (distToCat < Constants.KITE_SAFE_DISTANCE_MIN) {
            // Too close! Move away urgently
            Direction awayFromCat = myLoc.directionTo(catLoc).opposite();
            Direction strategicDir = getKiteDirection(currentKiteStrategy, myLoc, catLoc);

            // Heavily favor moving away from cat, but blend with strategy
            moveDir = blendDirections(awayFromCat, strategicDir);
            Debug.addIndicatorString("CLOSE!");
        }
        else if (distToCat > Constants.KITE_SAFE_DISTANCE_MAX) {
            // Too far! Move closer to maintain engagement
            Direction towardCat = myLoc.directionTo(catLoc);
            Direction strategicDir = getKiteDirection(currentKiteStrategy, myLoc, catLoc);

            // Blend approach with strategic direction
            moveDir = blendDirections(towardCat, strategicDir);
            Debug.addIndicatorString("FAR");
        }
        else {
            // STEP 2: In sweet spot - use strategic direction
            moveDir = getKiteDirection(currentKiteStrategy, myLoc, catLoc);

            // Slight bias away from cat to maintain distance
            Direction awayFromCat = myLoc.directionTo(catLoc).opposite();
            moveDir = blendDirections(moveDir, awayFromCat);
        }

        // STEP 3: Execute movement
        Direction moved = MovementManager.fuzzyMove(moveDir);

        // STEP 3.5: Try to squeak to attract the cat (if at safe distance)
        tryAttractCatWithSqueak(myLoc, catLoc, distToCat);

        // STEP 4: Turn to keep cat in vision after moving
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
     * Try to squeak to attract the cat while kiting.  */
    private void tryAttractCatWithSqueak(MapLocation myLoc, MapLocation catLoc, int distToCat) throws GameActionException {
        if (!Robot.rc.isActionReady()) {
            return;
        }

        if (distToCat < Constants.KITE_SQUEAK_MIN_DISTANCE || distToCat > Constants.KITE_SQUEAK_MAX_DISTANCE) {
            return;
        }

        Robot.rc.squeak(1);
        Debug.addIndicatorString(" SQUEAK!");
    }

    /**
     * Get the location of the rat king that spawned this baby rat.
     *
     * @return MapLocation of the rat king, or null if not found
     */
    private MapLocation getRatKingLocation() {
        try {
            if (spawnerRatKingIndex != null) {
                Comms.TaggedRatKingLocation tagged = Comms.readTaggedRatKingLoc(spawnerRatKingIndex);
                return (tagged != null) ? tagged.location() : null;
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
            return Robot.RNG.nextBoolean() ? dir1.rotateRight():dir1.rotateLeft();
        } else {
            // Blend toward the closer one
            return diff < 4 ? dir1.rotateRight():dir1.rotateLeft();
        }
    }

    /**
     * Exit kiting and return to appropriate state.
     */
    private void exitKiting() throws GameActionException {
        // If carrying cheese, return it
        if (Robot.rc.getRawCheese() > 0) {
            currentState = State.RETURNING;
        } else {
            currentState = State.EXPLORING;
        }
    }

    /**
     * Check if this baby rat should kite a cat.
     *
     * @return true if there's a cat nearby and conditions are right for kiting
     */
    private boolean shouldKite() {
        int currentCheese = Robot.rc.getRawCheese();

        // Don't kite if carrying too much cheese
        if (currentCheese > Constants.KITE_MAX_CHEESE) {
            return false;
        }

        MapLocation myLoc = Robot.rc.getLocation();

        // OPTIMIZATION: Only check visible cats (not semi-persistent)
        // This saves ~100+ bytecode per turn when not kiting
        MapLocation closestCatLoc = MapData.getClosestVisibleCat(myLoc);

        if (closestCatLoc == null) {
            return false; // No visible cats
        }

        int closestCatDist = myLoc.distanceSquaredTo(closestCatLoc);

        // If we found a close enough cat, check if we should kite it
        if (closestCatDist <= Constants.KITE_THREAT_DISTANCE) {
            // Check if we're positioned to lead cat away from king
            if (!isPositionedToKiteAway(myLoc, closestCatLoc)) {
                return false;
            }

            return true;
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
                Comms.TaggedRatKingLocation tagged = Comms.readTaggedRatKingLoc(i);
                if (tagged != null) {
                    MapLocation kingLoc = tagged.location();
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

    // ============================================================================
    // KITING STRATEGY SELECTION AND HELPERS
    // ============================================================================

    /**
     * Select the best kiting strategy based on current game state.
     * OPTIMIZED: Cache kingLoc to avoid multiple comms reads.
     */
    private KiteStrategy selectKiteStrategy(MapLocation myLoc, MapLocation catLoc) {
        // Cache king location (avoid multiple comms reads)
        MapLocation kingLoc = getRatKingLocation();

        // Priority 1: If rat king is very close and threatened, protect it
        if (kingLoc != null) {
            int catToKing = catLoc.distanceSquaredTo(kingLoc);
            if (catToKing < Constants.KITE_KING_PROTECTION_RANGE) {
                return KiteStrategy.AWAY_FROM_KING;
            }
        }

        // Priority 2: If we have ally cluster nearby, lead cat away from them
        if (hasNearbyAllyClusters(myLoc)) {
            return KiteStrategy.AWAY_FROM_ALLIES;
        }

        // Priority 3: If cat is isolated and we're near enemy territory, aggressive kite
        MapLocation enemyKing = getEnemyRatKingLocation();
        if (enemyKing != null) {
            int myToEnemy = myLoc.distanceSquaredTo(enemyKing);
            if (myToEnemy < Constants.KITE_AGGRESSIVE_RANGE) {
                return KiteStrategy.TOWARD_ENEMY;
            }
        }

        // Priority 4: Default to perpendicular/neutral kiting
        return KiteStrategy.PERPENDICULAR;
    }

    /**
     * Check if there are nearby ally clusters to protect.
     */
    private boolean hasNearbyAllyClusters(MapLocation myLoc) {
        RobotInfo[] allies = MapData.getAllyBots();
        int nearbyCount = 0;

        for (RobotInfo ally : allies) {
            if (ally.getType().isBabyRatType() &&
                myLoc.distanceSquaredTo(ally.getLocation()) <= Constants.KITE_ALLY_CLUSTER_RANGE) {
                nearbyCount++;
            }
        }

        return nearbyCount >= Constants.KITE_ALLY_CLUSTER_THRESHOLD;
    }

    /**
     * Get enemy rat king location if available.
     */
    private MapLocation getEnemyRatKingLocation() {
        // First check visible enemies
        RobotInfo[] enemyKings = MapData.getEnemyRatKings();
        if (enemyKings.length > 0) {
            return enemyKings[0].getLocation();
        }

        // Could also check comms for enemy king locations if we track them
        // For now, return null
        return null;
    }

    /**
     * Get the strategic direction to kite based on the selected strategy.
     */
    private Direction getKiteDirection(KiteStrategy strategy, MapLocation myLoc, MapLocation catLoc)
            throws GameActionException {
        return switch(strategy) {
            case AWAY_FROM_KING -> calcAwayFromKing(myLoc, catLoc);
            case TOWARD_ENEMY -> calcTowardEnemy(myLoc, catLoc);
            case AWAY_FROM_ALLIES -> calcAwayFromAllies(myLoc, catLoc);
            case PERPENDICULAR -> calcPerpendicular(myLoc, catLoc);
            case TOWARD_MAP_EDGE -> calcTowardMapEdge(myLoc, catLoc);
            case CUSTOM -> calcTowardCustomTarget(myLoc, catLoc);
        };
    }

    /**
     * Calculate direction to kite away from our rat king.
     */
    private Direction calcAwayFromKing(MapLocation myLoc, MapLocation catLoc) throws GameActionException {
        MapLocation kingLoc = getRatKingLocation();
        if (kingLoc != null) {
            return myLoc.directionTo(kingLoc).opposite();
        }
        // Fallback to perpendicular if no king info
        return calcPerpendicular(myLoc, catLoc);
    }

    /**
     * Calculate direction to kite toward enemy territory.
     */
    private Direction calcTowardEnemy(MapLocation myLoc, MapLocation catLoc) throws GameActionException {
        MapLocation enemyKing = getEnemyRatKingLocation();
        if (enemyKing != null) {
            return myLoc.directionTo(enemyKing);
        }
        // Fallback: kite toward opposite side of map from our king
        MapLocation ourKing = getRatKingLocation();
        if (ourKing != null) {
            return myLoc.directionTo(ourKing).opposite();
        }
        return calcPerpendicular(myLoc, catLoc);
    }

    /**
     * Calculate direction to kite away from ally clusters.
     */
    private Direction calcAwayFromAllies(MapLocation myLoc, MapLocation catLoc) {
        RobotInfo[] allies = MapData.getAllyBots();

        // Calculate centroid of nearby allies
        int sumX = 0, sumY = 0, count = 0;
        for (RobotInfo ally : allies) {
            if (ally.getType().isBabyRatType() &&
                myLoc.distanceSquaredTo(ally.getLocation()) <= Constants.KITE_ALLY_CLUSTER_RANGE) {
                MapLocation allyLoc = ally.getLocation();
                sumX += allyLoc.x;
                sumY += allyLoc.y;
                count++;
            }
        }

        if (count > 0) {
            MapLocation centroid = new MapLocation(sumX / count, sumY / count);
            return myLoc.directionTo(centroid).opposite();
        }

        // Fallback to perpendicular
        return calcPerpendicular(myLoc, catLoc);
    }

    /**
     * Calculate perpendicular direction (neutral kiting).
     */
    private Direction calcPerpendicular(MapLocation myLoc, MapLocation catLoc) {
        Direction awayFromCat = myLoc.directionTo(catLoc).opposite();
        // Randomly pick left or right perpendicular
        return Robot.RNG.nextBoolean() ? awayFromCat.rotateLeft().rotateLeft() :
                                          awayFromCat.rotateRight().rotateRight();
    }

    /**
     * Calculate direction toward map edges.
     */
    private Direction calcTowardMapEdge(MapLocation myLoc, MapLocation catLoc) {
        // Find nearest edge
        int distToLeft = myLoc.x;
        int distToRight = Robot.W - myLoc.x - 1;
        int distToTop = myLoc.y;
        int distToBottom = Robot.H - myLoc.y - 1;

        int minDist = Math.min(Math.min(distToLeft, distToRight), Math.min(distToTop, distToBottom));

        if (minDist == distToLeft) return Direction.WEST;
        if (minDist == distToRight) return Direction.EAST;
        if (minDist == distToTop) return Direction.SOUTH;
        return Direction.NORTH;
    }

    /**
     * Calculate direction toward custom target.
     */
    private Direction calcTowardCustomTarget(MapLocation myLoc, MapLocation catLoc) {
        if (customKiteTarget != null) {
            return myLoc.directionTo(customKiteTarget);
        }
        // Fallback
        return calcPerpendicular(myLoc, catLoc);
    }
}
