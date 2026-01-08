package v02_Colt.States.BabyRat;

import battlecode.common.*;
import v02_Colt.BabyRat;
import v02_Colt.Constants;
import v02_Colt.Movement.MovementManager;
import v02_Colt.Robot;
import v02_Colt.States.State;
import v02_Colt.UnitModules.CheeseManager;
import v02_Colt.UnitModules.Comms;
import v02_Colt.UnitModules.Util;

import java.util.Random;

/**
 * Exploring state for baby rats.
 */
public class ExploringState implements State {
    private final BabyRat unit;
    private MapLocation exploreTarget;
    private final boolean useDenseExploration = false; // Toggle between sparse and dense exploration

    public ExploringState(BabyRat unit) {
        this.unit = unit;
    }

    @Override
    public void transitionTo() throws GameActionException {
        exploreTarget = null;
    }

    @Override
    public void runState() throws GameActionException {
        MapLocation nearestCheese = CheeseManager.findNearestCheese();
        if (nearestCheese != null) {
            unit.transitionTo(unit.cheesingState, false);
            return;
        }

        MapLocation myLoc = Robot.rc.getLocation();

        if (exploreTarget == null || myLoc.isWithinDistanceSquared(exploreTarget, 4)) {
            exploreTarget = chooseNewExploreTarget(myLoc);
        }

        MovementManager.bugnavMoveTo(exploreTarget);
    }

    /**
     * Chooses a new exploration target based on turn number and exploration mode.
     */
    private MapLocation chooseNewExploreTarget(MapLocation myLoc) throws GameActionException {
        if (Robot.turnCount == 1) {
            return chooseTurn1ExploreTarget(myLoc);
        } else {
            if (useDenseExploration) {
                return chooseDenseExploreTarget(myLoc);
            } else {
                return chooseSparseExploreTarget(myLoc);
            }
        }
    }

    /**
     * Turn 1: Project from rat king center through our location to map edge.
     */
    private MapLocation chooseTurn1ExploreTarget(MapLocation myLoc) throws GameActionException {
        if (unit.spawnerRatKingIndex == null) {
            // Fallback if we couldn't identify spawner
            return chooseSparseExploreTarget(myLoc);
        }

        MapLocation kingLoc = Comms.readLocation(unit.spawnerRatKingIndex);
        if (kingLoc == null) {
            return chooseSparseExploreTarget(myLoc);
        }

        // Calculate direction from king to our location
        Direction dirFromKing = kingLoc.directionTo(myLoc);

        // Project to map edge in this direction
        return Util.projectToMapEdge(myLoc, dirFromKing);
    }

    /**
     * Sparse exploration: choose random location on map, >= EXPLORE_MIN_DISTANCE_SQ away.
     */
    private MapLocation chooseSparseExploreTarget(MapLocation myLoc) throws GameActionException {
        Random rng = getSeededRNG();
        MapLocation target;
        int attempts = 0;

        do {
            target = new MapLocation(rng.nextInt(Robot.W), rng.nextInt(Robot.H));
            attempts++;
        } while (myLoc.distanceSquaredTo(target) < Constants.EXPLORE_MIN_DISTANCE_SQ && attempts < 100);

        return target;
    }

    /**
     * Dense exploration: choose location within radius around spawner rat king, >= EXPLORE_MIN_DISTANCE_SQ away.
     */
    private MapLocation chooseDenseExploreTarget(MapLocation myLoc) throws GameActionException {
        if (unit.spawnerRatKingIndex == null) {
            return chooseSparseExploreTarget(myLoc);
        }

        MapLocation kingLoc = Comms.readLocation(unit.spawnerRatKingIndex);
        if (kingLoc == null) {
            return chooseSparseExploreTarget(myLoc);
        }

        // Calculate current radius based on round number
        int roundNum = Robot.rc.getRoundNum();
        int currentRadiusSq = calculateDenseExploreRadiusSq(roundNum);

        Random rng = getSeededRNG();
        MapLocation target;
        int attempts = 0;

        do {
            // generate random offsets from king loc
            int maxOffset = 10;
            int offsetX = rng.nextInt(maxOffset * 2 + 1) - maxOffset;
            int offsetY = rng.nextInt(maxOffset * 2 + 1) - maxOffset;

            int x = kingLoc.x + offsetX;
            int y = kingLoc.y + offsetY;

            // Clamp to map bounds
            x = Math.max(0, Math.min(Robot.W - 1, x));
            y = Math.max(0, Math.min(Robot.H - 1, y));

            target = new MapLocation(x, y);
            attempts++;
        } while ((target.distanceSquaredTo(kingLoc) > currentRadiusSq ||
            myLoc.distanceSquaredTo(target) < Constants.EXPLORE_MIN_DISTANCE_SQ) &&
            attempts < 100);

        return target;
    }

    /**
     * Calculates the exploration radius squared based on round number.
     * Linearly interpolates from start radius to end radius over max rounds.
     */
    private int calculateDenseExploreRadiusSq(int roundNum) {
        if (roundNum >= GameConstants.GAME_MAX_NUMBER_OF_ROUNDS) {
            return Constants.DENSE_EXPLORE_END_RADIUS_SQ;
        }

        // Linear interpolation
        double progress = (double) roundNum / GameConstants.GAME_MAX_NUMBER_OF_ROUNDS;
        int startRadiusSq = Constants.DENSE_EXPLORE_START_RADIUS_SQ;
        int endRadiusSq = Constants.DENSE_EXPLORE_END_RADIUS_SQ;

        int radiusSq = (int) (startRadiusSq + (endRadiusSq - startRadiusSq) * progress);
        return radiusSq;
    }

    /**
     * Gets a seeded RNG based on robot ID and round number for consistent randomness.
     */
    private Random getSeededRNG() {
        long seed = (long) Robot.rc.getID() * 10000L + Robot.rc.getRoundNum();
        return new Random(seed);
    }
}
