package v14_Pessi.UnitModules;

import battlecode.common.Direction;
import battlecode.common.GameActionException;
import battlecode.common.MapLocation;
import battlecode.common.RobotInfo;
import v14_Pessi.Constants;
import v14_Pessi.Robot;

/**
 * Utility class containing helper methods for various game operations.
 */
public class Util {
    /**
     * Null coordinate marker - uses 63 to represent "coord 64" (out of bounds)
     */
    private static final int NULL_COORD = 63;

    /**
     * Encoded value representing a null location: (63 << 6) | 63 = 4095
     */
    public static final int NULL_LOCATION_INT = (NULL_COORD << 6) | NULL_COORD;

    /**
     * Encodes a MapLocation into 12 bits (6 bits x, 6 bits y).
     * <p>
     * Encoding: coords stored directly (0=0, 59=59).
     * Null location uses 63 for both coords (representing "coord 64" which is out
     * of bounds).
     *
     * @param location Location to convert, or null
     * @return 12-bit integer (4095 if null)
     */
    public static int locationToInt(MapLocation location) {
        if (location == null) {
            return NULL_LOCATION_INT;
        }
        return (location.x << 6) | location.y;
    }

    /**
     * Decodes a 12-bit integer back into a MapLocation.
     * <p>
     * Any coord >= 60 is considered invalid/null (out of bounds for 60x60 max map).
     *
     * @param encoded The 12-bit encoded location
     * @return The MapLocation, or null if any coord is out of bounds
     */
    public static MapLocation intToLocation(int encoded) {
        int y = encoded & 0x3F;
        int x = (encoded >> 6) & 0x3F;
        // Coords 60-63 are out of bounds, treat as null
        if (x >= 60 || y >= 60) {
            return null;
        }
        return new MapLocation(x, y);
    }

    /**
     * Null 2x2 coordinate marker - uses 31 (max 5-bit value)
     */
    private static final int NULL_COORD_2BY2 = 31;

    /**
     * Encoded value for null 2x2 location: (31 << 5) | 31 = 1023
     */
    public static final int NULL_LOCATION_2BY2_INT = (NULL_COORD_2BY2 << 5) | NULL_COORD_2BY2;

    /**
     * Converts a location into an int using 5 bits for each coordinate.
     * This represents a 2x2 location on the map, not an exact location.
     * Coords stored directly as (x/2, y/2). Null uses 31 for both.
     *
     * @param location The location to convert (if null, returns 1023)
     * @return Integer representation of the 2x2 location
     */
    public static int locationTo2by2Int(MapLocation location) {
        if (location == null) {
            return NULL_LOCATION_2BY2_INT;
        }
        return ((location.x >> 1) << 5) | (location.y >> 1);
    }

    /**
     * Converts an int representing a 2x2 location into a MapLocation.
     * Any coord >= 30 is out of bounds (max map 60x60, so max 2x2 coord is 29).
     *
     * @param int2By2 The integer to convert
     * @return The MapLocation representing the 2x2 area, or null if out of bounds
     */
    public static MapLocation int2By2ToLocation(int int2By2) {
        int x2 = (int2By2 >> 5) & 0x1F;
        int y2 = int2By2 & 0x1F;
        // 2x2 coords 30-31 are out of bounds
        if (x2 >= 30 || y2 >= 30) {
            return null;
        }
        return new MapLocation(x2 << 1, y2 << 1);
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
     * Primarily for finding tiles between loc and a cat (cats are 2x2 and their
     * location is their bottom left one).
     *
     * @param loc1           first loc
     * @param loc2BottomLeft second loc (bottom left of 2x2)
     * @return The minimum chebyshev distance between loc1 and any of the 4 tiles of
     *         loc2's 2x2 area
     */
    public static int chebyshevDistanceTo2x2(MapLocation loc1, MapLocation loc2BottomLeft) {
        // Inline calculation to avoid creating MapLocation objects
        int x1 = loc1.x;
        int y1 = loc1.y;
        int x2 = loc2BottomLeft.x;
        int y2 = loc2BottomLeft.y;

        // Check all 4 corners of 2x2: (x2,y2), (x2+1,y2), (x2,y2+1), (x2+1,y2+1)
        int d00 = Math.max(Math.abs(x1 - x2), Math.abs(y1 - y2));
        int d10 = Math.max(Math.abs(x1 - x2 - 1), Math.abs(y1 - y2));
        int d01 = Math.max(Math.abs(x1 - x2), Math.abs(y1 - y2 - 1));
        int d11 = Math.max(Math.abs(x1 - x2 - 1), Math.abs(y1 - y2 - 1));

        return Math.min(Math.min(d00, d10), Math.min(d01, d11));
    }

    /**
     * Calculates the distance to the nearest border of the map in the given
     * direction.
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
     * @return true if the location is within range of both locations, false
     *         otherwise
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
        for (RobotInfo robot : MapData.getCachedAllyBots()) {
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
        for (int i = robots.length; --i >= 0;) {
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
     * Finds the closest robot to a location from an array of robots.
     *
     * @return The RobotInfo of the closest robot, or null if array is empty
     */
    public static RobotInfo closestRobotInfo(MapLocation loc, RobotInfo[] robots) {
        if (robots == null || robots.length == 0)
            return null;
        RobotInfo closestRobot = null;
        int closestRobotDist = Integer.MAX_VALUE;
        for (int i = robots.length; --i >= 0;) {
            RobotInfo robot = robots[i];
            if (robot == null)
                continue;
            int dist = robot.getLocation().distanceSquaredTo(loc);
            if (dist < closestRobotDist) {
                closestRobotDist = dist;
                closestRobot = robot;
            }
        }
        return closestRobot;
    }

    /**
     * Finds the closest location to a target location from an array of locations.
     *
     * @return The closest location, or null if array is empty or null
     */
    public static MapLocation closestLocation(MapLocation target, MapLocation[] locations) {
        if (locations == null || locations.length == 0)
            return null;
        MapLocation closest = null;
        int minDistSq = Integer.MAX_VALUE;
        for (int i = locations.length; --i >= 0;) {
            MapLocation loc = locations[i];
            if (loc == null)
                continue;
            int distSq = target.distanceSquaredTo(loc);
            if (distSq < minDistSq) {
                minDistSq = distSq;
                closest = loc;
            }
        }
        return closest;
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
     * Calculates minimum bits needed to represent n distinct values.
     *
     * @param n Number of distinct values
     * @return Number of bits needed (ceiling of log2)
     */
    public static int bitsNeeded(int n) {
        if (n <= 1)
            return 1; // At minimum 1 bit
        // Calculate ceiling of log2(n)
        return 32 - Integer.numberOfLeadingZeros(n - 1);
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

    /**
     * Returns a direction to move in order to grab victim.
     * 
     * @param victim
     * @return null if no direction to move to grabbing angle, Direction.CENTER if
     *         already in position, move direction otherwise.
     * @throws GameActionException
     */
    public static Direction determineVunerableRatAngle(RobotInfo victim) throws GameActionException {
        if (victim == null) {
            return null;
        }
        if (victim.health < Robot.rc.getHealth()) {
            return Direction.CENTER;
        }
        MapLocation myLoc = Robot.rc.getLocation();
        if (myLoc.distanceSquaredTo(victim.location) > 2) {
            System.err.printf("Distance to victim at position %d, %d too far.\n", victim.location.x, victim.location.y);
            return null;
        }

        int dx = myLoc.x - victim.location.x;
        int dy = myLoc.y - victim.location.y;

        switch (victim.direction) {
            case NORTH -> {
                if (dy < 1) {
                    return Direction.CENTER;
                }

                if (dx == 0 && Robot.rc.canMove(Direction.SOUTHWEST)) {
                    return Direction.SOUTHWEST;
                }

                if (dx == 0 && Robot.rc.canMove(Direction.SOUTHEAST)) {
                    return Direction.SOUTHWEST;
                }

                if (Robot.rc.canMove(Direction.SOUTH)) {
                    return Direction.SOUTH;
                }
            }
            case SOUTH -> {
                if (dy > -1) {
                    return Direction.CENTER;
                }

                if (dx == 0 && Robot.rc.canMove(Direction.NORTHWEST)) {
                    return Direction.NORTHWEST;
                }

                if (dx == 0 && Robot.rc.canMove(Direction.NORTHEAST)) {
                    return Direction.NORTHWEST;
                }

                if (Robot.rc.canMove(Direction.NORTH)) {
                    return Direction.NORTH;
                }
            }
            case EAST -> {
                if (dx > -1) {
                    return Direction.CENTER;
                }

                if (dy == 0 && Robot.rc.canMove(Direction.NORTHWEST)) {
                    return Direction.NORTHWEST;
                }

                if (dy == 0 && Robot.rc.canMove(Direction.SOUTHWEST)) {
                    return Direction.SOUTHWEST;
                }

                if (Robot.rc.canMove(Direction.WEST)) {
                    return Direction.WEST;
                }
            }
            case WEST -> {
                if (dx < 1) {
                    return Direction.CENTER;
                }

                if (dy == 0 && Robot.rc.canMove(Direction.NORTHEAST)) {
                    return Direction.NORTHEAST;
                }

                if (dy == 0 && Robot.rc.canMove(Direction.SOUTHEAST)) {
                    return Direction.SOUTHEAST;
                }

                if (Robot.rc.canMove(Direction.EAST)) {
                    return Direction.EAST;
                }
            }
            case NORTHWEST -> {
                MapLocation viewingLocation = victim.location.add(Direction.NORTHWEST);
                if (viewingLocation.equals(myLoc)) {
                    return null;
                }

                if (!viewingLocation.isWithinDistanceSquared(myLoc, 2)) {
                    return Direction.CENTER;
                }

                if (Robot.rc.canMove(Direction.SOUTHEAST)) {
                    return Direction.SOUTHEAST;
                }

                if (dx == 0 && dy == 1 && Robot.rc.canMove(Direction.EAST)) {
                    return Direction.EAST;
                }

                if (dx == -1 && dy == 0 && Robot.rc.canMove(Direction.SOUTH)) {
                    return Direction.SOUTH;
                }

                return null;
            }
            case NORTHEAST -> {
                MapLocation viewingLocation = victim.location.add(Direction.NORTHEAST);
                if (viewingLocation.equals(myLoc)) {
                    return null;
                }

                if (!viewingLocation.isWithinDistanceSquared(myLoc, 2)) {
                    return Direction.CENTER;
                }

                if (Robot.rc.canMove(Direction.SOUTHWEST)) {
                    return Direction.SOUTHWEST;
                }

                if (dx == 0 && dy == 1 && Robot.rc.canMove(Direction.WEST)) {
                    return Direction.WEST;
                }

                if (dx == 1 && dy == 0 && Robot.rc.canMove(Direction.SOUTH)) {
                    return Direction.SOUTH;
                }

                return null;
            }
            case SOUTHWEST -> {
                MapLocation viewingLocation = victim.location.add(Direction.SOUTHWEST);
                if (viewingLocation.equals(myLoc)) {
                    return null;
                }

                if (!viewingLocation.isWithinDistanceSquared(myLoc, 2)) {
                    return Direction.CENTER;
                }

                if (Robot.rc.canMove(Direction.NORTHEAST)) {
                    return Direction.NORTHEAST;
                }

                if (dx == 0 && dy == -1 && Robot.rc.canMove(Direction.EAST)) {
                    return Direction.EAST;
                }

                if (dx == -1 && dy == 0 && Robot.rc.canMove(Direction.NORTH)) {
                    return Direction.NORTH;
                }

                return null;
            }
            case SOUTHEAST -> {
                MapLocation viewingLocation = victim.location.add(Direction.SOUTHEAST);
                if (viewingLocation.equals(myLoc)) {
                    return null;
                }

                if (!viewingLocation.isWithinDistanceSquared(myLoc, 2)) {
                    return Direction.CENTER;
                }

                if (Robot.rc.canMove(Direction.NORTHWEST)) {
                    return Direction.NORTHWEST;
                }

                if (dx == 0 && dy == -1 && Robot.rc.canMove(Direction.WEST)) {
                    return Direction.WEST;
                }

                if (dx == 1 && dy == 0 && Robot.rc.canMove(Direction.NORTH)) {
                    return Direction.NORTH;
                }

                return null;
            }
            default -> {
                return null;
            }
        }
        return null;
    }

    public static MapLocation getClosestEnemy(RobotInfo[] robots) {
        MapLocation target = null;
        MapLocation me = Robot.rc.getLocation();
        int minDist = Constants.INF;

        for (RobotInfo r : robots) {
            MapLocation rloc = r.getLocation();
            int dist = me.distanceSquaredTo(rloc);
            if (target == null || dist < minDist) {
                target = rloc;
                minDist = dist;
            }
        }

        return target;
    }
}
