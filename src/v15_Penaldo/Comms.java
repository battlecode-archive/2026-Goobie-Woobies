package v15_Penaldo;

import battlecode.common.*;
import v15_Penaldo.Fast.FastIntSet;

/**
 * Bit-stream based communication system.
 * <p>
 * Treats the 64-slot shared array (each slot 10 bits) as a contiguous 640-bit
 * buffer.
 * This allows efficient packing of data that doesn't align to 10-bit
 * boundaries.
 * <p>
 * Memory Layout:
 * [0-64] : 5 Rat King locations (12 bits location + RAT_KING_INFO_BITS info
 * each = 65 bits)
 * [65-67] : Symmetry (3 bits) (one bit per symmetry type disqualified)
 * [68] : Cheese mines rewritten flag (1 bit)
 * [69-639] : Tagged locations (12 bits location each + tag bits (0 rn))
 * <p>
 */
public class Comms {
    // total bits (640)
    private static final int TOTAL_BITS = 10 * GameConstants.SHARED_ARRAY_SIZE;

    // bits for a maploc (6 for each coord)
    private static final int LOCATION_BITS = 12;
    // symmetry bits
    // 3 bits: one for each symmetry type (rotational, vertical, horizontal) being
    // disqualified
    private static final int SYMMETRY_BITS = 3;
    // rewritten flag: 1 bit indicating cheese mines have been rewritten to only
    // include one loc per symmetric pair
    private static final int REWRITTEN_FLAG_BITS = 1;

    // Squeak bit layout constants
    // Layout: [bits 0-12: first loc] [bits 13-25: second loc] [bits 26-28:
    // symmetry] [bit 29: combat] [bits 30-31: unused]
    private static final int SQUEAK_FIRST_LOC_BITS = 13;
    private static final int SQUEAK_SECOND_LOC_SHIFT = 13;
    private static final int SQUEAK_SYMMETRY_SHIFT = 26;
    private static final int SQUEAK_COMBAT_BIT_POSITION = 29;
    // Masks for squeak bit extraction
    private static final int SQUEAK_LOC_MASK = 0x1FFF; // 13 bits: (1 << 13) - 1
    private static final int SQUEAK_SYMMETRY_MASK = 0x7; // 3 bits: (1 << 3) - 1

    // types of info stored with rat king locations. Num entries determines how many
    // bits used
    public enum RatKingLocInfo {
        ALIVE_INDICATOR
    }

    // bits needed for rat king location info
    private static final int RAT_KING_INFO_BITS = Util.bitsNeeded(RatKingLocInfo.values().length);
    // bits per rat king location (location + info)
    private static final int RAT_KING_LOCATION_BITS = LOCATION_BITS + RAT_KING_INFO_BITS;
    // bit offset where rat king section ends (5 rat kings * 13 bits + 3 reserved =
    // 68)
    private static final int RAT_KING_SECTION_END = GameConstants.MAX_NUMBER_OF_RAT_KINGS * RAT_KING_LOCATION_BITS;
    private static final int SYMMETRY_SECTION_END = RAT_KING_SECTION_END + SYMMETRY_BITS;
    private static final int REWRITTEN_FLAG_SECTION_END = SYMMETRY_SECTION_END + REWRITTEN_FLAG_BITS;

    // types of locs that are stored as tagged locations. Num entries here
    // determines how many bits used for tag
    // (2 entries == 1 bit, 3-4 entries == 2 bits, etc.)
    public enum LocationType {
        // WALL,
        // CHEESE_MINE
    }

    // how many things we have for tag_bits, is how many location types there are (2
    // things == 1 bit needed, 3 things
    // == 2 bits needed, etc.)
    // If LocationType is empty, we don't need any tag bits
    private static final int TAG_BITS = LocationType.values().length == 0 ? 0
            : Util.bitsNeeded(LocationType.values().length);
    // how many bits a tagged location will take up (now just LOCATION_BITS since we
    // only store cheese mines)
    private static final int TAGGED_LOCATION_BITS = LOCATION_BITS + TAG_BITS;
    // how many tagged locs we can store!!!
    private static final int MAX_TAGGED_LOCATIONS = (TOTAL_BITS - REWRITTEN_FLAG_SECTION_END) / TAGGED_LOCATION_BITS;

    // Null tagged location value: (NULL_LOCATION_INT << TAG_BITS) | 0
    private static final int NULL_TAGGED_LOCATION_INT = (Util.NULL_LOCATION_INT << TAG_BITS);

    // rat kings index in array, 0-4 (for rat kings only)
    public static int ratKingIndex = 0;

    // Buffer for discovered POI locations (cheese mines, etc.) to send to rat king
    // Only emptied when in range of a rat king
    public static final FastIntSet discoveredPOILocsForKing = new FastIntSet();

    // Buffer for discovered POI locations (cheese mines, etc.) to squeak generally
    // Emptied at end of turn when not in range of rat king
    private static final FastIntSet discoveredPOILocs = new FastIntSet();

    // Boolean flags for symmetry info
    // Set to true when we learn new symmetry disqualification
    public static boolean hasNewSymmetryToRelay = false; // Squeaked ASAP when not in range of king
    public static boolean hasNewSymmetryForKing = false; // Only squeaked when in range of king

    // Track progress of initializing tagged location slots to null (first rat king
    // only)
    // -1 means initialization complete, >= 0 means next slot to clear
    private static int taggedLocInitProgress = 0;
    private static boolean isFirstRatKing = false;

    // Track previous alive bit states for each rat king to detect if they flipped
    // -1 = never seen, 0 = bit was 0 last turn, 1 = bit was 1 last turn
    private static final int[] previousAliveBits = new int[] { -1, -1, -1, -1, -1 };

    // Pointer to top of stack for tagged locations (points to next empty slot)
    private static int taggedLocReadingPointer = 0;

    // Local tracking of what's in the shared array (avoids expensive reads)
    private static final FastIntSet locationsInSharedArray = new FastIntSet();

    // Rewriting mode: when true, first rat king is rewriting shared array (stops
    // reading from it)
    private static boolean isRewritingSharedArray = false;
    // Two-pointer approach: readPointer reads existing locs, writePointer writes
    // kept locs
    private static int rewritingReadPointer = 0;
    private static int rewritingWritePointer = 0;
    // Flag to print debug info on next turn after rewriting completes
    private static boolean shouldPrintRewrittenCheeseMines = false;

    // Flag to track if we need to re-read from start after rewrite
    private static boolean needsRereadAfterRewrite = false;
    // Cached result of isCheeseMinesRewritten (once true, stays true forever)
    private static Boolean cachedIsCheeseMinesRewritten = null;

    static int nearbyAllyCount;
    static final FastIntSet processedSqueaks = new FastIntSet();

    public static void init() throws GameActionException {
        if (Robot.rc.getType().isRatKingType()) {
            assignRatKingIndex();
        }
    }

    private static void assignRatKingIndex() throws GameActionException {
        int currentRound = Robot.rc.getRoundNum();

        // on round 1, all slots are uninitialized, so choose first index and set others
        // to null
        if (currentRound == 1) {
            ratKingIndex = 0;
            isFirstRatKing = true;
            taggedLocInitProgress = 0;
            writeTaggedRatKingLoc(ratKingIndex, Robot.rc.getLocation(), RatKingLocInfo.ALIVE_INDICATOR);
            for (int j = 1; j < GameConstants.MAX_NUMBER_OF_RAT_KINGS; j++) {
                writeTaggedRatKingLoc(j, null, null);
            }
            return;
        }

        // Find first empty slot and claim it
        int firstEmptyIndex = -1;
        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            int bitOffset = i * RAT_KING_LOCATION_BITS;
            int combined = readBits(bitOffset, RAT_KING_LOCATION_BITS);

            boolean isLocEmpty = (combined >> RAT_KING_INFO_BITS) == Util.NULL_LOCATION_INT;
            if (isLocEmpty) {
                firstEmptyIndex = i;
                break;
            }
        }

        if (Debug.FAIL_FAST && firstEmptyIndex == -1) {
            throw new IllegalStateException("rat kings should ALWAYS be able to find an empty rat king tagged loc in " +
                    "global arr");
        }

        Debug.println(Debug.INFO, "Me, a rat king, got index: " + firstEmptyIndex);
        ratKingIndex = firstEmptyIndex;
        taggedLocInitProgress = -1; // Not first rat king, skip initialization
        writeTaggedRatKingLoc(ratKingIndex, Robot.rc.getLocation(), RatKingLocInfo.ALIVE_INDICATOR);
    }

    /**
     * Gradually initializes tagged location slots to null using spare bytecode.
     * Only the first rat king should call this.
     */
    public static boolean initTaggedLocsWithSpareBytecode(int maxBytecode) throws GameActionException {
        if (!isFirstRatKing || taggedLocInitProgress < 0) {
            return true;
        }

        int startBytecode = Clock.getBytecodeNum();
        int maxSlots = MAX_TAGGED_LOCATIONS;

        while (taggedLocInitProgress < maxSlots) {
            // Check if we have enough bytecode for one more clear operation
            // Each clearTaggedLoc costs ~100-150 bytecode due to bit manipulation
            if (Clock.getBytecodeNum() - startBytecode > maxBytecode - 200) {
                return false; // Not done, continue next turn
            }

            clearTaggedLoc(taggedLocInitProgress);
            taggedLocInitProgress++;
        }

        // All slots initialized
        taggedLocInitProgress = -1;
        Debug.println("Tagged location initialization complete");
        return true;
    }

    /**
     * Returns true if tagged location initialization is complete.
     */
    public static boolean isTaggedLocsInitialized() {
        return taggedLocInitProgress < 0;
    }

    // region ============== SQUEAK HANDLING ==============

    /**
     * Centralized squeak method. This is the ONLY place that should call
     * Robot.rc.squeak().
     * All squeaking logic should go through this method.
     *
     * @param data The data to squeak (typically a packed int)
     * @return true if the squeak was successful, false otherwise
     */
    public static boolean trySqueak(int data) throws GameActionException {
        return Robot.rc.squeak(data);
    }

    /**
     * Packs two tagged location ints and symmetry info into one 32-bit int for
     * squeaking.
     * Layout: [bits 0-12: first loc] [bits 13-25: second loc] [bits 26-28:
     * symmetry] [bit 29: combat] [bits 30-31: unused]
     *
     * @param loc1         First tagged location int
     * @param loc2         Second tagged location int
     * @param symmetryBits 3-bit symmetry info (bits 0-2: R, V, H disqualified)
     * @param isCombat     Whether this squeak is for combat (cry for help)
     * @return Packed 32-bit int ready to squeak
     */
    private static int packDualTaggedLocationsWithSymmetry(int loc1, int loc2, int symmetryBits, boolean isCombat) {
        int packed = (loc1 & SQUEAK_LOC_MASK) | ((loc2 & SQUEAK_LOC_MASK) << SQUEAK_SECOND_LOC_SHIFT);
        packed |= (symmetryBits & SQUEAK_SYMMETRY_MASK) << SQUEAK_SYMMETRY_SHIFT;
        if (isCombat) {
            packed |= 1 << SQUEAK_COMBAT_BIT_POSITION;
        }
        return packed;
    }

    /**
     * Extracts symmetry bits from a packed squeak.
     *
     * @param packedSqueak The packed 32-bit squeak
     * @return 3-bit symmetry info (bits 0-2: R, V, H disqualified)
     */
    private static int extractSymmetryBits(int packedSqueak) {
        return (packedSqueak >> SQUEAK_SYMMETRY_SHIFT) & SQUEAK_SYMMETRY_MASK;
    }

    /**
     * Gets up to 2 items from a FastIntSet and removes them.
     * FastIntSet stores items as characters in a StringBuilder, so we read from
     * keys directly.
     *
     * @param set The FastIntSet to get items from
     * @return Array with up to 2 items [loc1, loc2], or null if set is empty
     */
    private static int[] getAndRemoveUpTo2(FastIntSet set) {
        if (set.size() == 0) {
            return null;
        }

        // Read items from StringBuilder (stored as characters)
        StringBuilder keys = set.keys;
        int loc1 = keys.charAt(0);
        int loc2 = (keys.length() > 1) ? keys.charAt(1) : NULL_TAGGED_LOCATION_INT;

        set.remove(loc1);
        if (loc2 != NULL_TAGGED_LOCATION_INT) {
            set.remove(loc2);
        }

        return new int[] { loc1, loc2 };
    }

    // /**
    // * Checks if we are in range of any rat king.
    // */
    // public static boolean isRatKingInRange() throws GameActionException {
    // MapLocation myLoc = Robot.rc.getLocation();
    // int myX = myLoc.x, myY = myLoc.y;
    //
    // for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
    // int bitOffset = i * RAT_KING_LOCATION_BITS;
    // int combined = readBits(bitOffset, RAT_KING_LOCATION_BITS);
    // int encodedLoc = combined >> RAT_KING_INFO_BITS;
    //
    // int kx = (encodedLoc >> 6) & 0x3F;
    // int ky = encodedLoc & 0x3F;
    // if (kx >= 60 || ky >= 60) continue;
    //
    // int dx = kx - myX, dy = ky - myY;
    // if (dx * dx + dy * dy <= SQUEAK_TO_KING_RANGE_SQ) {
    // return true;
    // }
    // }
    // return false;
    // }

    /**
     * Gets the symmetry bits to include in a squeak.
     * Returns 0 if global symmetry is known, otherwise returns current local
     * disqualifications.
     */
    private static int getSymmetryBitsForSqueak() throws GameActionException {
        if (isSymmetryGloballyKnown()) {
            return 0; // Don't squeak symmetry if it's already globally known
        }
        return getCurrentSymmetryBits();
    }

    /**
     * Called at end of turn by baby rats to squeak buffered information.
     * Determines what to squeak based on the situation, then makes a single squeak
     * attempt.
     */
    public static void squeakBufferedInfoAtEndOfTurn(boolean isRatKingInRange) throws GameActionException {
        int symmetryBits = getSymmetryBitsForSqueak();
        boolean hasSymmetryInfo = symmetryBits != 0;

        // Determine what locations to squeak
        int loc1 = NULL_TAGGED_LOCATION_INT;
        int loc2 = NULL_TAGGED_LOCATION_INT;
        boolean shouldSqueak = false;
        boolean shouldClearRelaySymmFlag = false;
        boolean shouldClearKingSymmFlag = false;
        boolean isCombatSqueak = false;

        if (isRatKingInRange) {
            // In range of rat king: use king buffer
            // If buffer has stuff, squeak that
            if (discoveredPOILocsForKing.size() > 0) {
                int[] locs = getAndRemoveUpTo2(discoveredPOILocsForKing);
                if (locs != null) {
                    loc1 = locs[0];
                    loc2 = locs[1];
                    shouldSqueak = true;
                    shouldClearKingSymmFlag = true;
                }
            }
            // If have new symm info for king, ensure we squeak it (with null locs if no
            // buffer items)
            if (hasSymmetryInfo && hasNewSymmetryForKing) {
                Debug.addIndicatorString(" SQUEAK SYMM 2 KING ");
                shouldSqueak = true;
                shouldClearKingSymmFlag = true;
            }
        } else {
            // NOT in range of rat king: use normal buffer
            // If buffer has stuff, squeak that
            // if (discoveredPOILocs.size() > 0) {
            // int[] locs = getAndRemoveUpTo2(discoveredPOILocs);
            // if (locs != null) {
            // loc1 = locs[0];
            // loc2 = locs[1];
            // shouldSqueak = true;
            // shouldClearRelaySymmFlag = true;
            // }
            // }
            // If have new symm info to relay, ensure we squeak it (with null locs if no
            // buffer items)
            if (hasSymmetryInfo && hasNewSymmetryToRelay) {
                shouldSqueak = true;
                shouldClearRelaySymmFlag = true;
            }
        }

        RobotInfo[] robots = Robot.rc.senseNearbyRobots(Robot.visionRadiusSquared, Robot.opponent);
        if (robots.length != 0) {
            shouldSqueak = true;
            isCombatSqueak = true;
        }

        // No new locs to squeak, and no new symm info to squeak
        if (!shouldSqueak) {
            return;
        }

        int packed = packDualTaggedLocationsWithSymmetry(loc1, loc2, symmetryBits, isCombatSqueak);
        if (trySqueak(packed)) {
            if (shouldClearRelaySymmFlag) {
                hasNewSymmetryToRelay = false;
            }
            if (shouldClearKingSymmFlag) {
                hasNewSymmetryForKing = false;
            }
        } else {
            // Put back locations if squeak failed
            if (isRatKingInRange) {
                if (loc1 != NULL_TAGGED_LOCATION_INT) {
                    discoveredPOILocsForKing.add(loc1);
                }
                if (loc2 != NULL_TAGGED_LOCATION_INT) {
                    discoveredPOILocsForKing.add(loc2);
                }
            } else {
                if (loc1 != NULL_TAGGED_LOCATION_INT) {
                    discoveredPOILocs.add(loc1);
                }
                if (loc2 != NULL_TAGGED_LOCATION_INT) {
                    discoveredPOILocs.add(loc2);
                }
            }
        }
    }

    public static void readSqueaks() throws GameActionException {
        Message[] squeaks = Robot.rc.readSqueaks(-1);
        nearbyAllyCount = squeaks.length;
        for (int i = squeaks.length; --i >= 0;) {
            int content = squeaks[i].getBytes();
            if (processedSqueaks.contains(content))
                continue;

            processDualLocationSqueak(squeaks[i].getSource(), content);
            processedSqueaks.add(content);
        }
    }

    /**
     * Processes a dual-location squeak. Checks symmetry bits first, then processes
     * locations.
     * A squeak is processed if it has either tagged locations OR symmetry info.
     * Only skipped if both are null/empty.
     *
     * @param packedSqueak The packed 32-bit squeak containing up to 2 locations and
     *                     symmetry info
     */
    public static void processDualLocationSqueak(MapLocation squeakLoc, int packedSqueak) throws GameActionException {
        // Was squeak a cry for help (combat bit is at position 29, after symmetry bits)
        int combatBit = packedSqueak & (1 << SQUEAK_COMBAT_BIT_POSITION);

        if (combatBit != 0) {
            Robot.helpTarget = squeakLoc;
        }

        // Extract symmetry bits first (bits 26-28)
        int symmetryBits = extractSymmetryBits(packedSqueak);

        // Extract location bits
        int taggedLoc1 = packedSqueak & SQUEAK_LOC_MASK;
        int taggedLoc2 = (packedSqueak >> SQUEAK_SECOND_LOC_SHIFT) & SQUEAK_LOC_MASK;

        // Check if squeak has any useful info
        boolean hasLoc1 = taggedLoc1 != NULL_TAGGED_LOCATION_INT && (taggedLoc1 >> TAG_BITS) < 0xFFC;
        boolean hasLoc2 = taggedLoc2 != NULL_TAGGED_LOCATION_INT && (taggedLoc2 >> TAG_BITS) < 0xFFC;
        boolean hasSymmetry = symmetryBits != 0;

        // Skip if squeak has no useful info
        if (!hasLoc1 && !hasLoc2 && !hasSymmetry) {
            return;
        }

        // Process symmetry info first
        if (hasSymmetry) {
            processSymmetryInfo(symmetryBits);
        }

        // Process locations
        if (hasLoc1) {
            processTaggedLocInt(taggedLoc1);
        }
        if (hasLoc2) {
            processTaggedLocInt(taggedLoc2);
        }
    }

    /**
     * Processes symmetry information from a squeak and updates SymmetryManager.
     * For baby rats, marks flags if we learned new disqualifications that should be
     * relayed.
     *
     * @param symmetryBits 3-bit symmetry info (bits 0-2: R, V, H disqualified)
     */
    private static void processSymmetryInfo(int symmetryBits) throws GameActionException {
        int previousSymmetry = getCurrentSymmetryBits();

        // Apply symmetry disqualifications to SymmetryManager
        // Bit 0 (bit 26 in packed): Rotational disqualified
        if ((symmetryBits & 0x1) != 0) {
            SymmetryManager.discardR();
        }
        // Bit 1 (bit 27 in packed): Vertical disqualified
        if ((symmetryBits & 0x2) != 0) {
            SymmetryManager.discardV();
        }
        // Bit 2 (bit 28 in packed): Horizontal disqualified
        if ((symmetryBits & 0x4) != 0) {
            SymmetryManager.discardH();
        }

        // Check if we learned new disqualifications
        int currentSymmetry = getCurrentSymmetryBits();
        if (currentSymmetry != previousSymmetry && !Robot.rc.getType().isRatKingType()) {
            Debug.addIndicatorString(" NEW SYMM INFO ");

            // We learned new symm, make sure it gets relayed and sent to king
            hasNewSymmetryToRelay = true;
            hasNewSymmetryForKing = true;
        }
    }

    /**
     * Gets the current symmetry disqualification bits from SymmetryManager.
     *
     * @return 3-bit value (bits 0-2: R, V, H disqualified)
     */
    private static int getCurrentSymmetryBits() {
        int discarded = SymmetryManager.getDiscardedSyms();
        int result = 0;
        if ((discarded & SymmetryManager.R) != 0)
            result |= 0x1; // Rotational
        if ((discarded & SymmetryManager.V) != 0)
            result |= 0x2; // Vertical
        if ((discarded & SymmetryManager.H) != 0)
            result |= 0x4; // Horizontal
        return result;
    }

    /**
     * Processes a single tagged location int from a squeak.
     */
    private static void processTaggedLocInt(int taggedLocInt) throws GameActionException {
        // DEBUG: Log the raw tagged location int
        boolean isRatKing = Robot.rc.getType().isRatKingType();
        // if (isRatKing) {
        // Debug.println("RAT KING: Processing squeak location: taggedLocInt=" +
        // taggedLocInt + " TAG_BITS=" + TAG_BITS);
        // }

        int locationInt = taggedLocInt >> TAG_BITS;

        if (locationInt >= 0xFFC) {
            if (isRatKing) {
                Debug.println("RAT KING: Skipping invalid location int: " + locationInt);
                if (Debug.FAIL_FAST)
                    throw new IllegalStateException("RAT KING: Skipping invalid location int: " + locationInt);
            }
            return;
        }

        int x = (locationInt >> 6) & 0x3F;
        int y = locationInt & 0x3F;
        if (x >= 60 || y >= 60) {
            if (isRatKing) {
                Debug.println("RAT KING: Skipping out of bounds location: x=" + x + " y=" + y);
                if (Debug.FAIL_FAST)
                    throw new IllegalStateException("RAT KING: Skipping invalid location int: " + locationInt);
            }
            return;
        }

        MapLocation mapLoc = new MapLocation(x, y);
        // if (isRatKing) {
        // Debug.println("RAT KING: Decoded location from squeak: " + mapLoc + " (from
        // taggedLocInt=" + taggedLocInt + ", locationInt=" + locationInt + ")");
        // }

        if (!MapData.hasCheeseMine(mapLoc)) {
            MapData.addCheeseMineToCache(mapLoc);

            if (SymmetryManager.isSymmetryDetermined() && isSymmetryGloballyKnown()) {
                MapLocation symLoc = SymmetryManager.getSymmetric(mapLoc);
                if (symLoc != null && !MapData.hasCheeseMine(symLoc)) {
                    MapData.addCheeseMineToCache(symLoc);
                }

                if (isCheeseMinesRewritten()) {
                    addToSidedCheeseMines(mapLoc);
                    if (symLoc != null) {
                        addToSidedCheeseMines(symLoc);
                    }
                }
            }
        }

        if (isRatKing) {
            // Debug.println("RAT KING: About to write to shared array: " + mapLoc + "
            // (symmetryKnown=" +
            // (SymmetryManager.isSymmetryDetermined() && isSymmetryGloballyKnown()) +
            // ", rewritten=" + isCheeseMinesRewritten() + ")");

            if (SymmetryManager.isSymmetryDetermined() && isSymmetryGloballyKnown() && !isCheeseMinesRewritten()) {
                MapLocation symLoc = SymmetryManager.getSymmetric(mapLoc);
                if (symLoc != null) {
                    if (!isLocationInSharedArray(mapLoc)) {
                        writeCheeseMineToSharedArray(mapLoc);
                    }
                    if (!isLocationInSharedArray(symLoc)) {
                        writeCheeseMineToSharedArray(symLoc);
                    }
                } else {
                    writeCheeseMineToSharedArray(mapLoc);
                }
            } else {
                writeCheeseMineToSharedArray(mapLoc);
            }
        }
    }

    // endregion

    // region ============= RAT KING LOCATIONS (bits 0-64) =============

    public static void writeTaggedRatKingLoc(int index, MapLocation loc, RatKingLocInfo info)
            throws GameActionException {
        // Runtime check - only rat kings should write rat king locations
        if (!Robot.rc.getType().isRatKingType()) {
            Debug.println("ERROR: Baby rat tried to write rat king location!");
            return;
        }

        if (index < 0 || index >= GameConstants.MAX_NUMBER_OF_RAT_KINGS)
            return;

        int bitOffset = index * RAT_KING_LOCATION_BITS;
        int encodedLoc = Util.locationToInt(loc);
        // For single enum value: 1 = ALIVE_INDICATOR, 0 = null/not set
        int infoValue = (info == RatKingLocInfo.ALIVE_INDICATOR) ? 1 : 0;

        int combined = (encodedLoc << RAT_KING_INFO_BITS) | infoValue;
        writeBits(bitOffset, RAT_KING_LOCATION_BITS, combined);
    }

    public static TaggedRatKingLocation readTaggedRatKingLoc(int index) throws GameActionException {
        if (index < 0 || index >= GameConstants.MAX_NUMBER_OF_RAT_KINGS)
            return null;

        int bitOffset = index * RAT_KING_LOCATION_BITS;
        int combined = readBits(bitOffset, RAT_KING_LOCATION_BITS);

        int infoValue = combined & ((1 << RAT_KING_INFO_BITS) - 1);
        int encodedLoc = combined >> RAT_KING_INFO_BITS;

        MapLocation loc = Util.intToLocation(encodedLoc);
        if (loc == null)
            return null; // Empty slot

        // For single enum value: 1 = ALIVE_INDICATOR, 0 = null/not set
        RatKingLocInfo info = (infoValue == 1) ? RatKingLocInfo.ALIVE_INDICATOR : null;
        return new TaggedRatKingLocation(loc, info);
    }

    /**
     * Writes this rat king's location and flips the alive bit.
     */
    public static int writeRatKingLocAndFlipAlive(int prevAliveBit) throws GameActionException {
        // Runtime check - only rat kings should write rat king locations
        if (!Robot.rc.getType().isRatKingType()) {
            Debug.println("ERROR: Baby rat tried to write rat king location and flip alive bit!");
            return -1;
        }

        MapLocation myLoc = Robot.rc.getLocation();
        int bitOffset = ratKingIndex * RAT_KING_LOCATION_BITS;
        int combined = readBits(bitOffset, RAT_KING_LOCATION_BITS);

        int flippedInfoBit = prevAliveBit;
        // use prevAliveBit to not flip the bit and just write king loc
        if (prevAliveBit == -1) {
            int currentInfoBit = combined & ((1 << RAT_KING_INFO_BITS) - 1);
            flippedInfoBit = currentInfoBit ^ 1;
        }

        // Write location and flipped bit
        int encodedLoc = Util.locationToInt(myLoc);
        int newCombined = (encodedLoc << RAT_KING_INFO_BITS) | flippedInfoBit;
        writeBits(bitOffset, RAT_KING_LOCATION_BITS, newCombined);
        return flippedInfoBit;
    }

    /**
     * Checks if a rat king is alive by comparing bit state across turns.
     * If the bit flipped from last turn, the rat king is alive.
     * If the bit is the same as last turn (and we've seen it before), the rat king
     * is dead.
     */
    public static boolean isRatKingAlive(int index) throws GameActionException {
        if (index < 0 || index >= GameConstants.MAX_NUMBER_OF_RAT_KINGS)
            return false;

        int bitOffset = index * RAT_KING_LOCATION_BITS;
        int combined = readBits(bitOffset, RAT_KING_LOCATION_BITS);
        int currentBit = combined & ((1 << RAT_KING_INFO_BITS) - 1);

        int encodedLoc = combined >> RAT_KING_INFO_BITS;
        if (encodedLoc == Util.NULL_LOCATION_INT || encodedLoc >= 0xFFC) {
            previousAliveBits[index] = -1;
            return false;
        }

        int previousBit = previousAliveBits[index];

        // Debug.println("curr: " + currentBit + ", prev: " + previousBit + " for king
        // index " + index);

        if (previousBit == -1) {
            previousAliveBits[index] = currentBit;
            return true;
        }

        // aliiiiiiiiiiiiiiiiiveeeeeeeeeeeeeeeeeeeeeeeeeeeeee
        if (currentBit != previousBit) {
            previousAliveBits[index] = currentBit;
            return true;
        }

        // DDDDDDDDEEEEEEEEEEEAAAAAAAAAAADDDDDDDDDDDDDDDDDDD
        return false;
    }

    public static void clearRatKingSlot(int index) throws GameActionException {
        writeTaggedRatKingLoc(index, null, null);
    }

    public static MapLocation[] getAllRatKingLocs() throws GameActionException {
        MapLocation[] locs = new MapLocation[GameConstants.MAX_NUMBER_OF_RAT_KINGS];
        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            TaggedRatKingLocation tagged = readTaggedRatKingLoc(i);
            locs[i] = (tagged != null) ? tagged.location() : null;
        }
        return locs;
    }

    public static MapLocation getClosestRatKing(MapLocation from) throws GameActionException {
        MapLocation closest = null;
        int closestDist = Integer.MAX_VALUE;

        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            TaggedRatKingLocation tagged = readTaggedRatKingLoc(i);
            if (tagged == null)
                continue;

            MapLocation loc = tagged.location();
            int dist = from.distanceSquaredTo(loc);
            if (dist < closestDist) {
                closest = loc;
                closestDist = dist;
            }
        }

        return closest;
    }

    public static MapLocation getClosestVisibleRatKing(MapLocation from) throws GameActionException {
        MapLocation closest = null;
        int closestDist = Integer.MAX_VALUE;

        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            TaggedRatKingLocation tagged = readTaggedRatKingLoc(i);
            if (tagged == null)
                continue;

            MapLocation loc = tagged.location();
            int dist = from.distanceSquaredTo(loc);
            if (dist > GameConstants.BUILD_DISTANCE_SQUARED)
                continue;

            if (dist < closestDist) {
                closest = loc;
                closestDist = dist;
            }
        }

        return closest;
    }

    public static int livingRatKingCount() throws GameActionException {
        int kingCount = 0;
        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            if (isRatKingAlive(i)) {
                kingCount++;
            }
        }
        return kingCount;
    }

    // endregion

    // region ========== CHEESE MINE LOCATIONS ==============

    /**
     * Adds a mine location to both buffers (for rat king and general).
     * Rat king buffer only empties when in range, general buffer empties at end of
     * turn.
     */
    public static void addMineToPendingBuffer(MapLocation mineLoc) {
        // Store as tagged location: (location << TAG_BITS) | type
        // Since LocationType is empty, we just shift by TAG_BITS to match the expected
        // format
        int intLoc = Util.locationToInt(mineLoc) << TAG_BITS;

        discoveredPOILocsForKing.add(intLoc);
        discoveredPOILocs.add(intLoc);
    }

    // endregion

    // region ============= TAGGED LOCATIONS (bits 60-639) =============

    /**
     * Reads a tagged location from the specified index.
     *
     * @param index Index in tagged location array
     * @return TaggedLocation containing the location and type, or null if empty
     */
    public static TaggedLocation readTaggedLoc(int index) throws GameActionException {
        if (index < 0 || index >= MAX_TAGGED_LOCATIONS)
            return null;

        int bitOffset = REWRITTEN_FLAG_SECTION_END + (index * TAGGED_LOCATION_BITS);
        int encodedLoc = readBits(bitOffset, TAGGED_LOCATION_BITS);

        MapLocation loc = Util.intToLocation(encodedLoc);
        if (loc == null)
            return null;

        return new TaggedLocation(loc, null);
    }

    /**
     * Reads raw tagged location int from the specified index.
     * Bytecode optimized: returns raw combined int, -1 if null/invalid.
     * Caller must decode inline to avoid object allocation.
     */
    public static int readTaggedLocRaw(int index) throws GameActionException {
        if (index < 0 || index >= MAX_TAGGED_LOCATIONS)
            return -1;

        int bitOffset = REWRITTEN_FLAG_SECTION_END + (index * TAGGED_LOCATION_BITS);
        int encodedLoc = readBits(bitOffset, TAGGED_LOCATION_BITS);

        if (encodedLoc >= 0xFFC)
            return -1;

        return encodedLoc;
    }

    /**
     * Clears a tagged location slot by writing the null location marker.
     *
     * @param index Index to clear
     */
    public static void clearTaggedLoc(int index) throws GameActionException {
        if (index < 0 || index >= MAX_TAGGED_LOCATIONS)
            return;

        int bitOffset = REWRITTEN_FLAG_SECTION_END + (index * TAGGED_LOCATION_BITS);
        writeBits(bitOffset, TAGGED_LOCATION_BITS, Util.NULL_LOCATION_INT);
    }

    /**
     * Chooses which location of a symmetric pair to keep.
     * Prefers location on "our side" of symmetry line, else lower x, tie lower y.
     */
    /**
     * Checks if a location is on "our side" of the symmetry line.
     */
    public static boolean isOnOurSide(MapLocation loc) {
        int sym = SymmetryManager.getSym();
        if (sym == SymmetryManager.H) {
            int midX = Robot.W / 2;
            return loc.x < midX;
        } else if (sym == SymmetryManager.V) {
            int midY = Robot.H / 2;
            return loc.y < midY;
        } else if (sym == SymmetryManager.R) {
            int midX = Robot.W / 2;
            int midY = Robot.H / 2;
            return (loc.x < midX) || (loc.x == midX && loc.y < midY);
        }
        return true;
    }

    /**
     * Checks if a location is exactly on the symmetry line.
     * If true, the location should be added to both friendly and enemy sided sets.
     */
    private static boolean isOnSymmetryLine(MapLocation loc) {
        int sym = SymmetryManager.getSym();
        if (sym == SymmetryManager.H) {
            int midX = Robot.W / 2;
            return loc.x == midX;
        } else if (sym == SymmetryManager.V) {
            int midY = Robot.H / 2;
            return loc.y == midY;
        } else if (sym == SymmetryManager.R) {
            int midX = Robot.W / 2;
            int midY = Robot.H / 2;
            return loc.x == midX && loc.y == midY;
        }
        return false;
    }

    /**
     * Adds a location to the appropriate sided cheese mine set(s).
     * If the location is on the symmetry line, adds to both sets.
     */
    public static void addToSidedCheeseMines(MapLocation loc) {
        if (loc == null)
            return;
        if (isOnSymmetryLine(loc)) {
            // On symmetry line: add to both sets
            MapData.addFriendlySidedCheeseMine(loc);
            MapData.addEnemySidedCheeseMine(loc);
        } else if (isOnOurSide(loc)) {
            MapData.addFriendlySidedCheeseMine(loc);
        } else {
            MapData.addEnemySidedCheeseMine(loc);
        }
    }

    private static MapLocation chooseLocFromPair(MapLocation loc1, MapLocation loc2) {
        if (loc1 == null)
            return loc2;
        if (loc2 == null)
            return loc1;

        int sym = SymmetryManager.getSym();
        if (sym == SymmetryManager.H) {
            int midX = Robot.W / 2;
            boolean loc1OnOurSide = loc1.x < midX;
            boolean loc2OnOurSide = loc2.x < midX;
            if (loc1OnOurSide && !loc2OnOurSide)
                return loc1;
            if (!loc1OnOurSide && loc2OnOurSide)
                return loc2;
        } else if (sym == SymmetryManager.V) {
            int midY = Robot.H / 2;
            boolean loc1OnOurSide = loc1.y < midY;
            boolean loc2OnOurSide = loc2.y < midY;
            if (loc1OnOurSide && !loc2OnOurSide)
                return loc1;
            if (!loc1OnOurSide && loc2OnOurSide)
                return loc2;
        } else if (sym == SymmetryManager.R) {
            int midX = Robot.W / 2;
            int midY = Robot.H / 2;
            boolean loc1OnOurSide = (loc1.x < midX) || (loc1.x == midX && loc1.y < midY);
            boolean loc2OnOurSide = (loc2.x < midX) || (loc2.x == midX && loc2.y < midY);
            if (loc1OnOurSide && !loc2OnOurSide)
                return loc1;
            if (!loc1OnOurSide && loc2OnOurSide)
                return loc2;
        }

        if (loc1.x < loc2.x)
            return loc1;
        if (loc1.x > loc2.x)
            return loc2;
        if (loc1.y < loc2.y)
            return loc1;
        return loc2;
    }

    /**
     * Checks if a location is already in the shared array (using local tracking).
     */
    public static boolean isLocationInSharedArray(MapLocation loc) {
        return locationsInSharedArray.contains(Util.locationToInt(loc));
    }

    /**
     * Checks if we have any cheese mines in the pending buffer that aren't in the
     * shared array.
     * Used by baby rats to decide if they should return to tell the rat king.
     */
    public static boolean hasNewCheeseMinesNotInSharedArray() throws GameActionException {
        if (discoveredPOILocsForKing.size() == 0) {
            return false;
        }

        // Check if any location in the buffer isn't in the shared array
        // We only need to check a few to determine if we should return
        StringBuilder keys = discoveredPOILocsForKing.keys;
        int checkCount = Math.min(keys.length(), 5); // Check up to 5 locations to save bytecode

        for (int i = 0; i < checkCount; i++) {
            int taggedLocInt = keys.charAt(i);
            int locationInt = taggedLocInt >> TAG_BITS;

            if (locationInt >= 0xFFC)
                continue;

            int x = (locationInt >> 6) & 0x3F;
            int y = locationInt & 0x3F;
            if (x >= 60 || y >= 60)
                continue;

            MapLocation loc = new MapLocation(x, y);
            if (!isLocationInSharedArray(loc)) {
                return true; // Found at least one location not in shared array
            }
        }

        return false; // All checked locations are in shared array
    }

    /**
     * Removes locations from discoveredPOILocsForKing that are now in the shared
     * array.
     * Uses local cache (locationsInSharedArray) to avoid expensive shared array
     * reads.
     * Returns the new size of the buffer after cleanup.
     */
    public static int removePOILocsAlreadyInSharedArray() throws GameActionException {
        if (discoveredPOILocsForKing.size() == 0) {
            return 0;
        }

        // Iterate through buffer and remove locations that are in shared array
        // We iterate backwards to avoid index issues when removing
        StringBuilder keys = discoveredPOILocsForKing.keys;

        for (int i = keys.length() - 1; i >= 0; i--) {
            int taggedLocInt = keys.charAt(i);
            int locationInt = taggedLocInt >> TAG_BITS;

            if (locationInt >= 0xFFC) {
                // Invalid location, remove it
                discoveredPOILocsForKing.remove(taggedLocInt);
                continue;
            }

            int x = (locationInt >> 6) & 0x3F;
            int y = locationInt & 0x3F;
            if (x >= 60 || y >= 60) {
                // Out of bounds, remove it
                discoveredPOILocsForKing.remove(taggedLocInt);
                continue;
            }

            MapLocation loc = new MapLocation(x, y);
            if (isLocationInSharedArray(loc)) {
                // Location is now in shared array, remove it from buffer
                discoveredPOILocsForKing.remove(taggedLocInt);
            }
        }

        return discoveredPOILocsForKing.size();
    }

    /**
     * Writes a cheese mine location at the current pointer position.
     * If symmetry is known and rewritten flag is set, writes only one loc of the
     * symmetric pair.
     * Otherwise, writes the loc if not already in array.
     * Updates the pointer to point to the next empty slot.
     */
    public static void writeCheeseMineToSharedArray(MapLocation loc) throws GameActionException {
        if (taggedLocReadingPointer >= MAX_TAGGED_LOCATIONS)
            return;

        boolean rewritten = isCheeseMinesRewritten();

        // AFTER rewrite: if symmetry is known and rewritten, write only one loc of
        // symmetric pair
        if (SymmetryManager.isSymmetryDetermined() && isSymmetryGloballyKnown() && rewritten) {
            MapLocation symLoc = SymmetryManager.getSymmetric(loc);
            if (symLoc != null) {
                MapLocation locToWrite = chooseLocFromPair(loc, symLoc);
                if (isLocationInSharedArray(locToWrite)) {
                    // Debug.println("RAT KING: Skipping write (already in array) AFTER rewrite: " +
                    // locToWrite);
                    return;
                }
                int bitOffset = REWRITTEN_FLAG_SECTION_END + (taggedLocReadingPointer * TAGGED_LOCATION_BITS);
                int encodedLoc = Util.locationToInt(locToWrite);
                writeBits(bitOffset, TAGGED_LOCATION_BITS, encodedLoc);
                locationsInSharedArray.add(encodedLoc);

                // if (isRatKing) {
                // Debug.println("RAT KING: Wrote cheese mine to shared array AFTER rewrite:
                // loc=" + locToWrite +
                // " encoded=" + encodedLoc + " pointer=" + taggedLocReadingPointer +
                // " (from pair: " + loc + ", " + symLoc + ")");
                // }

                addToSidedCheeseMines(locToWrite);
                addToSidedCheeseMines(symLoc);

                taggedLocReadingPointer++;
                return;
            }
        }

        // BEFORE rewrite OR no symmetric pair: write the location normally
        if (isLocationInSharedArray(loc)) {
            // String phase = rewritten ? "AFTER" : "BEFORE";
            // Debug.println("RAT KING: Skipping write (already in array) " + phase + "
            // rewrite: " + loc);
            return;
        }
        int bitOffset = REWRITTEN_FLAG_SECTION_END + (taggedLocReadingPointer * TAGGED_LOCATION_BITS);
        int encodedLoc = Util.locationToInt(loc);
        writeBits(bitOffset, TAGGED_LOCATION_BITS, encodedLoc);
        locationsInSharedArray.add(encodedLoc);

        // if (isRatKing) {
        // String phase = rewritten ? "AFTER" : "BEFORE";
        // Debug.println("RAT KING: Wrote cheese mine to shared array " + phase + "
        // rewrite: loc=" + loc +
        // " encoded=" + encodedLoc + " pointer=" + taggedLocReadingPointer);
        // }

        if (SymmetryManager.isSymmetryDetermined() && isSymmetryGloballyKnown() && rewritten) {
            addToSidedCheeseMines(loc);
        }

        taggedLocReadingPointer++;
    }

    /**
     * Checks if we need to reset read pointer and re-read after rewrite.
     * Should be called at start of turn to detect rewrite completion.
     */
    public static void checkForRewriteAndResetPointer() throws GameActionException {
        if (isCheeseMinesRewritten() && !needsRereadAfterRewrite) {
            needsRereadAfterRewrite = true;
            taggedLocReadingPointer = 0;
            MapData.clearSidedCheeseMines();
        }
    }

    /**
     * Re-reads all cheese mines from shared array starting from beginning.
     * Used after rewrite to repopulate friendly/enemy sided structures.
     * Uses spare bytecode to avoid hitting bytecode limits.
     * <p>
     * Flow: With any spare bytecode at end of turn, read from shared array starting
     * at the start.
     * For each loc, compute symmetric pair too. Add pair of locs into
     * knownCheeseMines and persistentMapData.
     * Add our side loc to friendlySidedCheeseMines, and enemy side loc to
     * enemySidedCheeseMines.
     *
     * @param maxBytecode Maximum bytecode to use this turn
     * @return true if re-reading is complete, false if needs to continue next turn
     */
    public static boolean rereadCheeseMinesAfterRewriteWithSpareBytecode(int maxBytecode) throws GameActionException {
        // Only re-read if rewrite flag is set and we haven't finished yet
        if (!needsRereadAfterRewrite || !isCheeseMinesRewritten()) {
            return true;
        }

        // Only re-read if symmetry is determined and globally known
        if (!SymmetryManager.isSymmetryDetermined() || !isSymmetryGloballyKnown()) {
            return true;
        }

        int startBytecode = Clock.getBytecodeNum();

        // Read from shared array starting at the start (taggedLocReadingPointer was
        // reset to 0)
        while (taggedLocReadingPointer < MAX_TAGGED_LOCATIONS) {
            if (Clock.getBytecodeNum() - startBytecode > maxBytecode - 300) {
                return false;
            }

            int bitOffset = REWRITTEN_FLAG_SECTION_END + (taggedLocReadingPointer * TAGGED_LOCATION_BITS);
            int encodedLoc = readBits(bitOffset, TAGGED_LOCATION_BITS);

            // Hit null/end of valid data
            if (encodedLoc >= 0xFFC)
                break;

            int x = (encodedLoc >> 6) & 0x3F;
            int y = encodedLoc & 0x3F;
            if (x >= 60 || y >= 60)
                break;

            locationsInSharedArray.add(encodedLoc);

            MapLocation mapLoc = new MapLocation(x, y);
            // DEBUG: Verify location from shared array during re-read
            // Debug.println("DEBUG: Re-reading cheese mine from shared array: -> " +
            // mapLoc);
            if (!MapData.hasCheeseMine(mapLoc)) {
                MapData.addCheeseMineToCache(mapLoc);
            }

            // For each loc, compute symmetric pair too
            MapLocation symLoc = SymmetryManager.getSymmetric(mapLoc);
            if (symLoc != null && !MapData.hasCheeseMine(symLoc)) {
                // Debug.println("DEBUG: Adding symmetric cheese mine from re-read: " + symLoc);
                MapData.addCheeseMineToCache(symLoc);
            }

            // Add our side loc to friendlySidedCheeseMines, and enemy side loc to
            // enemySidedCheeseMines
            addToSidedCheeseMines(mapLoc);
            if (symLoc != null) {
                addToSidedCheeseMines(symLoc);
            }

            taggedLocReadingPointer++;
        }

        // Check if we finished reading all locations
        if (taggedLocReadingPointer >= MAX_TAGGED_LOCATIONS) {
            needsRereadAfterRewrite = false;
            return true;
        }

        // Check if we hit the end (null marker)
        int bitOffset = REWRITTEN_FLAG_SECTION_END + (taggedLocReadingPointer * TAGGED_LOCATION_BITS);
        int encodedLoc = readBits(bitOffset, TAGGED_LOCATION_BITS);
        if (encodedLoc >= 0xFFC) {
            needsRereadAfterRewrite = false;
            return true;
        }

        // Still more to read, continue next turn
        return false;
    }

    /**
     * Reads new cheese mine locations from the stack starting at the pointer
     * position.
     * Continues reading and processing until no more locations are found.
     * Updates the pointer as it reads.
     * If symmetry is known and rewritten flag is set, also adds symmetric pairs.
     * Don't read from shared array if we're rewriting it, so save some bytecode.
     */
    public static void readCheeseMinesFromSharedArray() throws GameActionException {
        if (!isTaggedLocsInitialized() || isRewritingSharedArray) {
            return;
        }

        boolean symmetryKnown = SymmetryManager.isSymmetryDetermined() && isSymmetryGloballyKnown();
        boolean rewritten = isCheeseMinesRewritten();

        while (taggedLocReadingPointer < MAX_TAGGED_LOCATIONS) {
            int bitOffset = REWRITTEN_FLAG_SECTION_END + (taggedLocReadingPointer * TAGGED_LOCATION_BITS);
            int encodedLoc = readBits(bitOffset, TAGGED_LOCATION_BITS);

            if (encodedLoc >= 0xFFC)
                break;

            int x = (encodedLoc >> 6) & 0x3F;
            int y = encodedLoc & 0x3F;
            if (x >= 60 || y >= 60)
                break;

            locationsInSharedArray.add(encodedLoc);

            MapLocation mapLoc = new MapLocation(x, y);
            if (!MapData.hasCheeseMine(mapLoc)) {
                MapData.addCheeseMineToCache(mapLoc);
            }

            if (symmetryKnown && rewritten) {
                MapLocation symLoc = SymmetryManager.getSymmetric(mapLoc);
                if (symLoc != null && !MapData.hasCheeseMine(symLoc)) {
                    MapData.addCheeseMineToCache(symLoc);
                }
                // Add to sided cheese mines (handles symmetry line case)
                addToSidedCheeseMines(mapLoc);
                if (symLoc != null) {
                    addToSidedCheeseMines(symLoc);
                }
            }

            taggedLocReadingPointer++;
        }
    }

    // public static MapLocation getFirstLocOfType(LocationType type) throws
    // GameActionException {
    // for (int i = 0; i < MAX_TAGGED_LOCATIONS; i++) {
    // TaggedLocation tagged = readTaggedLoc(i);
    // if (tagged != null) {
    // return tagged.location();
    // }
    // }
    // return null;
    // }
    //
    // public static MapLocation getClosestLocOfType(MapLocation from, LocationType
    // type) throws GameActionException {
    // MapLocation closest = null;
    // int closestDist = Integer.MAX_VALUE;
    //
    // for (int i = 0; i < MAX_TAGGED_LOCATIONS; i++) {
    // TaggedLocation tagged = readTaggedLoc(i);
    // // if (tagged == null || tagged.type() != type) continue;
    // if (tagged == null) continue;
    //
    // int dist = from.distanceSquaredTo(tagged.location());
    // if (dist < closestDist) {
    // closest = tagged.location();
    // closestDist = dist;
    // }
    // }
    //
    // return closest;
    // }
    //
    // public static FastIterableLocSet getAllLocsOfType(LocationType type) throws
    // GameActionException {
    // FastIterableLocSet result = new FastIterableLocSet();
    // for (int i = 0; i < MAX_TAGGED_LOCATIONS; i++) {
    // TaggedLocation tagged = readTaggedLoc(i);
    //
    // // if (tagged != null && tagged.type() == type) {
    // if (tagged != null) {
    // result.add(tagged.location());
    // }
    // }
    // return result;
    // }

    public static int taggedLocationToInt(TaggedLocation loc) {
        // return (Util.locationToInt(loc.location) << TAG_BITS) | loc.type.ordinal();
        return Util.locationToInt(loc.location);
    }

    public static TaggedLocation intToTaggedLocation(int loc) {
        // return new TaggedLocation(Util.intToLocation(loc >>> TAG_BITS),
        // LocationType.values()[loc & ((1 << TAG_BITS) - 1)]);
        return new TaggedLocation(Util.intToLocation(loc), null);
    }

    // endregion

    // region ============= BIT MANIPULATION CORE =============

    /**
     * Writes a value to the bit buffer at the specified bit offset.
     * Handles writing across slot boundaries automatically.
     */
    private static void writeBits(int bitOffset, int numBits, int value) throws GameActionException {
        int bitsRemaining = numBits;
        int currentBitPos = bitOffset;
        int valueShift = numBits; // We write from high bits to low bits

        while (bitsRemaining > 0) {
            int slotIndex = currentBitPos / 10;
            int bitInSlot = currentBitPos % 10;
            int bitsAvailableInSlot = 10 - bitInSlot;
            int bitsToWrite = Math.min(bitsRemaining, bitsAvailableInSlot);

            // Read current slot value
            int slotValue = Robot.rc.readSharedArray(slotIndex);

            // Calculate which bits of the value to write
            valueShift -= bitsToWrite;
            int bitsFromValue = (value >> valueShift) & ((1 << bitsToWrite) - 1);

            // Create mask for the bits we're writing
            int mask = ((1 << bitsToWrite) - 1) << (bitsAvailableInSlot - bitsToWrite);

            // Clear the bits we're about to write, then set them
            slotValue = (slotValue & ~mask) | (bitsFromValue << (bitsAvailableInSlot - bitsToWrite));

            Robot.rc.writeSharedArray(slotIndex, slotValue);

            currentBitPos += bitsToWrite;
            bitsRemaining -= bitsToWrite;
        }
    }

    /**
     * Reads a value from the bit buffer at the specified bit offset.
     * Handles reading across slot boundaries automatically.
     */
    private static int readBits(int bitOffset, int numBits) throws GameActionException {
        int result = 0;
        int bitsRemaining = numBits;
        int currentBitPos = bitOffset;

        while (bitsRemaining > 0) {
            int slotIndex = currentBitPos / 10;
            int bitInSlot = currentBitPos % 10;
            int bitsAvailableInSlot = 10 - bitInSlot;
            int bitsToRead = Math.min(bitsRemaining, bitsAvailableInSlot);

            int slotValue = Robot.rc.readSharedArray(slotIndex);

            // Extract the bits we want
            int shift = bitsAvailableInSlot - bitsToRead;
            int extracted = (slotValue >> shift) & ((1 << bitsToRead) - 1);

            // Add to result (shift left to make room, then OR in the new bits)
            result = (result << bitsToRead) | extracted;

            currentBitPos += bitsToRead;
            bitsRemaining -= bitsToRead;
        }

        return result;
    }

    // endregion

    // region ============= SYMMETRY =============

    /**
     * Checks the shared array to see if the symmetry has been written to it.
     * Symmetry is globally known when exactly 2 bits are set (2 disqualified = 1
     * determined).
     *
     * @return true if symmetry has been determined and written to shared array
     */
    public static boolean isSymmetryGloballyKnown() throws GameActionException {
        int symminfo = readBits(RAT_KING_SECTION_END, SYMMETRY_BITS);
        // Check if exactly 2 bits are set (meaning 2 symmetries disqualified, 1
        // determined)
        return symminfo == 0b011 || symminfo == 0b101 || symminfo == 0b110;
    }

    /**
     * Checks if cheese mines have been rewritten to only include one loc per
     * symmetric pair.
     */
    public static boolean isCheeseMinesRewritten() throws GameActionException {
        if (cachedIsCheeseMinesRewritten != null) {
            return cachedIsCheeseMinesRewritten;
        }
        boolean result = readBits(SYMMETRY_SECTION_END, REWRITTEN_FLAG_BITS) != 0;
        if (result) {
            cachedIsCheeseMinesRewritten = true;
        }
        return result;
    }

    /**
     * Sets the rewritten flag to indicate cheese mines have been rewritten.
     */
    private static void setCheeseMinesRewritten() throws GameActionException {
        writeBits(SYMMETRY_SECTION_END, REWRITTEN_FLAG_BITS, 1);
        cachedIsCheeseMinesRewritten = true;
    }

    /**
     * Checks global shared array for symmetry info and updates SymmetryManager if
     * symmetry is known globally.
     * Should be called each turn before updating SymmetryManager if symmetry isn't
     * already determined.
     */
    public static void syncSymmetryFromGlobalArray() throws GameActionException {
        // Only sync if symmetry isn't already determined locally
        if (SymmetryManager.isSymmetryDetermined()) {
            return;
        }

        if (isSymmetryGloballyKnown()) {
            // Read the symmetry bits from shared array
            int symminfo = readBits(RAT_KING_SECTION_END, SYMMETRY_BITS);

            // Update SymmetryManager with the disqualified symmetries
            // Bit 0 = Rotational disqualified, Bit 1 = Vertical disqualified, Bit 2 =
            // Horizontal disqualified
            if ((symminfo & 0x1) != 0) {
                SymmetryManager.discardR();
            }
            if ((symminfo & 0x2) != 0) {
                SymmetryManager.discardV();
            }
            if ((symminfo & 0x4) != 0) {
                SymmetryManager.discardH();
            }
        }
    }

    /**
     * For rat kings: checks if symmetry is determined locally but not in shared
     * array, and writes it if needed.
     * Should be called after processing squeaks and syncing from global array.
     */
    public static void writeSymmetryToSharedArrayIfKnown() throws GameActionException {
        if (!Robot.rc.getType().isRatKingType()) {
            Debug.println("ERROR: Baby rat tried to write symmetry to shared array!");
            if (Debug.FAIL_FAST)
                throw new IllegalStateException("ERROR: Baby rat tried to write symmetry to shared array!");
            return;
        }

        // Check if symmetry is determined locally
        if (SymmetryManager.isSymmetryDetermined()) {
            // Check if it's already in shared array
            if (!isSymmetryGloballyKnown()) {
                // Write it to shared array!!!!!!!!
                int discardedSyms = SymmetryManager.getDiscardedSyms();
                writeSymmToSharedArray(discardedSyms);
            }
        }
    }

    /**
     * Writes the symmetry disqualifications into the shared array (once determined
     * by rat king).
     * Writes which symmetries are disqualified (3 bits: R, V, H).
     *
     * @param discardedSyms Bitmask of discarded symmetries (uses SymmetryManager
     *                      constants: R, V, H)
     */
    public static void writeSymmToSharedArray(int discardedSyms) throws GameActionException {
        if (!Robot.rc.getType().isRatKingType()) {
            Debug.println("ERROR: Baby rat tried to write symmetry to shared array!");
            if (Debug.FAIL_FAST)
                throw new IllegalStateException("ERROR: Baby rat tried to write symmetry to shared array!");
            return;
        }

        // Convert SymmetryManager format (R=0b100, V=0b010, H=0b001) to 3-bit format
        // (bits 0-2: R, V, H)
        int symmetryBits = 0;
        if ((discardedSyms & SymmetryManager.R) != 0)
            symmetryBits |= 0b001; // Rotational
        if ((discardedSyms & SymmetryManager.V) != 0)
            symmetryBits |= 0b010; // Vertical
        if ((discardedSyms & SymmetryManager.H) != 0)
            symmetryBits |= 0b100; // Horizontal

        writeBits(RAT_KING_SECTION_END, SYMMETRY_BITS, symmetryBits);

        Debug.println("RAT KING WROTE SYMMETRY TO SHARED ARRAY: " + SymmetryManager.getSymString());
    }

    /**
     * Rewrites shared array to only include one loc per symmetric pair using
     * two-pointer in-place approach.
     * Only called by first rat king (ratKingIndex == 0) when symmetry is
     * determined.
     * Uses spare bytecode to gradually process all locations. Allows concurrent
     * reads/writes from other rats.
     * <p>
     * Algorithm:
     * - Go into rewriting shared array mode (turns off reading from it to save some
     * bytecode)
     * - Set the read pointer to the start of the cheese mines in shared array
     * - With any remaining bytecode at end of turn: replace all locs in shared
     * array with only
     * the 1 loc of each symmetric pair (prefer "our side" of symmetry line, else
     * lower x, tie lower y)
     *
     * @param maxBytecode Maximum bytecode to use this turn
     */
    public static void rewriteCheeseMinesWithSpareBytecode(int maxBytecode) throws GameActionException {
        // Only first rat king (index 0) can rewrite
        if (!Robot.rc.getType().isRatKingType() || ratKingIndex != 0) {
            return;
        }

        // Already rewritten, nothing to do
        if (isCheeseMinesRewritten()) {
            return;
        }

        // Only rewrite if symmetry is determined and globally known
        if (!SymmetryManager.isSymmetryDetermined() || !isSymmetryGloballyKnown()) {
            return;
        }

        // Initialize rewriting mode on first call
        // Go into rewriting shared array mode
        if (!isRewritingSharedArray) {
            isRewritingSharedArray = true;
            // Set the read pointer to the start of the cheese mines in shared array
            rewritingReadPointer = 0; // Start reading from beginning
            rewritingWritePointer = 0; // Start writing at beginning (YEAH, I LEETCODE.)
            locationsInSharedArray.clear(); // Rebuild tracking set as we process
        }

        int startBytecode = Clock.getBytecodeNum();
        FastIntSet seenPairs = new FastIntSet(); // Track which symmetric pairs we've already done in rewriting process
        boolean hitEnd = false;

        while (rewritingReadPointer < MAX_TAGGED_LOCATIONS) {
            if (Clock.getBytecodeNum() - startBytecode > maxBytecode - 300) {
                return;
            }

            int readBitOffset = REWRITTEN_FLAG_SECTION_END + (rewritingReadPointer * TAGGED_LOCATION_BITS);
            int encodedLoc = readBits(readBitOffset, TAGGED_LOCATION_BITS);

            // Hit null/end of valid data
            if (encodedLoc >= 0xFFC) {
                hitEnd = true;
                break;
            }

            int x = (encodedLoc >> 6) & 0x3F;
            int y = encodedLoc & 0x3F;
            if (x >= 60 || y >= 60) {
                rewritingReadPointer++;
                continue;
            }

            MapLocation loc = new MapLocation(x, y);
            MapLocation symLoc = SymmetryManager.getSymmetric(loc);

            // Compute the symmetry counterpart for this cheese mine
            if (symLoc != null) {
                // Check if in knownCheeseMines, if not, add into knownCheeseMines and
                // persistentMapData
                if (!MapData.hasCheeseMine(loc))
                    MapData.addCheeseMineToCache(loc);
                if (!MapData.hasCheeseMine(symLoc))
                    MapData.addCheeseMineToCache(symLoc);

                // Create canonical pair key to detect duplicates (min of both loc ints)
                int loc1Int = Util.locationToInt(loc);
                int loc2Int = Util.locationToInt(symLoc);
                int pairKey = Math.min(loc1Int, loc2Int);

                // If we've already seen this pair, we've already added the correct loc from
                // it's symm pair into the array. C
                // clear this spot, and move read pointer along
                if (seenPairs.contains(pairKey)) {
                    clearTaggedLoc(rewritingReadPointer);
                    rewritingReadPointer++;
                    continue;
                }

                // Mark this pair as seen, so not processed again in above block
                seenPairs.add(pairKey);

                // Choose which loc to keep: prefer "our side" of symmetry line, else lower x,
                // tie lower y
                MapLocation locToKeep = chooseLocFromPair(loc, symLoc);
                int locToKeepInt = Util.locationToInt(locToKeep);

                if (loc.equals(locToKeep)) {
                    // Case 1: Current loc is the one we want to keep
                    // If readPointer != writePointer, we need to move it (in-place compaction)
                    if (rewritingReadPointer != rewritingWritePointer) {
                        // Write kept loc to writePointer position
                        int writeBitOffset = REWRITTEN_FLAG_SECTION_END
                                + (rewritingWritePointer * TAGGED_LOCATION_BITS);
                        writeBits(writeBitOffset, TAGGED_LOCATION_BITS, locToKeepInt);
                        locationsInSharedArray.add(locToKeepInt);
                        // If we've already written past this read position, clear the old slot
                        if (rewritingReadPointer < rewritingWritePointer) {
                            clearTaggedLoc(rewritingReadPointer);
                        }
                    } else {
                        // Already in the right place, just track it
                        locationsInSharedArray.add(locToKeepInt);
                    }
                    rewritingWritePointer++;
                } else {
                    // Case 2: Current loc is NOT the one to keep (it's the second of the pair)
                    // Clear it from readPointer, write the "keep" loc to writePointer
                    clearTaggedLoc(rewritingReadPointer);
                    int writeBitOffset = REWRITTEN_FLAG_SECTION_END + (rewritingWritePointer * TAGGED_LOCATION_BITS);
                    writeBits(writeBitOffset, TAGGED_LOCATION_BITS, locToKeepInt);
                    locationsInSharedArray.add(locToKeepInt);
                    rewritingWritePointer++;
                }
            } else {
                // No symmetric counterpart (location is on symmetry line or no symmetry
                // applies)
                // Keep it as-is
                if (!MapData.hasCheeseMine(loc)) {
                    MapData.addCheeseMineToCache(loc);
                }
                // In-place compaction: move to writePointer if needed
                if (rewritingReadPointer != rewritingWritePointer) {
                    int writeBitOffset = REWRITTEN_FLAG_SECTION_END + (rewritingWritePointer * TAGGED_LOCATION_BITS);
                    writeBits(writeBitOffset, TAGGED_LOCATION_BITS, encodedLoc);
                    locationsInSharedArray.add(encodedLoc);
                    if (rewritingReadPointer < rewritingWritePointer) {
                        clearTaggedLoc(rewritingReadPointer);
                    }
                } else {
                    locationsInSharedArray.add(encodedLoc);
                }
                rewritingWritePointer++;
            }

            rewritingReadPointer++;
        }

        // Rewriting complete: we've processed all locations (hit null or reached max)
        if (hitEnd || rewritingReadPointer >= MAX_TAGGED_LOCATIONS) {
            // Update global read pointer to new compacted end
            taggedLocReadingPointer = rewritingWritePointer;
            isRewritingSharedArray = false; // Exit rewriting mode
            setCheeseMinesRewritten(); // Set flag so others know array is rewritten
            shouldPrintRewrittenCheeseMines = true; // Print debug info on next turn
        }

        // Not done yet, continue next turn
    }

    /**
     * Prints all cheese mine locations and their symmetric counterparts after
     * rewriting.
     * Uses locationsInSharedArray instead of reading from shared array.
     */
    public static void printRewrittenCheeseMinesIfNeeded() throws GameActionException {
        if (!shouldPrintRewrittenCheeseMines || !Robot.rc.getType().isRatKingType() || ratKingIndex != 0) {
            return;
        }

        shouldPrintRewrittenCheeseMines = false;
        Debug.println("=== REWRITTEN CHEESE MINES ===");

        StringBuilder keys = locationsInSharedArray.keys;
        for (int i = 0; i < keys.length(); i++) {
            int encodedLoc = keys.charAt(i);
            MapLocation loc = Util.intToLocation(encodedLoc);
            if (loc == null)
                continue;

            MapLocation symLoc = SymmetryManager.getSymmetric(loc);
            if (symLoc != null) {
                Debug.println("Loc: " + loc + " | Sym: " + symLoc);
            } else {
                Debug.println("Loc: " + loc + " | Sym: (none)");
            }
        }

        Debug.println("=== END REWRITTEN CHEESE MINES ===");
    }

    // endregion

    // ============= HELPER CLASSES =============

    /**
     * Container for a location with its type tag.
     */
    public record TaggedLocation(MapLocation location, LocationType type) {
    }

    /**
     * Container for a rat king location with its info.
     */
    public record TaggedRatKingLocation(MapLocation location, RatKingLocInfo info) {
    }

    // ============= DEBUG/INFO METHODS =============

    /**
     * Gets the maximum number of tagged locations that can be stored.
     */
    public static int getMaxTaggedLocations() {
        return MAX_TAGGED_LOCATIONS;
    }
}
