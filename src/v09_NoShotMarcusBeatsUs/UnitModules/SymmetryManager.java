// Stolen from https://github.com/IvanGeffner/BC25/blob/master/basic45/SymmetryManager.java
package v09_NoShotMarcusBeatsUs.UnitModules;

import battlecode.common.*;
import v09_NoShotMarcusBeatsUs.Robot;
import v09_NoShotMarcusBeatsUs.Debug;

/**
 * Class used to compute / keep track of the symmetry. Only used for the first soldiers spawned from a paint tower.
 */

public class SymmetryManager {

    public static final int H = 1, V = 2, R = 4;
    static final int HC = (~H) & 7, VC = (~V) & 7, RC = (~R) & 7;

    static boolean foundH = false, foundR = false, foundV = false;

    static MapLocation base = null;
    static MapLocation bR, bH, bV;

    static MapLocation target;

    static int discardedSyms = 0;

    static MapLocation L;
    static int symX, symY;

    static long w, r;

    static long[] mapWalls = new long[60];
    static long[] mapRuins = new long[60];
    static long[] mapVision = new long[60];

    public static void discardH() {
        if ((discardedSyms & H) == 0) {
            discardedSyms |= H;
            Debug.println("SymmetryManager: Ruled out HORIZONTAL symmetry at turn " + Robot.turnCount);
        }
    }

    public static void discardV() {
        if ((discardedSyms & V) == 0) {
            discardedSyms |= V;
            Debug.println("SymmetryManager: Ruled out VERTICAL symmetry at turn " + Robot.turnCount);
        }
    }

    public static void discardR() {
        if ((discardedSyms & R) == 0) {
            discardedSyms |= R;
            Debug.println("SymmetryManager: Ruled out ROTATIONAL symmetry at turn " + Robot.turnCount);
        }
    }

    public static int getSym() {
        return switch (discardedSyms) {
            case HC -> H;
            case VC -> V;
            case RC -> R;
            default -> 0;
        };
    }
    
    /**
     * Returns the determined symmetry type as a string for debugging.
     * @return "H" for horizontal, "V" for vertical, "R" for rotational, "?" for unknown, "NONE" for no symmetry
     */
    public static String getSymString() {
        int sym = getSym();
        return switch (sym) {
            case H -> "H";
            case V -> "V";
            case R -> "R";
            default -> {
                if (discardedSyms == (H | V | R)) {
                    yield "NONE";
                }
                yield "?";
            }
        };
    }
    
    /**
     * Returns true if a symmetry has been determined (only one remains).
     */
    public static boolean isSymmetryDetermined() {
        return getSym() != 0;
    }
    
    /**
     * Returns the current discarded symmetries bitmask (for debugging).
     */
    public static int getDiscardedSyms() {
        return discardedSyms;
    }

    public static void checkSym() {
        if (base == null) return;
        if (Clock.getBytecodesLeft() < 400) return;
        if (getSym() != 0) return;
        
        int previousDiscarded = discardedSyms;
        MapInfo[] infos = Robot.rc.senseNearbyMapInfos();
        for (MapInfo m : infos) {
            if (Clock.getBytecodesLeft() < 400) return;
            L = m.getMapLocation();
            mapVision[L.x] |= (1L << L.y);
            w = m.isWall() ? 1L : 0L;
            r = m.hasCheeseMine() ? 1L : 0L;
            mapWalls[L.x] |= (w << L.y);
            mapRuins[L.x] |= (r << L.y);
            symX = Robot.W - L.x - 1;
            symY = Robot.H - L.y - 1;
            if (((mapVision[symX] & (1L << L.y)) != 0) && (((mapWalls[symX] >>> L.y) & 1) != w || ((mapRuins[symX] >>> L.y) & 1) != r))
                discardH();
            if (((mapVision[L.x] & (1L << symY)) != 0) && (((mapWalls[L.x] >>> symY) & 1) != w || ((mapRuins[L.x] >>> symY) & 1) != r))
                discardV();
            if (((mapVision[symX] & (1L << symY)) != 0) && (((mapWalls[symX] >>> symY) & 1) != w || ((mapRuins[symX] >>> symY) & 1) != r))
                discardR();
        }
        
        // Check if we just determined the symmetry
        if (previousDiscarded != discardedSyms && getSym() != 0) {
            String symType = getSymString();
            Debug.println("SymmetryManager: DETERMINED symmetry = " + symType + " at turn " + Robot.turnCount);
        }
    }

    public static MapLocation getSymmetric(MapLocation loc) {
        return switch (getSym()) {
            case H -> new MapLocation(Robot.W - loc.x - 1, loc.y);
            case V -> new MapLocation(loc.x, Robot.H - loc.y - 1);
            case R -> new MapLocation(Robot.W - loc.x - 1, Robot.H - loc.y - 1);
            default -> null;
        };
    }

    public static void setBase(MapLocation loc) {
        base = loc;
        bR = new MapLocation(Robot.W - base.x - 1, Robot.H - base.y - 1);
        bV = new MapLocation(base.x, Robot.H - base.y - 1);
        bH = new MapLocation(Robot.W - base.x - 1, base.y);
    }

    static MapLocation getTarget() {
        if (base == null) return null;
        target = null;
        MapLocation myLoc = Robot.rc.getLocation();
        if ((discardedSyms & R) == 0 && !foundR) {
            if (myLoc.distanceSquaredTo(bR) < 10) foundR = true;
            else return bR;
        }
        if ((discardedSyms & V) == 0 && !foundV) {
            if (myLoc.distanceSquaredTo(bV) < 10) foundV = true;
            else return bV;
        }
        if ((discardedSyms & H) == 0 && !foundH) {
            if (myLoc.distanceSquaredTo(bH) < 10) foundH = true;
            else return bH;
        }
        return null;
    }

}