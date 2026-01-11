// copied from https://github.com/mhahn2003/bc25/blob/main/java/src/finals/Util.java
package v05_AlreadyUp.UnitModules;

import battlecode.common.*;
import v05_AlreadyUp.Debug;
import v05_AlreadyUp.Fast.FastIterableLocSet;
import v05_AlreadyUp.Robot;

public class Symmetry {

    // Symmetry type constants
    public static final int ROTATIONAL = 0;
    public static final int VERTICAL = 1;
    public static final int HORIZONTAL = 2;
    public static final int UNKNOWN = -1;

    private static int W, H;

    // Middle coordinates (for even-width maps, these are the two center columns/rows)
    private static int midX1, midX2;
    private static int midY1, midY2;

    // Symmetry state
    // -1 = unknown, 0 = rotational, 1 = vertical, 2 = horizontal
    private static int symmetry = UNKNOWN;

    // Track which symmetries have been disproven
    private static boolean[] symmetryBroken = new boolean[3];

    // Track which locations have been checked for each symmetry type
    // This prevents redundant checks across turns
    private static FastIterableLocSet rotationalCheckedLocs;
    private static FastIterableLocSet verticalCheckedLocs;
    private static FastIterableLocSet horizontalCheckedLocs;

    // Bytecode threshold - stop checking if we're running low
    private static final int BYTECODE_THRESHOLD = 2500;

    /**
     * Initialize the symmetry module.
     * Call this once during robot initialization, after MapData.init().
     */
    public static void init() {
        W = Robot.W;
        H = Robot.H;

        // Calculate middle coordinates
        // For even dimensions, midX1 and midX2 are the two center values
        // For odd dimensions, they're the same (the true center)
        if (W % 2 == 1) {
            midX1 = W / 2;
            midX2 = W / 2;
        } else {
            midX1 = W / 2 - 1;
            midX2 = W / 2;
        }

        if (H % 2 == 1) {
            midY1 = H / 2;
            midY2 = H / 2;
        } else {
            midY1 = H / 2 - 1;
            midY2 = H / 2;
        }

        symmetry = UNKNOWN;
        symmetryBroken = new boolean[3];

        rotationalCheckedLocs = new FastIterableLocSet(200);
        verticalCheckedLocs = new FastIterableLocSet(200);
        horizontalCheckedLocs = new FastIterableLocSet(200);
    }

    /**
     * Update symmetry detection.
     * Call this each turn after MapData.updateTurn().
     * Will check visible locations and try to eliminate impossible symmetries.
     */
    public static void update() throws GameActionException {
        // If we already know the symmetry, nothing to do
        if (symmetry != UNKNOWN) {
            return;
        }

        // Skip early turns to save bytecode for more important things
        if (Robot.rc.getRoundNum() <= 1) {
            return;
        }

        // Skip if low on bytecode
        if (Clock.getBytecodesLeft() < 5000) {
            return;
        }

        int x = Robot.rc.getLocation().x;
        int y = Robot.rc.getLocation().y;

        // Check vertical symmetry (mirror across vertical center line)
        if (!symmetryBroken[VERTICAL]) {
            checkVerticalSymmetry(x, y);
        }

        // Check horizontal symmetry (mirror across horizontal center line)
        if (!symmetryBroken[HORIZONTAL]) {
            checkHorizontalSymmetry(x, y);
        }

        // Check rotational symmetry (180° rotation)
        if (!symmetryBroken[ROTATIONAL]) {
            checkRotationalSymmetry(x, y);
        }
    }

    /**
     * Check for vertical symmetry violations near the vertical center line.
     */
    private static void checkVerticalSymmetry(int x, int y) throws GameActionException {
        // For vertical symmetry, we want to check locations near x = midX
        // The mirror of (x, y) is (W-1-x, y)

        if (x <= midX1) {
            // We're on the left side, check rightward toward center
            for (int i = 4; i >= 0; i--) {
                if (x + i >= midX2) {
                    for (int j = 0; j < 5; j++) {
                        if (j == 0) {
                            checkVerticalPair(x + i, y);
                        } else {
                            checkVerticalPair(x + i, y + j);
                            checkVerticalPair(x + i, y - j);
                        }
                        if (symmetryBroken[VERTICAL] || Clock.getBytecodesLeft() < BYTECODE_THRESHOLD) return;
                    }
                }
                if (symmetryBroken[VERTICAL] || Clock.getBytecodesLeft() < BYTECODE_THRESHOLD) return;
            }
        } else {
            // We're on the right side, check leftward toward center
            for (int i = 4; i >= 0; i--) {
                if (x - i <= midX1) {
                    for (int j = 0; j < 5; j++) {
                        if (j == 0) {
                            checkVerticalPair(x - i, y);
                        } else {
                            checkVerticalPair(x - i, y + j);
                            checkVerticalPair(x - i, y - j);
                        }
                        if (symmetryBroken[VERTICAL] || Clock.getBytecodesLeft() < BYTECODE_THRESHOLD) return;
                    }
                }
                if (symmetryBroken[VERTICAL] || Clock.getBytecodesLeft() < BYTECODE_THRESHOLD) return;
            }
        }
    }

    /**
     * Check a single vertical symmetry pair.
     */
    private static void checkVerticalPair(int x1, int y1) throws GameActionException {
        MapLocation loc1 = new MapLocation(x1, y1);
        MapLocation loc2 = new MapLocation(W - 1 - x1, y1);

        if (!Robot.rc.canSenseLocation(loc1)) return;
        if (verticalCheckedLocs.contains(loc1)) return;
        verticalCheckedLocs.add(loc1);

        if (checkPairMismatch(loc1, loc2, VERTICAL)) {
            symmetryBroken[VERTICAL] = true;
            if (Robot.rc.getID() == 10661 || Robot.rc.getID() == 1)
                Debug.println("VERTICAL symmetry ruled out: " + lastMismatchReason);
            tryDetermineSymmetry();
        }
    }

    /**
     * Check for horizontal symmetry violations near the horizontal center line.
     */
    private static void checkHorizontalSymmetry(int x, int y) throws GameActionException {
        // For horizontal symmetry, we want to check locations near y = midY
        // The mirror of (x, y) is (x, H-1-y)

        if (y <= midY1) {
            // We're on the bottom, check upward toward center
            for (int i = 4; i >= 0; i--) {
                if (y + i >= midY2) {
                    for (int j = 0; j < 5; j++) {
                        if (j == 0) {
                            checkHorizontalPair(x, y + i);
                        } else {
                            checkHorizontalPair(x + j, y + i);
                            checkHorizontalPair(x - j, y + i);
                        }
                        if (symmetryBroken[HORIZONTAL] || Clock.getBytecodesLeft() < BYTECODE_THRESHOLD) return;
                    }
                }
                if (symmetryBroken[HORIZONTAL] || Clock.getBytecodesLeft() < BYTECODE_THRESHOLD) return;
            }
        } else {
            // We're on the top, check downward toward center
            for (int i = 4; i >= 0; i--) {
                if (y - i <= midY1) {
                    for (int j = 0; j < 5; j++) {
                        if (j == 0) {
                            checkHorizontalPair(x, y - i);
                        } else {
                            checkHorizontalPair(x + j, y - i);
                            checkHorizontalPair(x - j, y - i);
                        }
                        if (symmetryBroken[HORIZONTAL] || Clock.getBytecodesLeft() < BYTECODE_THRESHOLD) return;
                    }
                }
                if (symmetryBroken[HORIZONTAL] || Clock.getBytecodesLeft() < BYTECODE_THRESHOLD) return;
            }
        }
    }

    /**
     * Check a single horizontal symmetry pair.
     */
    private static void checkHorizontalPair(int x1, int y1) throws GameActionException {
        MapLocation loc1 = new MapLocation(x1, y1);
        MapLocation loc2 = new MapLocation(x1, H - 1 - y1);

        if (!Robot.rc.canSenseLocation(loc1)) return;
        if (horizontalCheckedLocs.contains(loc1)) return;
        horizontalCheckedLocs.add(loc1);

        if (checkPairMismatch(loc1, loc2, HORIZONTAL)) {
            symmetryBroken[HORIZONTAL] = true;
            if (Robot.rc.getID() == 10661 || Robot.rc.getID() == 1)
                Debug.println("HORIZONTAL symmetry ruled out: " + lastMismatchReason);
            tryDetermineSymmetry();
        }
    }

    /**
     * Check for rotational symmetry violations.
     */
    private static void checkRotationalSymmetry(int x, int y) throws GameActionException {
        // For rotational symmetry, the mirror of (x, y) is (W-1-x, H-1-y)
        // We check in the quadrant we're in, moving toward the center

        if (x <= midX1 && y <= midY1) {
            // Bottom-left quadrant
            for (int i = 4; i >= 0; i--) {
                for (int j = 0; j < 5; j++) {
                    checkRotationalPair(x + i, y + j);
                    if (symmetryBroken[ROTATIONAL] || Clock.getBytecodesLeft() < BYTECODE_THRESHOLD) return;
                }
                if (symmetryBroken[ROTATIONAL] || Clock.getBytecodesLeft() < BYTECODE_THRESHOLD) return;
            }
        } else if (x <= midX1 && y >= midY2) {
            // Top-left quadrant
            for (int i = 4; i >= 0; i--) {
                for (int j = 0; j < 5; j++) {
                    checkRotationalPair(x + i, y - j);
                    if (symmetryBroken[ROTATIONAL] || Clock.getBytecodesLeft() < BYTECODE_THRESHOLD) return;
                }
                if (symmetryBroken[ROTATIONAL] || Clock.getBytecodesLeft() < BYTECODE_THRESHOLD) return;
            }
        } else if (x >= midX2 && y <= midY1) {
            // Bottom-right quadrant
            for (int i = 4; i >= 0; i--) {
                for (int j = 0; j < 5; j++) {
                    checkRotationalPair(x - i, y + j);
                    if (symmetryBroken[ROTATIONAL] || Clock.getBytecodesLeft() < BYTECODE_THRESHOLD) return;
                }
                if (symmetryBroken[ROTATIONAL] || Clock.getBytecodesLeft() < BYTECODE_THRESHOLD) return;
            }
        } else {
            // Top-right quadrant
            for (int i = 4; i >= 0; i--) {
                for (int j = 0; j < 5; j++) {
                    checkRotationalPair(x - i, y - j);
                    if (symmetryBroken[ROTATIONAL] || Clock.getBytecodesLeft() < BYTECODE_THRESHOLD) return;
                }
                if (symmetryBroken[ROTATIONAL] || Clock.getBytecodesLeft() < BYTECODE_THRESHOLD) return;
            }
        }
    }

    /**
     * Check a single rotational symmetry pair.
     */
    private static void checkRotationalPair(int x1, int y1) throws GameActionException {
        MapLocation loc1 = new MapLocation(x1, y1);
        MapLocation loc2 = new MapLocation(W - 1 - x1, H - 1 - y1);

        if (!Robot.rc.canSenseLocation(loc1)) return;
        if (rotationalCheckedLocs.contains(loc1)) return;
        rotationalCheckedLocs.add(loc1);

        if (checkPairMismatch(loc1, loc2, ROTATIONAL)) {
            symmetryBroken[ROTATIONAL] = true;
            if (Robot.rc.getID() == 10661 || Robot.rc.getID() == 1)
                Debug.println("ROTATIONAL symmetry ruled out: " + lastMismatchReason);
            tryDetermineSymmetry();
        }
    }

    // Stores the reason for the last mismatch found (used for debug output)
    private static String lastMismatchReason = null;

    /**
     * Check if two locations have mismatched terrain, disproving a symmetry.
     * Uses MapData for locations we've seen before, or live sensing for visible locations.
     *
     * @return true if there's a mismatch (symmetry is broken)
     */
    private static boolean checkPairMismatch(MapLocation loc1, MapLocation loc2, int symmetryType) throws GameActionException {
        if (loc1.equals(loc2)) return false;

        // We need to know terrain at both locations
        // Use MapData if we've seen it, otherwise try to sense it

        boolean loc1Sensed = Robot.rc.canSenseLocation(loc1);
        boolean loc2Sensed = Robot.rc.canSenseLocation(loc2);
        boolean loc1Seen = MapData.hasSeen(loc1);
        boolean loc2Seen = MapData.hasSeen(loc2);

        // We need info on both locations
        if (!loc1Sensed && !loc1Seen) return false;
        if (!loc2Sensed && !loc2Seen) return false;

        // Get wall status
        boolean loc1Wall, loc2Wall;
        boolean loc1Cheese, loc2Cheese;

        if (loc1Sensed) {
            MapInfo info1 = Robot.rc.senseMapInfo(loc1);
            loc1Wall = !info1.isPassable();
            loc1Cheese = info1.hasCheeseMine();
        } else {
            loc1Wall = MapData.isWall(loc1);
            loc1Cheese = MapData.hasCheeseMine(loc1);
        }

        if (loc2Sensed) {
            MapInfo info2 = Robot.rc.senseMapInfo(loc2);
            loc2Wall = !info2.isPassable();
            loc2Cheese = info2.hasCheeseMine();
        } else {
            loc2Wall = MapData.isWall(loc2);
            loc2Cheese = MapData.hasCheeseMine(loc2);
        }

        // Check for mismatches
        if (loc1Wall != loc2Wall) {
            lastMismatchReason =
                "wall mismatch (" + loc1 + " wall=" + loc1Wall + ", " + loc2 + " wall=" + loc2Wall + ")";
            return true;
        }
        if (loc1Cheese != loc2Cheese) {
            lastMismatchReason =
                "cheese mine mismatch (" + loc1 + " cheese=" + loc1Cheese + ", " + loc2 + " cheese=" + loc2Cheese + ")";
            return true;
        }
        return false;
    }

    /**
     * Try to determine the symmetry after a symmetry type is broken.
     * If only one symmetry type remains unbroken, we know that's the correct one.
     *
     * @return true if symmetry was determined, false otherwise
     */
    public static boolean tryDetermineSymmetry() {
        if (symmetry != UNKNOWN) return true;

        int unbrokenCount = 0;
        int lastUnbroken = UNKNOWN;

        for (int i = 0; i < 3; i++) {
            if (!symmetryBroken[i]) {
                unbrokenCount++;
                lastUnbroken = i;
            }
        }

        if (unbrokenCount == 1) {
            symmetry = lastUnbroken;
            Debug.println("*** SYMMETRY CONFIRMED: " + getSymmetryName(symmetry) + " ***");
            return true;
        }
        return false;
    }

    /**
     * Mark a specific symmetry type as ruled out (broken).
     * Used when receiving symmetry info from squeaks or shared array.
     *
     * @param symmetryType The symmetry type to rule out (ROTATIONAL, VERTICAL, or HORIZONTAL)
     * @return true if this changed anything (wasn't already broken)
     */
    public static boolean ruleOut(int symmetryType) {
        if (symmetryType < 0 || symmetryType > 2) return false;
        if (symmetryBroken[symmetryType]) return false;

        symmetryBroken[symmetryType] = true;
        if (Robot.rc.getID() == 10661 || Robot.rc.getID() == 1)
            Debug.println(getSymmetryName(symmetryType) + " symmetry ruled out (external)");
        return true;
    }

    /**
     * Set the confirmed symmetry directly.
     * Used when reading confirmed symmetry from shared array.
     *
     * @param confirmedSymmetry The confirmed symmetry type
     */
    public static void setConfirmedSymmetry(int confirmedSymmetry) {
        if (confirmedSymmetry >= ROTATIONAL && confirmedSymmetry <= HORIZONTAL) {
            symmetry = confirmedSymmetry;
            // Mark all others as broken
            for (int i = 0; i < 3; i++) {
                symmetryBroken[i] = (i != confirmedSymmetry);
            }
            Debug.println("*** SYMMETRY SET FROM COMMS: " + getSymmetryName(symmetry) + " ***");
        }
    }

    /**
     * Get the current broken state as a 3-bit integer.
     * Bit 0 = rotational broken, Bit 1 = vertical broken, Bit 2 = horizontal broken.
     *
     * @return 3-bit integer representing broken symmetries
     */
    public static int getBrokenBits() {
        int bits = 0;
        if (symmetryBroken[ROTATIONAL]) bits |= 1;
        if (symmetryBroken[VERTICAL]) bits |= 2;
        if (symmetryBroken[HORIZONTAL]) bits |= 4;
        return bits;
    }

    /**
     * Apply broken bits from external source (squeak or comms).
     * Only marks symmetries as broken, never un-breaks them.
     *
     * @param brokenBits 3-bit integer where bit 0=rotational, bit 1=vertical, bit 2=horizontal
     * @return true if any new information was learned
     */
    public static boolean applyBrokenBits(int brokenBits) {
        boolean changed = false;
        if ((brokenBits & 1) != 0 && !symmetryBroken[ROTATIONAL]) {
            symmetryBroken[ROTATIONAL] = true;
            changed = true;
        }
        if ((brokenBits & 2) != 0 && !symmetryBroken[VERTICAL]) {
            symmetryBroken[VERTICAL] = true;
            changed = true;
        }
        if ((brokenBits & 4) != 0 && !symmetryBroken[HORIZONTAL]) {
            symmetryBroken[HORIZONTAL] = true;
            changed = true;
        }
        return changed;
    }

    /**
     * Get the current known symmetry.
     *
     * @return UNKNOWN (-1), ROTATIONAL (0), VERTICAL (1), or HORIZONTAL (2)
     */
    public static int getSymmetry() {
        return symmetry;
    }

    /**
     * Check if the symmetry has been determined.
     */
    public static boolean isKnown() {
        return symmetry != UNKNOWN;
    }

    /**
     * Check if a specific symmetry type is still possible.
     */
    public static boolean isPossible(int symmetryType) {
        return !symmetryBroken[symmetryType];
    }

    /**
     * Get the symmetric location for a given location.
     * Only valid if symmetry is known!
     *
     * @param loc The location to mirror
     * @return The mirrored location, or null if symmetry is unknown
     */
    public static MapLocation getSymmetricLocation(MapLocation loc) {
        return getSymmetricLocation(loc, symmetry);
    }

    /**
     * Get the symmetric location for a given location under a specific symmetry type.
     */
    public static MapLocation getSymmetricLocation(MapLocation loc, int symmetryType) {
        switch (symmetryType) {
            case ROTATIONAL:
                return new MapLocation(W - 1 - loc.x, H - 1 - loc.y);
            case VERTICAL:
                return new MapLocation(W - 1 - loc.x, loc.y);
            case HORIZONTAL:
                return new MapLocation(loc.x, H - 1 - loc.y);
            default:
                return null;
        }
    }

    /**
     * Get all possible enemy spawn locations based on our spawn and possible symmetries.
     * Useful when symmetry is not yet known.
     *
     * @param ourSpawn Our team's spawn location
     * @return Array of 1-3 possible enemy spawn locations
     */
    public static MapLocation[] getPossibleEnemySpawns(MapLocation ourSpawn) {
        int count = 0;
        for (int i = 0; i < 3; i++) {
            if (!symmetryBroken[i]) count++;
        }

        MapLocation[] result = new MapLocation[count];
        int idx = 0;
        for (int i = 0; i < 3; i++) {
            if (!symmetryBroken[i]) {
                result[idx++] = getSymmetricLocation(ourSpawn, i);
            }
        }
        return result;
    }

    /**
     * Get human-readable name for a symmetry type.
     */
    public static String getSymmetryName(int symmetryType) {
        switch (symmetryType) {
            case ROTATIONAL:
                return "ROTATIONAL";
            case VERTICAL:
                return "VERTICAL";
            case HORIZONTAL:
                return "HORIZONTAL";
            default:
                return "UNKNOWN";
        }
    }

    /**
     * Debug method to print current symmetry state.
     */
    public static void debugPrint() {
        Debug.println("Symmetry State:");
        Debug.println("  Known: " + getSymmetryName(symmetry));
        Debug.println("  Rotational possible: " + !symmetryBroken[ROTATIONAL]);
        Debug.println("  Vertical possible: " + !symmetryBroken[VERTICAL]);
        Debug.println("  Horizontal possible: " + !symmetryBroken[HORIZONTAL]);
    }
}

