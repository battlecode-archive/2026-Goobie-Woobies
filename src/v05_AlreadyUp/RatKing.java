package v05_AlreadyUp;

import battlecode.common.*;
import v05_AlreadyUp.Movement.MovementManager;
import v05_AlreadyUp.UnitModules.*;

/**
 * Rat king unit implementation.
 */
public class RatKing extends Robot {
    public enum State {
        EXPLORING,
        CHEESING
    }

    State currentState;
    public static MapLocation mineLocation;

    // amount of rats we want alive, limits spawning
    public static int maxRatsToHave = 12;

    // EXPLORING
    private MapLocation exploreTarget;
    private static final boolean useDenseExploration = true; // Toggle between sparse and dense exploration

    // COMMS
    // Store previous alive bit states to detect if other rat kings flipped their bit
    private static final int[] otherRatKingPreviousAlive = new int[GameConstants.MAX_NUMBER_OF_RAT_KINGS];


    /**
     * Constructs a new RatKing.
     *
     * @param rc The RobotController for this robot
     * @throws GameActionException if initialization fails
     */
    public RatKing(RobotController rc) throws GameActionException {
        super(rc);
        currentState = State.EXPLORING;
    }

    /**
     * Called before each turn for rat king specific logic.
     *
     * @throws GameActionException if an action fails
     */
    @Override
    void beforeTurn() throws GameActionException {
        Comms.writeRatKingLocAndFlipAlive();
        checkOtherRatKingsForDeath();
        handleSqueaks();
    }

    /**
     * Called after each turn for rat king specific logic.
     *
     * @throws GameActionException if an action fails
     */
    @Override
    void afterTurn() throws GameActionException {
        if (Robot.rc.isActionReady() && Robot.estimatedMaxRats < maxRatsToHave) {
            BuildManager.tryBuildRatAround();
        }
    }

    /**
     * Checks all other rat kings to see if they've died.
     * If a rat king didn't flip their alive bit, clear their slot.
     */
    private void checkOtherRatKingsForDeath() throws GameActionException {
        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            if (i == Comms.ratKingIndex) continue;

            Comms.TaggedRatKingLocation tagged = Comms.readTaggedRatKingLoc(i);
            if (tagged == null) {
                otherRatKingPreviousAlive[i] = -1;
                continue;
            }

            int currentAlive = (tagged.info() == Comms.RatKingLocInfo.ALIVE_INDICATOR) ? 1 : 0;
            int previousAlive = otherRatKingPreviousAlive[i];

            // If bit didn't flip (same as previous) and we've seen it before, rat king is dead
            if (previousAlive != -1 && currentAlive == previousAlive && Robot.turnCount > 0) {
                Comms.clearRatKingSlot(i);
                otherRatKingPreviousAlive[i] = -1;
            } else {
                // Bit flipped or first time seeing it, update previous state
                otherRatKingPreviousAlive[i] = currentAlive;
            }
        }
    }

    /**
     * Main turn logic for rat king.
     *
     * @throws GameActionException if an action fails
     */
    @Override
    public void turn() throws GameActionException {
        switch (decideTurnStartingState()) {
            case EXPLORING -> runExploring();
            case CHEESING -> runCheesing();
        }
    }

    /**
     * Decide whether to stay in current state, or switch to a different state.
     * <p>
     * While state transitions are still handled within states themselves, this acts as a global override for
     * switching states, for conditions that require switching states REGARDLESS of what state we are currently in.
     */
    private State decideTurnStartingState() {
        if (mineLocation == null && currentState == State.CHEESING) {
            currentState = State.EXPLORING;
        } else if (mineLocation != null && currentState == State.EXPLORING) {
            currentState = State.CHEESING;
        }
        return currentState;
    }

    //region STATE METHODS

    public void runCheesing() throws GameActionException {
        if (mineLocation == null) {
            System.err.println("mineLocation somehow null when entering CHEESING state.");
            currentState = State.EXPLORING;
            return;
        }

        RobotInfo bot = rc.senseRobotAtLocation(mineLocation);
        // Already occupied
        if (bot != null && bot.getID() != rc.getID() && bot.getTeam() == rc.getTeam() && bot.getType() == UnitType.RAT_KING) {
            mineLocation = null;
            currentState = State.EXPLORING;
            return;
        }

        if (!Robot.rc.getLocation().equals(mineLocation)) {
            MovementManager.fuzzyMove(mineLocation);
        }

        if (Robot.rc.isActionReady()) {
            for (var info : MapData.getMapInfos()) {
                if (info.getCheeseAmount() > 0 && CheeseManager.tryGrabCheese(info.getMapLocation())) {
                    break;
                }
            }
        }
    }

    public void runExploring() throws GameActionException {
        if (mineLocation != null) {
            currentState = State.CHEESING;
            if (!Robot.rc.getLocation().equals(mineLocation)) MovementManager.fuzzyMove(mineLocation);
        }

        for (var info : MapData.getMapInfos()) {
            if (info.hasCheeseMine()) {
                RobotInfo bot = rc.senseRobotAtLocation(info.getMapLocation());
                if (bot == null || !(bot.getTeam() == rc.getTeam() && bot.getType() == UnitType.RAT_KING)) {
                    mineLocation = info.getMapLocation();
                    MovementManager.fuzzyMove(mineLocation);
                    currentState = State.CHEESING;
                    return;
                }
            }
        }

        if (exploreTarget == null || rc.canSenseLocation(exploreTarget)) {
            exploreTarget = chooseNewExploreTarget(rc.getLocation());
        }
        MovementManager.bugnavMoveTo(exploreTarget, true, false);
    }

    //endregion

    public void handleSqueaks() throws GameActionException {
        int count = Comms.readSqueaksCount();
        for (int i = 0; i < count; i++) {
            int squeak = Comms.getSqueakAt(i);
            Comms.TaggedLocation loc = Comms.intToTaggedLocation(squeak);
            if (loc.type() == Comms.LocationType.CHEESE_MINE) {
                MapLocation mapLoc = loc.location();
                MapData.addCheeseMine(mapLoc);
                if (!Comms.getAllLocsOfType(Comms.LocationType.CHEESE_MINE).contains(mapLoc)) {
                    Comms.addTaggedLoc(mapLoc, Comms.LocationType.CHEESE_MINE);
                }
                if (mineLocation == null || Util.chebyshevDistanceTo(rc.getLocation(), mineLocation) > Util.chebyshevDistanceTo(rc.getLocation(), mapLoc)) {
                    mineLocation = mapLoc;
                }
            }
        }
    }
}
