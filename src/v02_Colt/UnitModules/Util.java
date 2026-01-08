package v02_Colt.UnitModules;

import battlecode.common.*;
import v02_Colt.Robot;

/**
 * Utility class containing helper methods for various game operations.
 */
public class Util {
    /**
     * puts a map location to an integer (last 12 bits are x and y, with y the last six bits)
     *
     * @param location location to convert (if null passed, 0,0 is returned!!!)
     * @return integer representation of the location
     */
    public static int locationToInt(MapLocation location) {
        if (location == null) {
            return 0;
        }
        return (location.x << 6) + location.y;
    }

    /**
     * puts an integer to a map location (if 0,0 passed, null is returned!!!)
     *
     * @param integerLocation int to convert to map location
     * @return map location representation of the int
     */
    public static MapLocation intToLocation(int integerLocation) {
        if (integerLocation == 0) {
            return null;
        }
        return new MapLocation(integerLocation >> 6, integerLocation & 63);
    }

    /**
     * Converts a location into an int using 5 bits for each coordinate.
     * This represents a 2x2 location on the map, not an exact location.
     *
     * @param location The location to convert (if null, returns 0)
     * @return Integer representation of the 2x2 location
     */
    public static int locationTo2by2Int(MapLocation location) {
        if (location == null) {
            return 0;
        }
        return ((location.x >> 1) << 5) + (location.y >> 1);
    }

    /**
     * Converts an int representing a 2x2 location into a MapLocation.
     *
     * @param int2By2 The integer to convert (if 0, returns null)
     * @return The MapLocation representing the 2x2 area
     */
    public static MapLocation int2By2ToLocation(int int2By2) {
        if (int2By2 == 0) {
            return null;
        }
        int x = (int2By2 >> 5) << 1;
        int y = (int2By2 & 31) << 1;
        return new MapLocation(x, y);
    }

    /**
     * Checks if a direction is cardinal (north, south, east, west).
     *
     * @param dir The direction to check
     * @return true if the direction is cardinal, false otherwise
     */
    public static boolean isDirCardinal(Direction dir) {
        int dx = dir.dx;
        int dy = dir.dy;
        return ((dx == 0 && dy != 0) || (dx != 0 && dy == 0));
    }

    /**
     * Calculates the Chebyshev distance between two locations.
     *
     * @param loc1 The first location
     * @param loc2 The second location
     * @return The Chebyshev distance (max of x and y differences)
     */
    public static int chebyshevDistanceTo(MapLocation loc1, MapLocation loc2) {
        return Math.max(Math.abs(loc1.x - loc2.x), Math.abs(loc1.y - loc2.y));
    }

    /**
     * Primarily for finding tiles between loc and a cat (cats are 2x2 and their location is their bottom left one).
     *
     * @param loc1           first loc
     * @param loc2BottomLeft second loc (bottom left of 2x2)
     * @return The minimum chebyshev distance between loc1 and any of the 4 tiles of loc2's 2x2 area
     */
    public static int chebyshevDistanceTo2x2(MapLocation loc1, MapLocation loc2BottomLeft) {
        int minDistance = Integer.MAX_VALUE;
        for (int dx = 0; dx <= 1; dx++) {
            for (int dy = 0; dy <= 1; dy++) {
                MapLocation tile = new MapLocation(loc2BottomLeft.x + dx, loc2BottomLeft.y + dy);
                int distance = chebyshevDistanceTo(loc1, tile);
                if (distance < minDistance) {
                    minDistance = distance;
                }
            }
        }
        return minDistance;
    }

    /**
     * Calculates the distance to the nearest border of the map in the given direction.
     *
     * @param myLoc The unit's location
     * @param dir   The direction to calculate distance in
     * @return The distance to the border in that direction
     */
    public static int calcDistanceUntilBorder(MapLocation myLoc, Direction dir) {
        int mapWidth = Robot.rc.getMapWidth();
        int mapHeight = Robot.rc.getMapHeight();

        int distanceToTopBorder = mapHeight - myLoc.y - 1;
        int distanceToRightBorder = mapWidth - myLoc.x - 1;
        int distanceToBottomBorder = myLoc.y;
        int distanceToLeftBorder = myLoc.x;

        if (dir == Direction.NORTH) {
            return distanceToTopBorder;
        } else if (dir == Direction.NORTHEAST) {
            return Math.min(distanceToRightBorder, distanceToTopBorder);
        } else if (dir == Direction.EAST) {
            return distanceToRightBorder;
        } else if (dir == Direction.SOUTHEAST) {
            return Math.min(distanceToRightBorder, distanceToBottomBorder);
        } else if (dir == Direction.SOUTH) {
            return distanceToBottomBorder;
        } else if (dir == Direction.SOUTHWEST) {
            return Math.min(distanceToLeftBorder, distanceToBottomBorder);
        } else if (dir == Direction.WEST) {
            return distanceToLeftBorder;
        } else if (dir == Direction.NORTHWEST) {
            return Math.min(distanceToLeftBorder, distanceToTopBorder);
        } else {
            return 0;
        }
    }

    /**
     * Calculates the midpoint between two locations.
     *
     * @param twoPossibleEnemyTowerLocs Array containing exactly two locations
     * @return The midpoint location
     */
    public static MapLocation getMidpointFromTwoLocs(MapLocation[] twoPossibleEnemyTowerLocs) {
        return new MapLocation((twoPossibleEnemyTowerLocs[0].x + twoPossibleEnemyTowerLocs[1].x) / 2,
            (twoPossibleEnemyTowerLocs[0].y + twoPossibleEnemyTowerLocs[1].y) / 2);
    }

    /**
     * Checks if a location is within range of both locations in the array.
     *
     * @param loc     The location to check
     * @param twoLocs Array containing exactly two locations
     * @param range   The range (distance squared) to check
     * @return true if the location is within range of both locations, false otherwise
     */
    public static boolean locWithinRangeOfTwoLocs(MapLocation loc, MapLocation[] twoLocs, int range) {
        return loc.distanceSquaredTo(twoLocs[0]) <= range && loc.distanceSquaredTo(twoLocs[1]) <= range;
    }

    /**
     * Checks which of two locs are closer, and doesn't have ties.
     *
     * @param loc1      first location
     * @param loc2      second location
     * @param targetLoc target location
     * @return true if loc1 is closer, false if loc2 is closer
     */
    public static boolean whichLocIsCloserNoTies(MapLocation loc1, MapLocation loc2, MapLocation targetLoc) {
        int loc1Distance = loc1.distanceSquaredTo(targetLoc);
        int loc2Distance = loc2.distanceSquaredTo(targetLoc);

        if (loc1Distance < loc2Distance) {
            return true;
        } else if (loc2Distance < loc1Distance) {
            return false;
        }

        if (loc1.x < loc2.x) {
            return true;
        } else if (loc2.x < loc1.x) {
            return false;
        }
        return loc1.y > loc2.y;

    }

    /**
     * Checks how many allies are adjacent to a location.
     *
     * @param loc  The location to check around
     * @param myID The ID of the current robot (excluded from count)
     * @return The number of allies adjacent to this location, 0 if none
     */
    public static int numOfAlliesAdjacentToThisLoc(MapLocation loc, int myID) {
        int count = 0;
        for (RobotInfo robot : MapData.getAllyBots()) {
            int distSq = loc.distanceSquaredTo(robot.getLocation());
            if (distSq <= 2 && distSq > 0 && robot.getID() != myID) {
                count++;
            }
        }
        return count;
    }

    /**
     * Finds the closest robot to a location from an array of robots.
     *
     * @param loc    The location to measure distance from
     * @param robots Array of robots to search through (must not be empty)
     * @return The location of the closest robot
     */
    public static MapLocation closestRobotToLoc(MapLocation loc, RobotInfo[] robots) {
        assert robots.length > 0;
        MapLocation closestRobotLoc = null;
        int closestRobotDist = 676767;
        MapLocation robotLoc;
        for (int i = robots.length; --i >= 0; ) {
            robotLoc = robots[i].getLocation();
            int dist = robotLoc.distanceSquaredTo(loc);
            if (dist < closestRobotDist) {
                closestRobotDist = dist;
                closestRobotLoc = robotLoc;
            }
        }
        return closestRobotLoc;
    }

    /**
     * Attempts to turn to face the given direction if not already facing it.
     * Reduces movement penalty by facing the direction before moving.
     *
     * @param dir          The direction to face
     * @param allowTurning If false, does nothing
     * @return true if already facing or successfully turned, false otherwise
     * @throws GameActionException if turning fails
     */
    public static boolean tryTurnToFace(Direction dir, boolean allowTurning) throws GameActionException {
        if (!allowTurning || dir == Direction.CENTER) {
            return true;
        }

        Direction currentDir = Robot.rc.getDirection();
        if (currentDir == dir) {
            return true; // Already facing the direction
        }

        if (Robot.rc.canTurn() && Robot.rc.isMovementReady()) {
            Robot.rc.turn(dir);
            return true;
        }

        return false;
    }

    /**
     * Projects a location along a direction until it hits the map edge.
     */
    public static MapLocation projectToMapEdge(MapLocation start, Direction dir) {
        int dx = dir.dx;
        int dy = dir.dy;

        if (dx == 0 && dy == 0) {
            // No direction, return a random edge location
            return new MapLocation(Robot.RNG.nextInt(Robot.W), Robot.RNG.nextInt(Robot.H));
        }

        // Calculate how far we can go in each direction
        int maxSteps = Math.max(Robot.W, Robot.H);
        MapLocation result = start;

        for (int i = 0; i < maxSteps; i++) {
            MapLocation next = result.add(dir);
            if (!Robot.rc.onTheMap(next)) {
                break;
            }
            result = next;
        }

        // Clamp to map bounds
        int x = Math.max(0, Math.min(Robot.W - 1, result.x));
        int y = Math.max(0, Math.min(Robot.H - 1, result.y));
        return new MapLocation(x, y);
    }

    /**
     * A generic pair record for storing two related values.
     *
     * @param <T1>   The type of the first value
     * @param <T2>   The type of the second value
     * @param first  The first value
     * @param second The second value
     */
    public record Pair<T1, T2>(T1 first, T2 second) {
    }
}
