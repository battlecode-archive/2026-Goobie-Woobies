package v05_AlreadyUp;

import battlecode.common.*;
import v05_AlreadyUp.Movement.MovementManager;
import v05_AlreadyUp.UnitModules.*;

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

    // Symmetry reporting state
    // Tracks which symmetry we're trying to report to rat king (ROTATIONAL, VERTICAL, or HORIZONTAL)
    // null = not trying to report any symmetry
    private Integer symmetryToReport = null;
    // Track when we successfully squeaked symmetry info (turn number)
    // Used to verify on next turn that it got written to shared array
    private int turnWhenSqueakedSymmetry = -1;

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
        if (Robot.turnCount == 0 || Robot.turnCount == 1) {
            identifySpawnerRatKing();
        }
        checkSpawnRatKingAlive();
        
        // Check if we squeaked symmetry info last turn - verify it got written to shared array
        checkIfSqueakedSymmetryWasWritten();
        
        // Check if we discovered a new broken symmetry that needs to be reported
        checkForNewBrokenSymmetry();
        
        // Check if the symmetry we're trying to report has already been reported
        checkIfSymmetryAlreadyReported();
    }

    @Override
    public void turn() throws GameActionException {
        decideTurnStartingState();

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

        // Build cat traps near cats
        for (RobotInfo cat : MapData.getCachedCats()) {
            int tilesToCat = Util.chebyshevDistanceTo2x2(myLoc, cat.getLocation());
            Debug.setIndicatorLine(myLoc, cat.getLocation(), 255, 0, 0);

            if (tilesToCat <= 2) {
                BuildManager.fuzzyBuild(myLoc, myLoc.directionTo(cat.getLocation()), Robot.Buildable.CAT_TRAP);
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

        // Try to squeak buffered info to rat king
        Comms.trySqueakBufferedInfoToKing();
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

        // PRIORITY 2: Check if we're carrying another rat
        if (Robot.rc.getCarrying() != null) {
            currentState = State.CARRYING_RAT;
            Debug.addIndicatorString(Debug.INFO, "->" + currentState);
            return;
        }

        // PRIORITY 3: Check for visible cats first (cheap check using cached data)
        RobotInfo[] cats = MapData.getCachedCats();
        if (cats.length > 0 && currentState != State.COMBAT_CAT && shouldKite()) {
            currentState = State.COMBAT_CAT;
            Debug.addIndicatorString(Debug.INFO, "->" + currentState);
            return;
        }

                
        // PRIORITY 4: If we have symmetry info to report, return to rat king
        if (symmetryToReport != null) {
            currentState = State.RETURNING;
            int robotId = Robot.rc.getID();
            if (robotId == 10661 || robotId == 1) {
                Debug.println("Baby rat " + robotId + " entering RETURNING state to report: " + Symmetry.getSymmetryName(symmetryToReport));
            }
            Debug.addIndicatorString(Debug.INFO, "->" + currentState + " (symm:" + Symmetry.getSymmetryName(symmetryToReport) + ")");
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
        MapLocation nearestEnemy = (nearestEnemyInfo != null) ? nearestEnemyInfo.getLocation():null;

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
                int lowestHealth = Integer.MAX_VALUE;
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
            if (rc.canCarryRat(nearestEnemy)) {
                rc.carryRat(nearestEnemy);
            } else {

                // Move toward enemy
                MovementManager.bugnavMoveTo(nearestEnemy, true, true);
            }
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
            MovementManager.bugnavMoveTo(closestKing, true, true);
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
        
        if (closestKing == null) {
            // No rat king found, go back to exploring
            if (Debug.FAIL_FAST)
                throw new IllegalStateException("No closest rat king found!!! Shouldn't happen");
            currentState = State.EXPLORING;
            symmetryToReport = null;
            return;
        }

        // If we're returning for symmetry, prioritize that over cheese
        // Otherwise, move toward rat king (for cheese transfer)
        if (symmetryToReport == null) {
            // Just returning for cheese - normal behavior
            MovementManager.bugnavMoveTo(closestKing, true, true);
        } else {
            // Returning for symmetry - move toward king
            MovementManager.bugnavMoveTo(closestKing, true, true);
        }

        // If we have cheese, try to transfer it first
        int cheeseAmount = Robot.rc.getRawCheese();
        if (cheeseAmount > 0 && Robot.rc.canTransferCheese(closestKing, cheeseAmount)) {
            Robot.rc.transferCheese(closestKing, cheeseAmount);
            Debug.addIndicatorString("Transferred cheese");
            // After transferring cheese, continue with symmetry reporting if needed
        }

        // If we're returning to report symmetry info, check if we're close enough to squeak
        if (symmetryToReport != null) {
            int distSq = myLoc.distanceSquaredTo(closestKing);
            if (distSq <= Comms.SQUEAK_TO_KING_RANGE_SQ) {
                // We're in range to squeak, report the symmetry info
                int brokenBits = Symmetry.getBrokenBits();
                int bitToReport = 1 << symmetryToReport; // Convert symmetry type to bit mask
                
                // Check if this specific bit is already in shared array
                try {
                    int sharedBrokenBits = Comms.readBrokenSymmetries();
                    if ((sharedBrokenBits & bitToReport) != 0) {
                        // Already reported! Go back to exploring (unless we still have cheese)
                        Debug.addIndicatorString("Symm already reported");
                        symmetryToReport = null;
                        if (Robot.rc.getRawCheese() == 0) {
                            currentState = State.EXPLORING;
                        }
                        // If we still have cheese, we'll continue returning next turn
                        return;
                    }
                    
                    // Squeak the symmetry info to the rat king
                    // Pack with null locations since we're only reporting symmetry
                    int packed = Comms.packSqueakWithSymmInfo(Comms.NULL_TAGGED_LOCATION_INT, Comms.NULL_TAGGED_LOCATION_INT, brokenBits);
                    if (Robot.rc.squeak(packed)) {
                        Debug.addIndicatorString("Squeaked symm info to king");
                        // Track that we successfully squeaked - will verify next turn that it got written
                        turnWhenSqueakedSymmetry = Robot.turnCount;
                    }
                } catch (GameActionException e) {
                    // Failed to read/write, continue moving toward king
                }
            }
            return;
        }

        // Normal cheese returning behavior (no symmetry to report)
        if (cheeseAmount == 0) {
            // No cheese and no symmetry to report, go back to exploring
            currentState = State.EXPLORING;
        } else {
            // Still have cheese, move toward king
            MovementManager.bugnavMoveTo(closestKing, true, true);
        }
    }

    //endregion

    //region ============= SYMMETRY REPORTING =============

    /**
     * Check if we squeaked symmetry info last turn and verify it got written to shared array.
     * If it was written, clear our tracking and go back to exploring.
     */
    private void checkIfSqueakedSymmetryWasWritten() throws GameActionException {
        // Check if we squeaked symmetry info on the previous turn
        if (turnWhenSqueakedSymmetry >= 0 && turnWhenSqueakedSymmetry == Robot.turnCount - 1) {
            if (symmetryToReport != null) {
                int bitToReport = 1 << symmetryToReport;
                int sharedBrokenBits = Comms.readBrokenSymmetries();
                
                // Check if the symmetry we squeaked is now in the shared array
                if ((sharedBrokenBits & bitToReport) != 0) {
                    // Success! The rat king processed our squeak and wrote it to shared array
                    Debug.addIndicatorString("Symm " + Symmetry.getSymmetryName(symmetryToReport) + " confirmed in shared array");
                    symmetryToReport = null;
                    turnWhenSqueakedSymmetry = -1;
                    
                    // If we're in RETURNING state and have no cheese, go back to exploring
                    if (currentState == State.RETURNING && Robot.rc.getRawCheese() == 0) {
                        currentState = State.EXPLORING;
                    }
                } else {
                    // Not yet in shared array - might need to squeak again or wait
                    // Keep symmetryToReport set so we continue trying
                    Debug.addIndicatorString("Symm " + Symmetry.getSymmetryName(symmetryToReport) + " not yet in shared array");
                }
            } else {
                // symmetryToReport is null but we tracked a squeak - clear the tracking
                turnWhenSqueakedSymmetry = -1;
            }
        }
    }

    /**
     * Check if we discovered a new broken symmetry that needs to be reported to rat king.
     * If we find one that's not in the shared array, set symmetryToReport.
     */
    private void checkForNewBrokenSymmetry() throws GameActionException {
        // Only check if symmetry is not yet known
        if (Symmetry.isKnown()) {
            return;
        }

        // If we're already reporting a symmetry, don't check for new ones
        // (we'll check if the current one is still needed in checkIfSymmetryAlreadyReported)
        if (symmetryToReport != null) {
            return;
        }

        int localBrokenBits = Symmetry.getBrokenBits();
        if (localBrokenBits == 0) {
            return; // No broken symmetries yet
        }

        // Check shared array to see what's already reported
        int sharedBrokenBits = Comms.readBrokenSymmetries();
        
        // Find the first broken symmetry that's not in shared array
        for (int i = Symmetry.ROTATIONAL; i <= Symmetry.HORIZONTAL; i++) {
            int bitMask = 1 << i;
            // If this symmetry is broken locally but not in shared array
            if ((localBrokenBits & bitMask) != 0 && (sharedBrokenBits & bitMask) == 0) {
                symmetryToReport = i;
                int robotId = Robot.rc.getID();
                if (robotId == 10661 || robotId == 1) {
                    Debug.println("Baby rat " + robotId + " discovered new broken symmetry: " + Symmetry.getSymmetryName(i) + " (local=" + localBrokenBits + ", shared=" + sharedBrokenBits + ")");
                }
                Debug.addIndicatorString("Need to report: " + Symmetry.getSymmetryName(i));
                return;
            }
        }
    }

    /**
     * Check if the symmetry we're trying to report has already been reported (or symmetry is now known).
     * If so, clear symmetryToReport and go back to exploring.
     */
    private void checkIfSymmetryAlreadyReported() throws GameActionException {
        if (symmetryToReport == null) {
            return;
        }

        // If symmetry is now known, we don't need to report anything
        if (Symmetry.isKnown()) {
            int robotId = Robot.rc.getID();
            if (robotId == 10661 || robotId == 1) {
                Debug.println("Baby rat " + robotId + " clearing symmetryToReport - symmetry now known");
            }
            symmetryToReport = null;
            if (currentState == State.RETURNING && Robot.rc.getRawCheese() == 0) {
                // Only switch to exploring if we're not carrying cheese
                currentState = State.EXPLORING;
            }
            return;
        }

        // Check if this specific symmetry is now in shared array
        int bitToReport = 1 << symmetryToReport;
        int sharedBrokenBits = Comms.readBrokenSymmetries();
        
        if ((sharedBrokenBits & bitToReport) != 0) {
            // Already reported! Clear our tracking
            int robotId = Robot.rc.getID();
            if (robotId == 10661 || robotId == 1) {
                Debug.println("Baby rat " + robotId + " clearing symmetryToReport - " + Symmetry.getSymmetryName(symmetryToReport) + " already in shared array");
            }
            Debug.addIndicatorString("Symm " + Symmetry.getSymmetryName(symmetryToReport) + " already reported");
            symmetryToReport = null;
            if (currentState == State.RETURNING && Robot.rc.getRawCheese() == 0) {
                // Only switch to exploring if we're not carrying cheese
                currentState = State.EXPLORING;
            }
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
                cachedRatKingLoc = (tagged != null) ? tagged.location():null;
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
            return;
        }

        Robot.rc.squeak(1);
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
        return Robot.RNG.nextBoolean() ? awayFromCat.rotateLeft().rotateLeft():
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
            return Robot.RNG.nextBoolean() ? dir1.rotateRight():dir1.rotateLeft();
        } else {
            // Blend toward the closer one
            return diff < 4 ? dir1.rotateRight():dir1.rotateLeft();
        }
    }

    //endregion
}
