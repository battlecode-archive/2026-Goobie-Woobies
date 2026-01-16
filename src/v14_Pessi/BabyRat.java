package v14_Pessi;

import battlecode.common.*;
import v14_Pessi.Movement.MovementManager;
import v14_Pessi.UnitModules.*;

/**
 * Baby rat unit implementation.
 */
public class BabyRat extends Robot {
    // region ============= ENUMS =============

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

    // endregion

    // region ============= FIELDS =============

    public static State currentState;
    private static State previousState = null;

    // Per-turn caches to avoid repeated computations
    private MapLocation cachedRatKingLoc = null;
    private int cachedRatKingLocTurn = -1;

    // Semi-persistent packed query cache (to avoid re-scanning in the same turn)
    private final long[] cachedSemiEnemyRats = null;
    private final int cachedSemiEnemyRatsRound = -1;

    private boolean hasMicro = false;

    // endregion

    // region ============= CONSTRUCTOR =============

    public BabyRat(RobotController rc) throws GameActionException {
        super(rc);
        currentState = State.EXPLORING;
    }

    // endregion

    // region ============= LIFECYCLE METHODS =============

    @Override
    void beforeTurn() throws GameActionException {
        if (Robot.turnCount == 0) {
            identifySpawnerRatKing();
            if (!SymmetryManager.isSymmetryDetermined())
                SymmetryManager.setBase(Comms.getClosestRatKing(rc.getLocation()));
        }

        // Sync symmetry from global array before processing squeaks (if not already
        // determined)
        Comms.syncSymmetryFromGlobalArray();

        // Early exit from RETURNING: if we're returning to tell king about
        // POI/symmetry, but it's now in shared array/globally known
        // (similar to how symmetry might become globally known before we report it)
        // Also exit if we were returning for cheese but no longer have enough cheese to
        // transfer
        if (currentState == State.RETURNING) {
            int newSize = Comms.removePOILocsAlreadyInSharedArray();
            // Exit RETURNING if no more POIs to tell about AND no symmetry info to tell
            // Check both: flag (tracks if we have new info) AND if symmetry is globally
            // known (someone else reported it)
            boolean hasSymmetryToTell = Comms.hasNewSymmetryForKing &&
                    !(SymmetryManager.isSymmetryDetermined() && Comms.isSymmetryGloballyKnown());
            // Check if we still have cheese to transfer (if we were returning for cheese)
            boolean hasCheeseToTransfer = rc.getRawCheese() >= Constants.cheeseThresholdToGoTransfer;

            if (newSize == 0 && !hasSymmetryToTell && !hasCheeseToTransfer) {
                // No more POIs to tell king about, no symmetry info to tell, and no cheese to
                // transfer
                currentState = State.EXPLORING;
                Debug.addIndicatorString("LEAVE RET");
            }
        }

        microManager.computeMicroArray();
        hasMicro = microManager.doMicro();

        // Process all squeaks (updates SymmetryManager and MapData)
        Comms.processAllSqueaks();
        checkSpawnRatKingAlive();

        if (turnCount > 1) {
            SymmetryManager.checkSym();
        }
    }

    @Override
    public void turn() throws GameActionException {
        Debug.addIndicatorString(String.format("S:%s", currentState.name));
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
        previousState = currentState;
    }

    @Override
    void afterTurn() throws GameActionException {
        MapLocation myLoc = Robot.rc.getLocation();

        // try and grab any cheese around us (no cooldown on grabbing cheese)
        tryGrabCheese(GameConstants.CHEESE_PICK_UP_RADIUS_SQUARED);

        MapLocation closestRatKingLoc = Comms.getClosestRatKing(myLoc);
        boolean isWithinClosestRatKingVision = myLoc.distanceSquaredTo(closestRatKingLoc) <= UnitType.RAT_KING
                .getVisionRadiusSquared();

        // if near a rat king at end of turn, just try transferring cheese to em
        int distToClosestRatKingPart = myLoc
                .distanceSquaredTo(closestRatKingLoc.add(closestRatKingLoc.directionTo(myLoc)));
        if (rc.getRawCheese() > 0 && distToClosestRatKingPart <= GameConstants.CHEESE_TRANSFER_RADIUS_SQUARED) {
            if (rc.canTransferCheese(closestRatKingLoc, rc.getRawCheese()))
                rc.transferCheese(closestRatKingLoc, rc.getRawCheese());
        }

        // Squeak all buffered info at end of turn (only once per turn)
        // Priority: squeak to rat king buffer > general tagged locs buffer, and always
        // symmetry info
        Comms.squeakBufferedInfoAtEndOfTurn(isWithinClosestRatKingVision);

        // Build cat traps near cats
        for (RobotInfo cat : MapData.getCachedCats()) {
            int tilesToCat = Util.chebyshevDistanceTo2x2(myLoc, cat.getLocation());
            Debug.setIndicatorLine(myLoc, cat.getLocation(), 255, 0, 0);

            if (tilesToCat <= 2) {
                BuildManager.fuzzyBuild(myLoc, myLoc.directionTo(cat.getLocation()), Buildable.CAT_TRAP);
            }
        }

        // if we were returning, decide at the very end of our turn if we have
        // returned/been in return range long enough
        if (currentState == State.RETURNING && isWithinClosestRatKingVision) {
            Debug.addIndicatorString("dPOILocsKing: " + Comms.discoveredPOILocsForKing.size());

            // once in range of king, only reason we should stay in range is:
            // - if we have locs we still wanna squeak
            // - if we still have cheese to transfer
            // - if we still have symmetry info to tell
            boolean hasCheeseToTransfer = rc.getRawCheese() >= Constants.cheeseThresholdToGoTransfer;
            boolean hasSymmetryToTell = Comms.hasNewSymmetryForKing &&
                    !(SymmetryManager.isSymmetryDetermined() && Comms.isSymmetryGloballyKnown());
            if (Comms.discoveredPOILocsForKing.size() == 0 && !hasCheeseToTransfer && !hasSymmetryToTell) {
                currentState = State.EXPLORING;
            }
        }
    }

    // endregion

    // region ============= STATE DECISION =============

    private void decideTurnStartingState() throws GameActionException {
        // PRIORITY 1: Check if we're being carried or thrown (highest priority, can't
        // do anything else)
        if (Robot.rc.isBeingCarried() || Robot.rc.isBeingThrown()) {
            currentState = State.CARRIED_OR_THROWN;
            return;
        }

        // PRIORITY 2: Return for symm telling or new cheese mine
        // TODO: decide if we should make this if we know its not one symm instead of
        // having to know its a
        // specific symm
        // Only enter RETURNING if we actually have symmetry info to tell
        // (hasNewSymmetryForKing flag)
        // This prevents forcing RETURNING after we've already squeaked the symmetry
        if (SymmetryManager.isSymmetryDetermined() && !Comms.isSymmetryGloballyKnown()) {
            boolean hasSymmetryToTell = Comms.hasNewSymmetryForKing &&
                    !(SymmetryManager.isSymmetryDetermined() && Comms.isSymmetryGloballyKnown());
            // Only force RETURNING if we actually have symmetry to tell
            if (hasSymmetryToTell) {
                currentState = State.RETURNING;
                Debug.addIndicatorString(Debug.INFO, "SYMM->" + currentState);
                return;
            }
        }

        if (Comms.hasNewCheeseMinesNotInSharedArray()) {
            // Only force RETURNING if we have cheese mines to report, or if we're not
            // already in RETURNING
            // If we're already in RETURNING, check if we still have POIs (after cleanup in
            // beforeTurn)
            if (currentState != State.RETURNING || Comms.discoveredPOILocsForKing.size() > 0) {
                currentState = State.RETURNING;
                Debug.addIndicatorString(Debug.INFO, "CHEESE_MINE->" + currentState);
                return;
            }
        }

        // PRIORITY 3: Carrying Rat
        if (rc.getCarrying() != null) {
            currentState = State.CARRYING_RAT;
            Debug.addIndicatorString(Debug.INFO, "->" + currentState);
            return;
        }

        // PRIORITY 4: Return cheese
        // If we're already in RETURNING but have no cheese to transfer, exit RETURNING
        if (currentState == State.RETURNING && rc.getRawCheese() < Constants.cheeseThresholdToGoTransfer) {
            // Check if we have any other reason to be returning
            boolean hasSymmetryToTell = Comms.hasNewSymmetryForKing &&
                    !(SymmetryManager.isSymmetryDetermined() && Comms.isSymmetryGloballyKnown());
            if (Comms.discoveredPOILocsForKing.size() == 0 && !hasSymmetryToTell) {
                // No reason to be returning, will fall through to other states
                currentState = State.EXPLORING;
            }
        }

        if (currentState != State.COMBAT_RAT && rc.getRawCheese() >= Constants.cheeseThresholdToGoTransfer) {
            currentState = State.RETURNING;
            Debug.addIndicatorString(Debug.INFO, "->" + currentState);
            return;
        }

        // PRIORITY 5: Combat
        RobotInfo[] enemyRats = Robot.rc.senseNearbyRobots(Robot.visionRadiusSquared, Robot.opponent);
        if (enemyRats.length > 0) {
            currentState = State.COMBAT_RAT;
            Debug.addIndicatorString(Debug.INFO, "->" + currentState);
            return;
        }

        // // if we know of a "stale" sighting of enemy rat, lets try to combat their
        // ahh too
        // if (Robot.rc.getRoundNum() > 2) {
        // MapLocation myLoc = Robot.rc.getLocation();
        // cachedSemiEnemyRats = MapData.getSemiEnemyBabyRats(myLoc, 17);
        // cachedSemiEnemyRatsRound = Robot.rc.getRoundNum();
        // if (cachedSemiEnemyRats.length > 0) {
        // currentState = State.COMBAT_RAT;
        // Debug.addIndicatorString(Debug.INFO, "->" + currentState);
        // return;
        // }
        // }

        // PRIORITY 6: Look for cheese
        if (MapData.hasCheese()) {
            currentState = State.CHEESING;
            Debug.addIndicatorString(Debug.INFO, "->" + currentState);
            return;
        }

        // PRIORITY 7: Explore
        currentState = State.EXPLORING;
        Debug.addIndicatorString(Debug.INFO, "->" + currentState);
    }

    // endregion

    // region ============= STATE IMPLEMENTATIONS =============

    public void runExploring() throws GameActionException {
        MapLocation myLoc = Robot.rc.getLocation();
        MapLocation nearestCheese = MapData.getBestCheese(myLoc);

        if (nearestCheese != null) {
            // rotatingForCheese = false;
            // rotationsForCheese = 0;
            // currentCheeseTarget = null;
            Debug.addIndicatorString("->CH");
            currentState = State.CHEESING;
            return;
        }

        boolean isTransitioningToExploring = (previousState != State.EXPLORING);
        if (isTransitioningToExploring || exploreTarget == null || MapData.hasSeen(exploreTarget)) {
            exploreTarget = chooseNewExploreTarget(myLoc);
        }

        // If we're currently exploring toward a known cheese mine and we've gotten
        // close enough to
        // actually see/sense that area, blacklist it for a short cooldown so we cycle
        // to other mines.
        if (exploreTarget != null
                && MapData.hasCheeseMine(exploreTarget)
                && myLoc.distanceSquaredTo(exploreTarget) <= Robot.visionRadiusSquared) {
            MapData.blacklistCheeseMineForExploration(exploreTarget);
            exploreTarget = chooseNewExploreTarget(myLoc);
        }

        Debug.addIndicatorString("|EXP: " + exploreTarget + "|");

        MovementManager.bugnavMoveTo(exploreTarget, true, true);
    }

    public void runCheesing() throws GameActionException {
        if (!Robot.rc.isMovementReady())
            return;

        MapLocation myLoc = Robot.rc.getLocation();
        MapLocation target = MapData.getBestCheese(myLoc);

        if (target != null) {
            MovementManager.bugnavMoveTo(target, true, true);
        } else {
            currentState = State.EXPLORING;
        }
    }

    public void runCombatRat() throws GameActionException {
        AttackManager.attack();

        RobotInfo[] robots = rc.senseNearbyRobots(Robot.visionRadiusSquared, Robot.opponent);
        if (robots.length == 0) {
            currentState = State.EXPLORING;
            Debug.addIndicatorString(Debug.INFO, "->" + currentState);
        }
    }

    // public void runCombatRat() throws GameActionException {
    // MapLocation myLoc = Robot.rc.getLocation();
    //
    // // Use cached enemy data from MapData (already updated in generalBeforeTurn)
    // // This avoids redundant senseNearbyRobots call that decideTurnStartingState
    // already did
    // RobotInfo[] enemyRatKings = MapData.getCachedEnemyRatKings();
    // RobotInfo[] enemyBabyRats = MapData.getCachedEnemyBabyRats();
    //
    // RobotInfo bestTarget = null;
    // int bestTargetScore = Integer.MIN_VALUE;
    // UnitType bestTargetType = null;
    //
    // // if rat king, get ratking with lowest health (score = health missing)
    // for (RobotInfo r : enemyRatKings) {
    // if (r.getType() == UnitType.RAT_KING) {
    // int score = UnitType.RAT_KING.getHealth() - r.getHealth();
    // if (score > bestTargetScore) {
    // bestTargetScore = score;
    // bestTarget = r;
    // bestTargetType = UnitType.RAT_KING;
    // }
    // break;
    // }
    // }
    //
    // if (bestTarget == null) {
    // // if no rat king, get baby rat with scoring criteria:
    // // - cheese carrying amount: +1 for each 5 cheese carried
    // // - distance: -0 if adjacent or one tile away AND we can move to attack
    // range of them, -10 for each tile after that
    // // - health: -1 for every 5 health points missing (less health == less
    // subtracted)
    // // - +100 if remaining health <= bite damage
    // // TODO: factor in ratnapping, buffing bite damage, and more
    // for (RobotInfo r : enemyBabyRats) {
    // int score = 0;
    // score += r.getRawCheeseAmount() / 5;
    // int distSq = myLoc.distanceSquaredTo(r.getLocation());
    // if (distSq <= 3) {
    // score -= 0;
    // } else if (distSq <= 8) {
    // score -= 10;
    // } else {
    // score -= 20;
    // }
    // score -= r.getHealth() / 5;
    // if (r.getHealth() <= GameConstants.RAT_BITE_DAMAGE) {
    // score += 100;
    // }
    //
    // if (score > bestTargetScore) {
    // bestTargetScore = score;
    // bestTarget = r;
    // bestTargetType = UnitType.BABY_RAT;
    // }
    // }
    // }
    //
    // // once best target picked, if need to move into range to attack them, do
    // that
    // if (bestTarget != null) {
    // MapLocation bestTargetLoc = bestTarget.getLocation();
    //
    // if (bestTargetType.isRatKingType()) {
    // bestTargetLoc = bestTargetLoc.add(bestTargetLoc.directionTo(myLoc));
    // }
    //
    // Debug.addIndicatorString("BestTarget: " + bestTargetLoc);
    //
    // if (!myLoc.isAdjacentTo(bestTargetLoc)) {
    // MovementManager.bugnavMoveTo(bestTargetLoc, true, true);
    // }
    //
    // Direction dirToTarget = myLoc.directionTo(bestTargetLoc);
    // if (rc.isTurningReady() && rc.getLocation().directionTo(bestTargetLoc) !=
    // rc.getDirection()) {
    // Robot.rc.turn(dirToTarget);
    // }
    //
    // // if can attack it, attack!
    // if (rc.canAttack(bestTargetLoc)) {
    // rc.attack(bestTargetLoc);
    // }
    //
    // } else {
    // // no target, just go explore ig
    // currentState = State.EXPLORING;
    // Debug.addIndicatorString(Debug.INFO, "->" + currentState);
    // }
    // }

    public void runCombatCat() throws GameActionException {
        // MapLocation myLoc = Robot.rc.getLocation();
        //
        // // OPTIMIZATION: Use lighter-weight vision-only check first
        // MapLocation closestCatLoc = MapData.getClosestVisibleCat(myLoc);
        //
        // // Only use expensive semi-persistent search if no cat in vision
        // if (closestCatLoc == null) {
        // long catEntry = MapData.getSemiClosestCat(myLoc);
        // if (catEntry != 0L) {
        // closestCatLoc = new MapLocation(MapData.semiEntryX(catEntry),
        // MapData.semiEntryY(catEntry));
        // }
        // }
        //
        // if (closestCatLoc == null) {
        // exitKiting();
        // return;
        // }
        //
        // int distToCat = myLoc.distanceSquaredTo(closestCatLoc);
        //
        // // Try to turn toward cat to keep it in vision
        // if (Robot.rc.canTurn()) {
        // Direction toCat = myLoc.directionTo(closestCatLoc);
        // Direction currentDir = Robot.rc.getDirection();
        //
        // // Only turn if not already facing roughly toward cat
        // if (!currentDir.equals(toCat) &&
        // !currentDir.rotateLeft().equals(toCat) &&
        // !currentDir.rotateRight().equals(toCat)) {
        // Robot.rc.turn(toCat);
        // // Lightweight update - only refresh cat positions after turning
        // MapData.updateCatsOnly();
        //
        // // Update cat position from fresh data
        // MapLocation updatedCatLoc = MapData.getClosestVisibleCat(myLoc);
        // if (updatedCatLoc != null) {
        // closestCatLoc = updatedCatLoc;
        // distToCat = myLoc.distanceSquaredTo(closestCatLoc);
        // }
        // }
        // }
        //
        // // Execute kiting behavior
        // performKiting(myLoc, closestCatLoc, distToCat);
    }

    public void runCarryingRat() throws GameActionException {
        // TODO: need better micro on what to do with a held rat
        // - throwing at a wall/dirt(/enemy?) is best, so want to do that
        // - even taking time to place dirt, back up, then throw rat into that, is that
        // the tech?
        // if (Robot.rc.getCarrying() == null) {
        // currentState = State.EXPLORING;
        // return;
        // }
        //
        // MapLocation myLoc = Robot.rc.getLocation();
        // MapLocation closestKing = Comms.getClosestRatKing(myLoc);
        // Direction dirToKing = myLoc.directionTo(closestKing);
        // if (closestKing != null) {
        // tryTurn(dirToKing.opposite());
        // if (rc.getDirection() == dirToKing.opposite()) {
        // Debug.println("THRW");
        // tryThrow();
        // }
        // }

        // Check if we're still carrying a rat (use direct API call instead of
        // iteration)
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
        if (closestKing == null) {
            Debug.failFast("Should always be able to find closest king from shared arr");
        }

        MovementManager.bugnavMoveTo(closestKing, true, true);

        // leaving returning state is handled in after turn
    }

    // endregion

    // region ============= RAT KING HELPERS =============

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
        if (spawnerRatKingIndex == null)
            return;

        Comms.TaggedRatKingLocation tagged = Comms.readTaggedRatKingLoc(spawnerRatKingIndex);
        if (tagged == null) {
            // Spawn rat king is dead, find closest
            MapLocation myLoc = Robot.rc.getLocation();
            MapLocation closestKing = Comms.getClosestRatKing(myLoc);
            if (closestKing != null) {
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

    private MapLocation getRatKingLocation() {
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

    // endregion
}
