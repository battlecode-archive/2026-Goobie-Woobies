package v09_NoShotMarcusBeatsUs;

import battlecode.common.*;
import v09_NoShotMarcusBeatsUs.Movement.MovementManager;
import v09_NoShotMarcusBeatsUs.UnitModules.*;

/**
 * Baby rat unit implementation.
 */
public class BabyRat extends Robot {
    //region ============= ENUMS =============

    public enum State {
        EXPLORING("EX"),
        CHEESING("CH"),
        COMBAT_RAT("CBR"),
        COMBAT_CAT("CBC"),
        CARRYING_RAT("CR"),
        CARRIED_OR_THROWN("COT"),
        RETURNING("RT");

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

    //endregion

    //region ============= FIELDS =============

    State currentState;

    // Exploring
//     if our explore target is a symm getTarget(), once we explore this, report findings back to king
//    public boolean hasSymmTarget = false;

    // Cheese-related state
    private boolean rotatingForCheese = false;
    private int rotationsForCheese = 0;
    private MapLocation currentCheeseTarget = null;

    // Kiting state
    private static final int MAX_TURNS_WITHOUT_CAT = 3;
    private KiteStrategy currentKiteStrategy = KiteStrategy.AWAY_FROM_KING;
    private final MapLocation customKiteTarget = null;

    // Per-turn caches to avoid repeated computations
    private MapLocation cachedRatKingLoc = null;
    private int cachedRatKingLocTurn = -1;

    // Semi-persistent packed query cache (to avoid re-scanning in the same turn)
    private long[] cachedSemiEnemyRats = null;
    private int cachedSemiEnemyRatsRound = -1;

    // Scanning state - for looking around while moving
    private boolean shouldReturnToMovementDirection = false;
    private Direction movementDirectionBeforeScan = null;

    //endregion

    //region ============= CONSTRUCTOR =============

    public BabyRat(RobotController rc) throws GameActionException {
        super(rc);
        currentState = State.EXPLORING;
    }

    //endregion

    //region ============= LIFECYCLE METHODS =============

    @Override
    void beforeTurn() throws GameActionException {
        if (Robot.turnCount == 0) {
            identifySpawnerRatKing();
            if (!SymmetryManager.isSymmetryDetermined())
                SymmetryManager.setBase(Comms.getClosestRatKing(rc.getLocation()));
        }

        // Sync symmetry from global array before processing squeaks (if not already determined)
        Comms.syncSymmetryFromGlobalArray();

        // Process all squeaks (updates SymmetryManager and MapData)
        Comms.processAllSqueaks();
        checkSpawnRatKingAlive();

        if (turnCount > 1) {
            SymmetryManager.checkSym();
        }
    }

    @Override
    public void turn() throws GameActionException {
        decideTurnStartingState();
        Debug.addIndicatorString(String.format("Starting:%s", currentState.name));
        switch (currentState) {
            case EXPLORING -> runExploring();
            case CHEESING -> runCheesing();
            case COMBAT_RAT -> runCombatRat();
            case COMBAT_CAT -> runCombatCat();
            case CARRYING_RAT -> runCarryingRat();
            case CARRIED_OR_THROWN -> runCarriedOrThrow();
            case RETURNING -> runReturning();
        }
    }

    @Override
    void afterTurn() throws GameActionException {
        MapLocation myLoc = Robot.rc.getLocation();

//        Debug.println("\tGANG SLIME");

        // Squeak all buffered info at end of turn (only once per turn)
        // Priority: squeak to rat king buffer > general tagged locs buffer, and always symmetry info
        Comms.squeakBufferedInfoAtEndOfTurn();

//        // Place rat traps near enemy rats (only when we have good cheese reserves!)
//        if (Robot.rc.isActionReady() && Robot.rc.getAllCheese() >= 50) { // Require 50 cheese minimum
//            RobotInfo[] enemyRats = MapData.getCachedEnemyBabyRats();
//            if (enemyRats.length > 0) {
//                // Find closest enemy rat
//                RobotInfo closestEnemy = Util.closestRobotInfo(myLoc, enemyRats);
//                MapLocation enemyLoc = closestEnemy.getLocation();
//
//                // Only place trap if enemy is close (within 8 tiles)
//                if (myLoc.distanceSquaredTo(enemyLoc) <= 8) {
//                    Direction toEnemy = myLoc.directionTo(enemyLoc);
//                    MapLocation trapLoc = BuildManager.fuzzyBuild(myLoc, toEnemy, Buildable.RAT_TRAP);
//                    if (trapLoc != null) {
//                        Debug.addIndicatorString("trap@" + trapLoc);
//                    }
//                }
//            }
//        }

        // Build cat traps near cats
        for (RobotInfo cat : MapData.getCachedCats()) {
            int tilesToCat = Util.chebyshevDistanceTo2x2(myLoc, cat.getLocation());
            Debug.setIndicatorLine(myLoc, cat.getLocation(), 255, 0, 0);

            if (tilesToCat <= 2) {
                BuildManager.fuzzyBuild(myLoc, myLoc.directionTo(cat.getLocation()), Buildable.CAT_TRAP);
            }
        }

        // Attack cats and enemy rats if possible
        if (Robot.rc.isActionReady()) {
            for (RobotInfo cat : MapData.getCachedCats()) {
                if (tryBite(cat, true)) {
                    Debug.addIndicatorString("bitC");
                    break;
                }
            }

            if (Robot.rc.isActionReady()) {
                for (RobotInfo enemyRat : MapData.getEnemyBots()) {
                    if (tryBite(enemyRat, true)) {
                        break;
                    }
                }
            }
        }

//        Comms.isRatKingAlive(0);
    }

    //endregion

    //region ============= STATE DECISION =============

    /**
     * Decide whether to stay in current state, or switch to a different state.
     * <p>
     * While state transitions are still handled within states themselves, this acts as a global override for
     * switching states, for conditions that require switching states REGARDLESS of what state we are currently in.
     */
    private void decideTurnStartingState() throws GameActionException {
        // PRIORITY 1: Check if we're being carried or thrown (highest priority - can't do anything else)
        if (Robot.rc.isBeingCarried() || Robot.rc.isBeingThrown()) {
            currentState = State.CARRIED_OR_THROWN;
            return;
        }

        // PRIORITY 2: If symm is not known, and we know symm, return to ratking to tell gang
        if (SymmetryManager.isSymmetryDetermined() && !Comms.isSymmetryGloballyKnown()) {
            currentState = State.RETURNING;
            Debug.addIndicatorString(Debug.INFO, "->" + currentState);
            return;
        }

        // PRIORITY 3: Check if we're carrying another rat
        if (Robot.rc.getCarrying() != null) {
            currentState = State.CARRYING_RAT;
            Debug.addIndicatorString(Debug.INFO, "->" + currentState);
            return;
        }

        // PRIORITY 4: Check for visible cats first (cheap check using cached data)
        RobotInfo[] cats = MapData.getCachedCats();
        if (cats.length > 0 && currentState != State.COMBAT_CAT && shouldKite()) {
            currentState = State.COMBAT_CAT;
            Debug.addIndicatorString(Debug.INFO, "->" + currentState);
            return;
        }

        // PRIORITY 5: Check for visible enemy rats first (cheap)
        RobotInfo[] enemyRats = MapData.getCachedEnemyBabyRats();
        if (enemyRats.length > 0) {
            currentState = State.COMBAT_RAT;
            Debug.addIndicatorString(Debug.INFO, "->" + currentState);
            return;
        }

        // Semi-persistent scan (packed longs). If any exist, enter combat rat.
        // We reuse the same scan result later in runCombatRat() to avoid re-scanning.
        if (Robot.rc.getRoundNum() > 2) {
            MapLocation myLoc = Robot.rc.getLocation();
            cachedSemiEnemyRats = MapData.getSemiEnemyBabyRats(myLoc, 17);
            cachedSemiEnemyRatsRound = Robot.rc.getRoundNum();
            if (cachedSemiEnemyRats.length > 0) {
                currentState = State.COMBAT_RAT;
                Debug.addIndicatorString(Debug.INFO, "->" + currentState);
            }
        }
    }

    //endregion

    //region ============= STATE IMPLEMENTATIONS =============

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

//        if (exploreTarget == null || myLoc.isWithinDistanceSquared(exploreTarget, 4)) {
//            exploreTarget = chooseNewExploreTarget(myLoc);
//        }

        if (exploreTarget == null || MapData.hasSeen(exploreTarget)) {

            exploreTarget = chooseNewExploreTarget(myLoc);
        }

        Direction targetDir = myLoc.directionTo(exploreTarget);
        MovementManager.bugnavMoveTo(exploreTarget, true, true);

        tryScanWhileMoving(targetDir);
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
                Direction targetDir = myLoc.directionTo(nearestCheese);
                MovementManager.bugnavMoveTo(nearestCheese, true, true);
                // Scanning disabled - was slowing movement
                // tryScanWhileMoving(targetDir);
            }
        } else {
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
                // Lightweight update - only refresh map infos for cheese finding
                MapData.updateMapInfosLite();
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

    public void runCombatRat() throws GameActionException {
        MapLocation myLoc = Robot.rc.getLocation();
        // First check cached enemy baby rats
        RobotInfo[] cachedEnemyRats = MapData.getCachedEnemyBabyRats();
        RobotInfo nearestEnemyInfo = Util.closestRobotInfo(myLoc, cachedEnemyRats);
        MapLocation nearestEnemy = (nearestEnemyInfo != null) ? nearestEnemyInfo.getLocation() : null;

        // If no cached enemies, check semi-persistent data
        if (nearestEnemy == null) {
            long[] enemyRatsPacked;
            int round = Robot.rc.getRoundNum();
            if (cachedSemiEnemyRatsRound == round && cachedSemiEnemyRats != null) {
                enemyRatsPacked = cachedSemiEnemyRats;
            } else {
                enemyRatsPacked = MapData.getSemiEnemyBabyRats(myLoc, 17);
                cachedSemiEnemyRats = enemyRatsPacked;
                cachedSemiEnemyRatsRound = round;
            }

            if (enemyRatsPacked.length > 0) {
                int bestIdx = -1;
                int bestDist = Integer.MAX_VALUE;
                int mx = myLoc.x;
                int my = myLoc.y;
                for (int i = 0; i < enemyRatsPacked.length; i++) {
                    long e = enemyRatsPacked[i];
                    int ex = MapData.semiEntryX(e);
                    int ey = MapData.semiEntryY(e);
                    int dx = ex - mx;
                    int dy = ey - my;
                    int dist = dx * dx + dy * dy;
                    if (dist < bestDist) {
                        bestDist = dist;
                        bestIdx = i;
                    }
                }
                if (bestIdx >= 0) {
                    long best = enemyRatsPacked[bestIdx];
                    nearestEnemy = new MapLocation(MapData.semiEntryX(best), MapData.semiEntryY(best));
                }
            }
        }

        // If no enemies found, exit combat
        if (nearestEnemy == null) {
            Debug.addIndicatorString("->EX");
            currentState = State.EXPLORING;
            return;
        }

        if (rc.getLocation().isWithinDistanceSquared(nearestEnemy, 2)) {
            if (tryCarry(nearestEnemy)) {
                currentState = State.CARRYING_RAT;
                Debug.addIndicatorString("->CR");
                return;
            } else {
                // Only try flanking if we have RobotInfo (not from semi-persistent data)
                if (nearestEnemyInfo != null) {
                    Direction flankingMove = Util.determineVunerableRatAngle(nearestEnemyInfo);
                    if (flankingMove != null) {
                        MovementManager.fuzzyMove(flankingMove);
                    }
                }
                if (rc.getLocation().isWithinDistanceSquared(nearestEnemy, 2)) {
                    if (!rc.canCarryRat(nearestEnemy)) {
                        tryTurn(rc.getLocation().directionTo(nearestEnemy));
                    }
                    if (tryCarry(nearestEnemy)) {
                        currentState = State.CARRYING_RAT;
                        Debug.addIndicatorString("->CR");
                        return;
                    }
                }
            }
        }

        if (MapData.nearbyFriendCount() >= cachedEnemyRats.length) {
            MovementManager.fuzzyMove(nearestEnemy);
        }

        // Attack if possible
        if (tryBite(nearestEnemy, true)) {
            Debug.addIndicatorString("atk:" + nearestEnemy.x + "," + nearestEnemy.y);
        }
    }

    public void runCombatCat() throws GameActionException {
        MapLocation myLoc = Robot.rc.getLocation();

        // OPTIMIZATION: Use lighter-weight vision-only check first
        MapLocation closestCatLoc = MapData.getClosestVisibleCat(myLoc);

        // Only use expensive semi-persistent search if no cat in vision
        if (closestCatLoc == null) {
            long catEntry = MapData.getSemiClosestCat(myLoc);
            if (catEntry != 0L) {
                closestCatLoc = new MapLocation(MapData.semiEntryX(catEntry), MapData.semiEntryY(catEntry));
            }
        }

        if (closestCatLoc == null) {
            exitKiting();
            return;
        }

        int distToCat = myLoc.distanceSquaredTo(closestCatLoc);

        // Try to turn toward cat to keep it in vision
        if (Robot.rc.canTurn()) {
            Direction toCat = myLoc.directionTo(closestCatLoc);
            Direction currentDir = Robot.rc.getDirection();

            // Only turn if not already facing roughly toward cat
            if (!currentDir.equals(toCat) &&
                !currentDir.rotateLeft().equals(toCat) &&
                !currentDir.rotateRight().equals(toCat)) {
                Robot.rc.turn(toCat);
                // Lightweight update - only refresh cat positions after turning
                MapData.updateCatsOnly();

                // Update cat position from fresh data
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

    public void runCarryingRat() throws GameActionException {
        // TODO: need better micro on what to do with a held rat
        //  - throwing at a wall/dirt(/enemy?) is best, so want to do that
        //  - even taking time to place dirt, back up, then throw rat into that, is that the tech?
//        if (Robot.rc.getCarrying() == null) {
//            currentState = State.EXPLORING;
//            return;
//        }
//
//        MapLocation myLoc = Robot.rc.getLocation();
//        MapLocation closestKing = Comms.getClosestRatKing(myLoc);
//        Direction dirToKing = myLoc.directionTo(closestKing);
//        if (closestKing != null) {
//            tryTurn(dirToKing.opposite());
//            if (rc.getDirection() == dirToKing.opposite()) {
//                Debug.println("THRW");
//                tryThrow();
//            }
//        }

        // Check if we're still carrying a rat (use direct API call instead of iteration)
        if (Robot.rc.getCarrying() == null) {
            // No longer carrying a rat, return to exploring
            currentState = State.EXPLORING;
            return;
        }

        // Move toward rat king to deliver the carried rat
        MapLocation myLoc = Robot.rc.getLocation();
        MapLocation closestKing = Comms.getClosestRatKing(myLoc);
        if (closestKing != null) {
            Direction targetDir = myLoc.directionTo(closestKing);
            MovementManager.bugnavMoveTo(closestKing, true, true);
            // Scanning disabled - was slowing movement
            // tryScanWhileMoving(targetDir);
        } else {
            // No king found, just explore
            currentState = State.EXPLORING;
        }
    }

    public void runCarriedOrThrow() throws GameActionException {
        // We're being carried or thrown - can't do anything
        // Just wait until we're no longer being carried
        MapLocation myLoc = Robot.rc.getLocation();
        RobotInfo myInfo = Robot.rc.senseRobotAtLocation(myLoc);

        if (myInfo == null || myInfo.getCarryingRobot() == null) {
            // No longer being carried, return to exploring
            currentState = State.EXPLORING;
        }
        // Otherwise, do nothing - we're being carried
    }

    public void runReturning() throws GameActionException {
        MapLocation myLoc = Robot.rc.getLocation();
        MapLocation closestKing = Comms.getClosestRatKing(myLoc);
        assert closestKing != null;
        Direction dirFromKing = closestKing.directionTo(myLoc);
        MapLocation closestPartOfKingWithinVision = closestKing.add(dirFromKing);
        if (rc.getDirection() != dirFromKing.opposite()) {
            closestPartOfKingWithinVision = closestPartOfKingWithinVision.add(rc.getDirection());
        }
        if (Robot.rc.canTransferCheese(closestPartOfKingWithinVision, Robot.rc.getRawCheese())) {
            Robot.rc.transferCheese(closestPartOfKingWithinVision, Robot.rc.getRawCheese());
            Debug.addIndicatorString("->EX");
            currentState = State.EXPLORING;
        } else {
            Direction targetDir = myLoc.directionTo(closestKing);
            MovementManager.bugnavMoveTo(closestKing, true, true);
            // Scanning disabled - was slowing movement
            // tryScanWhileMoving(targetDir);
        }
    }

    //endregion

    //region ============= RAT KING HELPERS =============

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
     * Get the location of the rat king that spawned this baby rat.
     *
     * @return MapLocation of the rat king, or null if not found
     */
    private MapLocation getRatKingLocation() {
        // Return cached value if still valid this turn
        if (cachedRatKingLocTurn == Robot.turnCount) {
            return cachedRatKingLoc;
        }

        cachedRatKingLocTurn = Robot.turnCount;
        cachedRatKingLoc = null;

        try {
            if (spawnerRatKingIndex != null) {
                Comms.TaggedRatKingLocation tagged = Comms.readTaggedRatKingLoc(spawnerRatKingIndex);
                cachedRatKingLoc = (tagged != null) ? tagged.location() : null;
            }
        } catch (GameActionException e) {
            if (Debug.FAIL_FAST)
                throw new IllegalStateException("we should be able to read king rats loc!!");
            // Failed to read, return null
        }
        return cachedRatKingLoc;
    }

    //endregion

    //region ============= CAT KITING =============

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
                    // Lightweight update - only refresh cat positions
                    MapData.updateCatsOnly();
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
        } else if (distToCat > Constants.KITE_SAFE_DISTANCE_MAX) {
            // Too far! Move closer to maintain engagement
            Direction towardCat = myLoc.directionTo(catLoc);
            Direction strategicDir = getKiteDirection(currentKiteStrategy, myLoc, catLoc);

            // Blend approach with strategic direction
            moveDir = blendDirections(towardCat, strategicDir);
        } else {
            // STEP 2: In sweet spot - use strategic direction
            moveDir = getKiteDirection(currentKiteStrategy, myLoc, catLoc);

            // Slight bias away from cat to maintain distance
            Direction awayFromCat = myLoc.directionTo(catLoc).opposite();
            moveDir = blendDirections(moveDir, awayFromCat);
        }

        // STEP 3: Execute movement
        MovementManager.fuzzyMove(moveDir);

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
                // Lightweight update - only refresh cat positions
                MapData.updateCatsOnly();
            }
        }
    }

    /**
     * Try to squeak to attract the cat while kiting.
     */
    private void tryAttractCatWithSqueak(MapLocation myLoc, MapLocation catLoc, int distToCat) throws GameActionException {
        if (!Robot.rc.isActionReady()) {
            return;
        }

        if (distToCat < Constants.KITE_SQUEAK_MIN_DISTANCE || distToCat > Constants.KITE_SQUEAK_MAX_DISTANCE) {
        }

//        Robot.rc.squeak(1);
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
        MapLocation myLoc = Robot.rc.getLocation();
        int currentCheese = Robot.rc.getRawCheese();

        // Don't kite if carrying too much cheese
        if (currentCheese > Constants.KITE_MAX_CHEESE) {
            return false;
        }

        MapLocation closestCatLoc = MapData.getClosestVisibleCat(myLoc);

        if (closestCatLoc == null) {
            return false; // No visible cats
        }

        int closestCatDist = myLoc.distanceSquaredTo(closestCatLoc);

        // If we found a close enough cat, check if we should kite it
        if (closestCatDist <= Constants.KITE_THREAT_DISTANCE) {
            // Check if we're positioned to lead cat away from king
            return isPositionedToKiteAway(myLoc, closestCatLoc);
        }

        return false;
    }

    /**
     * Check if we're between the cat and our rat king.
     * Simple rule: Don't kite if we're closer to king than cat is.
     * Uses cached rat king location to avoid expensive comms reads.
     */
    private boolean isPositionedToKiteAway(MapLocation myLoc, MapLocation catLoc) {
        // Use cached rat king location (much cheaper than iterating through all 5)
        MapLocation kingLoc = getRatKingLocation();
        if (kingLoc != null) {
            int myToKing = myLoc.distanceSquaredTo(kingLoc);
            int catToKing = catLoc.distanceSquaredTo(kingLoc);

            // If I'm closer to king than cat is, I'm between them - DON'T KITE
            return myToKing >= catToKing;
        }
        return true;
    }

    //endregion

    //region ============= KITING STRATEGY =============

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

        return KiteStrategy.PERPENDICULAR;
    }

    /**
     * Check if there are nearby ally clusters to protect.
     */
    private boolean hasNearbyAllyClusters(MapLocation myLoc) {
        RobotInfo[] allies = MapData.getCachedAllyBots();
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
        RobotInfo[] enemyKings = MapData.getCachedEnemyRatKings();
        if (enemyKings.length > 0) {
            return enemyKings[0].getLocation();
        }

        return null;
    }

    /**
     * Get the strategic direction to kite based on the selected strategy.
     */
    private Direction getKiteDirection(KiteStrategy strategy, MapLocation myLoc, MapLocation catLoc)
        throws GameActionException {
        return switch (strategy) {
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
        RobotInfo[] allies = MapData.getCachedAllyBots();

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
     * Determines the best direction to turn for scanning while moving.
     * The goal is to maximize the area we can see by turning perpendicular to our movement direction.
     */
    private Direction calculateScanDirection(Direction movementDir) {
        if (movementDir == null || movementDir == Direction.CENTER) {
            return null;
        }

        Direction scanDir;
        if (Robot.clockwisePriority) {
            scanDir = movementDir.rotateRight().rotateRight();
        } else {
            scanDir = movementDir.rotateLeft().rotateLeft();
        }

        return scanDir;
    }

    /**
     * Attempts to perform a scanning turn while moving.
     * Called after movement to look around if we didn't turn this turn.
     *
     * @param movementDir The direction we just moved or are trying to move
     */
    public void tryScanWhileMoving(Direction movementDir) throws GameActionException {
        // If we need to return to our movement direction from last turn's scan
        if (shouldReturnToMovementDirection && movementDirectionBeforeScan != null) {
            if (tryTurn(movementDirectionBeforeScan)) {
                Debug.addIndicatorString("scan:back");
                MapData.updateMapInfosLite();
            }
            shouldReturnToMovementDirection = false;
            movementDirectionBeforeScan = null;
            return;
        }

        // Only scan if we can turn and haven't turned yet this turn
        if (!Robot.rc.canTurn()) {
            return;
        }

        Direction scanDir = calculateScanDirection(movementDir);
        if (scanDir == null) {
            return;
        }

        Direction currentDir = Robot.rc.getDirection();
        if (currentDir.equals(scanDir)) {
            return;
        }

        // Perform the scan turn
        if (tryTurn(scanDir)) {
            Debug.addIndicatorString("scan:" + scanDir);
            MapData.updateMapInfosLite();
            MapData.updateRobots();

            shouldReturnToMovementDirection = true;
            movementDirectionBeforeScan = movementDir;
        }
    }

    //endregion
}
