package v02_Colt;

import java.util.Random;

import battlecode.common.*;

import javax.xml.stream.Location;

public abstract class Robot {
    public static final Random RNG = new Random(6147);
    public static final Direction[] DIRECTIONS = {
            Direction.NORTH,
            Direction.NORTHEAST,
            Direction.EAST,
            Direction.SOUTHEAST,
            Direction.SOUTH,
            Direction.SOUTHWEST,
            Direction.WEST,
            Direction.NORTHWEST,
    };

    public enum Buildable {
        BABY_RAT,
        RAT_TRAP,
        CAT_TRAP
    }

    StringBuilder indicatorString = new StringBuilder();
    int turnCount = 0;
    RobotController rc;
    boolean clockwisePriority = true;
    int H, W;
    Team opponent;
    Team team;
    int visionRadiusSquared;
    int visionAngle;

    MapLocation centerLoc;

    Explore explore;
    Comms comms;

    Robot(RobotController rc) throws GameActionException {
        this.rc = rc;
        H = rc.getMapHeight();
        W = rc.getMapWidth();
        team = rc.getTeam();
        opponent = team.opponent();
        visionRadiusSquared = rc.getType().visionConeRadiusSquared;
        visionAngle = rc.getType().getVisionAngle();

        centerLoc = new MapLocation(W / 2, H / 2);

        explore = new Explore(this);
        comms = new Comms();
    }

    public void generalBeforeTurn() throws GameActionException {
        indicatorString.setLength(0);
        explore.mapData.fill();
    }

    public void generalAfterTurn() throws GameActionException {
        rc.setIndicatorString(indicatorString.toString());
    }
    public void run() {
        while (true) {
            try {
                generalBeforeTurn();
                beforeTurn();
                turn();
                afterTurn();
                generalAfterTurn();
            } catch (GameActionException e) {
                System.out.println("GameActionException");
                e.printStackTrace();
            } catch (Exception e) {
                System.out.println("Exception");
                e.printStackTrace();
            } finally {
                turnCount++;
                Clock.yield();
            }
        }
    }

    abstract void beforeTurn() throws GameActionException;

    abstract void afterTurn() throws GameActionException;

    abstract void turn() throws GameActionException;

    public boolean tryTurn(Direction dir) throws GameActionException {
        if (rc.getDirection() == dir) return true;
        if (rc.canTurn()) {
            rc.turn(dir);
            return true;
        }
        return false;
    }

    public boolean tryMove(Direction dir) throws GameActionException {
        if (rc.canMove(dir)) {
            rc.move(dir);
            return true;
        }
        return false;
    }

    public Direction fuzzyMove(Direction dir) throws GameActionException {
        for (Direction d : fuzzyDirs(dir)) {
            if (tryMove(d)) {
                return d;
            }
        }
        return Direction.CENTER; // No move occurred
    }

    public Direction fuzzyMove(MapLocation loc) throws GameActionException {
        return fuzzyMove(rc.getLocation().directionTo(loc));
    }

    public Direction[] fuzzyDirs(Direction dir) {
        if (dir == Direction.CENTER) {
            return new Direction[] {Direction.CENTER};
        } else {
            // Attempted optimization to reduce bytecode usage from method calls
            // Can be optimized further by creating final arrays for each fuzzy scenario
            Direction right = dir.rotateRight();
            Direction left = dir.rotateLeft();
            Direction rightRight = right.rotateRight();
            if (clockwisePriority) {
                return new Direction[] {
                    dir,
                    right,
                    left,
                    rightRight,
                    rightRight.opposite(),
                    left.opposite(),
                    right.opposite(),
                    dir.opposite()
                };
            } else {
                return new Direction[] {
                    dir,
                    left,
                    right,
                    rightRight.opposite(),
                    rightRight,
                    right.opposite(),
                    left.opposite(),
                    dir.opposite()
                };
            }
        }
    }

    public MapLocation[] fuzzyLocs(MapLocation loc, Direction dir) {
        UnitType type = rc.getType();
        if (type == UnitType.BABY_RAT) {
            if (dir == Direction.CENTER) {
                return new MapLocation[]{};
            } else {
                // Attempted optimization to reduce bytecode usage from method calls
                // Can be optimized further by creating final arrays for each fuzzy scenario
                Direction right = dir.rotateRight();
                Direction left = dir.rotateLeft();
                Direction rightRight = right.rotateRight();
                if (clockwisePriority) {
                    return new MapLocation[]{
                        loc.add(dir),
                        loc.add(right),
                        loc.add(left),
                        loc.add(rightRight),
                        loc.add(rightRight.opposite()),
                        loc.add(left.opposite()),
                        loc.add(right.opposite()),
                        loc.add(dir.opposite())
                    };
                } else {
                    return new MapLocation[]{
                        loc.add(dir),
                        loc.add(left),
                        loc.add(right),
                        loc.add(rightRight.opposite()),
                        loc.add(rightRight),
                        loc.add(right.opposite()),
                        loc.add(left.opposite()),
                        loc.add(dir.opposite())
                    };
                }
            }
        } else {
            // TODO implement fuzzyBuild for rat kings
            return new MapLocation[]{};
        }
    }

    public Direction dirTo(MapLocation loc) {
        return rc.getLocation().directionTo(loc);
    }

    public boolean tryGrabCheese(MapLocation loc) throws GameActionException {
        if (rc.canPickUpCheese(loc)) {
            rc.pickUpCheese(loc);
            return true;
        }
        return false;
    }

    public boolean tryBuild(MapLocation loc, Buildable type) throws GameActionException {
        switch (type) {
            case BABY_RAT -> {
                if (rc.canBuildRat(loc)) {
                    rc.buildRat(loc);
                    return true;
                }
                return false;
            }
            case RAT_TRAP -> {
                if (rc.canPlaceRatTrap(loc)) {
                    rc.placeRatTrap(loc);
                    return true;
                }
                return false;
            }
            case CAT_TRAP -> {
                if (rc.canPlaceCatTrap(loc)) {
                    rc.placeCatTrap(loc);
                    return true;
                }
                return false;
            }
            default -> { return false; }
        }
    }

    public MapLocation fuzzyBuild(Direction dir, Buildable type) throws GameActionException {
        for (MapLocation loc : fuzzyLocs(rc.getLocation(), dir)) {
            if (tryBuild(loc, type)) {
                return loc;
            }
        }
        return null;
    }
}
