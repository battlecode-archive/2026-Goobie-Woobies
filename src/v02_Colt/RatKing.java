package v02_Colt;

import battlecode.common.*;
import v02_Colt.Movement.MovementManager;
import v02_Colt.UnitModules.*;

/**
 * Rat king unit implementation.
 */
public class RatKing extends Robot {
    public enum State {
        EXPLORING,
        CHEESING
    }

    State currentState;
    public MapLocation mineLocation;

    // amount of rats we want alive, limits spawning
    // prob just change in increments of 4 due to calc of estimating rat count
    public static int maxRatsToHave = 12;

    // EXPLORING
    private MapLocation exploreTarget;
    private final boolean useDenseExploration = true; // Toggle between sparse and dense exploration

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
        Comms.writeRatKingLoc();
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

    public void handleSqueaks() {
        for (Integer squeak : Comms.readSqueaks()) {
            Comms.TaggedLocation loc = Comms.intToTaggedLocation(squeak);
            if (loc.type() == Comms.LocationType.CHEESE_MINE) {
                MapLocation mapLoc = loc.location();
                MapData.addCheeseMine(mapLoc.x, mapLoc.y);
                if (mineLocation == null || Util.chebyshevDistanceTo(rc.getLocation(), mineLocation) > Util.chebyshevDistanceTo(rc.getLocation(), mapLoc)) {
                    mineLocation = mapLoc;
                }
            }
        }
    }
}
