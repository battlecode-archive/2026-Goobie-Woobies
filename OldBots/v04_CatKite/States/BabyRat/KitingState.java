package v04_CatKite.States.BabyRat;

import battlecode.common.*;
import v04_CatKite.BabyRat;
import v04_CatKite.Constants;
import v04_CatKite.Debug;
import v04_CatKite.Robot;
import v04_CatKite.States.State;
import v04_CatKite.Movement.MovementManager;
import v04_CatKite.UnitModules.Comms;
import v04_CatKite.UnitModules.MapData;

/**
 * Kiting state for baby rats.
 * Attempts to become the cat's target and lead it away from important assets
 * while staying outside scratch range.
 */
public class KitingState implements State {
    private final BabyRat unit;

    private RobotInfo targetCat;
    private MapLocation lastKnownCatLocation;
    private int turnsWithoutCat;
    private static final int MAX_TURNS_WITHOUT_CAT = 3; // Don't give up immediately

    public KitingState(BabyRat unit) {
        this.unit = unit;
    }

    @Override
    public void transitionTo() throws GameActionException {
        targetCat = null;
        lastKnownCatLocation = null;
        turnsWithoutCat = 0;
        Debug.println("Transitioning to KitingState");
    }

    @Override
    public void runState() throws GameActionException {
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
        if (!MovementManager.tryMove(moveDir)) {
            // If direct move fails, try fuzzy move
            MovementManager.fuzzyMove(moveDir);
        }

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
            if (unit.spawnerRatKingIndex != null) {
                return Comms.readLocation(unit.spawnerRatKingIndex);
            }
        } catch (GameActionException e) {
            // Failed to read, return null
        }
        return null;
    }

    /**
     * Blend two directions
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
            // Opposite directions, pick one rand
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
            unit.transitionTo(unit.returnCheeseState, true);
        }
        else {
            unit.transitionTo(unit.exploringState, true);
        }
    }

    /**
     * Check if this baby rat should kite a cat.
     * @return true if there's a cat nearby and conditions are right for kiting
     */
    public static boolean shouldKite() {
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

        // If we found a close enough cat, check if we should kite it
        if (closestCat != null && closestCatDist <= Constants.KITE_THREAT_DISTANCE) {
            MapLocation myLoc = Robot.rc.getLocation();
            MapLocation catLoc = closestCat.getLocation();

            // Check if we're positioned to lead cat away from king
            if (!isPositionedToKiteAway(myLoc, catLoc)) {
                Debug.addIndicatorString(" NoKite:BetweenCatKing");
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
    private static boolean isPositionedToKiteAway(MapLocation myLoc, MapLocation catLoc) {
        try {
            // Check all rat kings
            for (int i = 0; i < 5; i++) {
                MapLocation kingLoc = Comms.readLocation(i);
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

