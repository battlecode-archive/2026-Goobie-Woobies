package v09_NoShotMarcusBeatsUs.UnitModules;

import battlecode.common.*;
import v09_NoShotMarcusBeatsUs.Debug;
import v09_NoShotMarcusBeatsUs.Fast.FastIntSet;
import v09_NoShotMarcusBeatsUs.Fast.FastIterableLocSet;
import v09_NoShotMarcusBeatsUs.Robot;

/**
 * Bit-stream based communication system.
 * <p>
 * Treats the 64-slot shared array (each slot 10 bits) as a contiguous 640-bit buffer.
 * This allows efficient packing of data that doesn't align to 10-bit boundaries.
 * <p>
 * Memory Layout:
 * [0-64]   : 5 Rat King locations (12 bits location + RAT_KING_INFO_BITS info each = 65 bits)
 * [65-67]  : Symmetry (3 bits) (one bit per symmetry type disqualified)
 * [68-639] : Tagged locations (12 bits location + TAG_BITS bits type each)
 * <p>
 */
public class Comms {
    // total bits (640)
    private static final int TOTAL_BITS = 10 * GameConstants.SHARED_ARRAY_SIZE;

    // bits for a maploc (6 for each coord)
    private static final int LOCATION_BITS = 12;
    // symmetry bits
    // 3 bits: one for each symmetry type (rotational, vertical, horizontal) being disqualified
    private static final int SYMMETRY_BITS = 3;

    // types of info stored with rat king locations. Num entries determines how many bits used
    public enum RatKingLocInfo {
        ALIVE_INDICATOR
    }

    // bits needed for rat king location info
    private static final int RAT_KING_INFO_BITS = Util.bitsNeeded(RatKingLocInfo.values().length);
    // bits per rat king location (location + info)
    private static final int RAT_KING_LOCATION_BITS = LOCATION_BITS + RAT_KING_INFO_BITS;
    // bit offset where rat king section ends (5 rat kings * 13 bits + 3 reserved = 68)
    private static final int RAT_KING_SECTION_END =
        GameConstants.MAX_NUMBER_OF_RAT_KINGS * RAT_KING_LOCATION_BITS;
    private static final int SYMMETRY_SECTION_END = RAT_KING_SECTION_END + SYMMETRY_BITS;

    // types of locs that are stored as tagged locations. Num entries here determines how many bits used for tag
    // (2 entries == 1 bit, 3-4 entries == 2 bits, etc.)
    public enum LocationType {
        WALL,
        CHEESE_MINE
    }

    // how many things we have for tag_bits, is how many location types there are (2 things == 1 bit needed, 3 things
    // == 2 bits needed, etc.)
    private static final int TAG_BITS = Util.bitsNeeded(LocationType.values().length);
    // how many bits a tagged location will take up
    private static final int TAGGED_LOCATION_BITS = LOCATION_BITS + TAG_BITS;
    // how many tagged locs we can store!!!
    private static final int MAX_TAGGED_LOCATIONS = (TOTAL_BITS - SYMMETRY_SECTION_END) / TAGGED_LOCATION_BITS;

    // Null tagged location value: (NULL_LOCATION_INT << TAG_BITS) | 0
    private static final int NULL_TAGGED_LOCATION_INT = (Util.NULL_LOCATION_INT << TAG_BITS);

    // Range within which baby rats can squeak buffered locations to rat kings
    public static final int SQUEAK_TO_KING_RANGE_SQ = UnitType.RAT_KING.visionConeRadiusSquared;

    // rat kings index in array, 0-4 (for rat kings only)
    public static int ratKingIndex = 0;
    public static FastIntSet reportedMineLocs = new FastIntSet();

    // Buffer for discovered POI locations (cheese mines, etc.) to send to rat king
    // Only emptied when in range of a rat king
    private static final FastIntSet discoveredPOILocsForKing = new FastIntSet();

    // Buffer for discovered POI locations (cheese mines, etc.) to squeak generally
    // Emptied at end of turn when not in range of rat king
    private static final FastIntSet discoveredPOILocs = new FastIntSet();

    // Boolean flags for symmetry info
    // Set to true when we learn new symmetry disqualification
    private static boolean hasNewSymmetryToRelay = false; // Squeaked ASAP when not in range of king
    private static boolean hasNewSymmetryForKing = false;  // Only squeaked when in range of king

    // Track last symmetry info we squeaked (3 bits: R, V, H)
    // Used to detect if we learned new disqualifications
    private static int lastSqueakedSymmetry = 0;

    // Track progress of initializing tagged location slots to null (first rat king only)
    // -1 means initialization complete, >= 0 means next slot to clear
    private static int taggedLocInitProgress = 0;
    private static boolean isFirstRatKing = false;

    // Track squeaks we've processed to avoid duplicates
    private static final FastIntSet processedSqueaks = new FastIntSet();

    // Track previous alive bit states for each rat king to detect if they flipped
    // -1 = never seen, 0 = bit was 0 last turn, 1 = bit was 1 last turn
    private static final int[] previousAliveBits = new int[]{-1, -1, -1, -1, -1};

    public static void init() throws GameActionException {
        if (Robot.rc.getType().isRatKingType()) {
            assignRatKingIndex();
        }
    }

    private static void assignRatKingIndex() throws GameActionException {
        int currentRound = Robot.rc.getRoundNum();

        // on round 1, all slots are uninitialized, so choose first index and set others to null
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

    //region ============== SQUEAK HANDLING ==============

    /**
     * Centralized squeak method. This is the ONLY place that should call Robot.rc.squeak().
     * All squeaking logic should go through this method.
     *
     * @param data The data to squeak (typically a packed int)
     * @return true if the squeak was successful, false otherwise
     */
    public static boolean trySqueak(int data) throws GameActionException {
        return Robot.rc.squeak(data);
    }

    /**
     * Packs two tagged location ints and symmetry info into one 32-bit int for squeaking.
     * Layout: [bits 0-12: first loc] [bits 13-25: second loc] [bits 26-28: symmetry] [bits 29-31: unused]
     *
     * @param loc1         First tagged location int
     * @param loc2         Second tagged location int
     * @param symmetryBits 3-bit symmetry info (bits 0-2: R, V, H disqualified)
     * @return Packed 32-bit int ready to squeak
     */
    private static int packDualTaggedLocationsWithSymmetry(int loc1, int loc2, int symmetryBits) {
        int packed = (loc1 & 0x1FFF) | ((loc2 & 0x1FFF) << 13);
        packed |= (symmetryBits & 0x7) << 26;
        return packed;
    }

    /**
     * Extracts symmetry bits from a packed squeak.
     *
     * @param packedSqueak The packed 32-bit squeak
     * @return 3-bit symmetry info (bits 0-2: R, V, H disqualified)
     */
    private static int extractSymmetryBits(int packedSqueak) {
        return (packedSqueak >> 26) & 0x7;
    }

    /**
     * Adds a discovered POI location to the general buffer (for squeaking to all).
     * This buffer is emptied at end of turn when not in range of rat king.
     */
    public static void addDiscoveredPOILoc(int taggedLocInt) {
        discoveredPOILocs.add(taggedLocInt);
    }

    /**
     * Gets up to 2 items from a FastIntSet and removes them.
     * FastIntSet stores items as characters in a StringBuilder, so we read from keys directly.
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

        return new int[]{loc1, loc2};
    }

    /**
     * Checks if we are in range of any rat king.
     */
    private static boolean isRatKingInRange() throws GameActionException {
        MapLocation myLoc = Robot.rc.getLocation();
        int myX = myLoc.x, myY = myLoc.y;

        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            int bitOffset = i * RAT_KING_LOCATION_BITS;
            int combined = readBits(bitOffset, RAT_KING_LOCATION_BITS);
            int encodedLoc = combined >> RAT_KING_INFO_BITS;

            int kx = (encodedLoc >> 6) & 0x3F;
            int ky = encodedLoc & 0x3F;
            if (kx >= 60 || ky >= 60) continue;

            int dx = kx - myX, dy = ky - myY;
            if (dx * dx + dy * dy <= SQUEAK_TO_KING_RANGE_SQ) {
                return true;
            }
        }
        return false;
    }

    /**
     * Gets the symmetry bits to include in a squeak.
     * Returns 0 if global symmetry is known, otherwise returns current local disqualifications.
     */
    private static int getSymmetryBitsForSqueak() throws GameActionException {
        if (isSymmetryGloballyKnown()) {
            return 0; // Don't squeak symmetry if it's already globally known
        }
        return getCurrentSymmetryBits();
    }

    /**
     * Called at end of turn by baby rats to squeak buffered information.
     * Determines what to squeak based on the situation, then makes a single squeak attempt.
     *
     * @return true if a squeak was made
     */
    public static boolean squeakBufferedInfoAtEndOfTurn() throws GameActionException {
        boolean kingInRange = isRatKingInRange();
        int symmetryBits = getSymmetryBitsForSqueak();
        boolean hasSymmetryInfo = symmetryBits != 0;

        // Determine what locations to squeak
        int loc1 = NULL_TAGGED_LOCATION_INT;
        int loc2 = NULL_TAGGED_LOCATION_INT;
        boolean shouldSqueak = false;
        boolean shouldUpdateSymmetry = false;
        boolean shouldClearRelaySymmFlag = false;
        boolean shouldClearKingSymmFlag = false;

        if (kingInRange) {
            // In range of rat king: use king buffer
            // If buffer has stuff, squeak that
            if (discoveredPOILocsForKing.size() > 0) {
                int[] locs = getAndRemoveUpTo2(discoveredPOILocsForKing);
                if (locs != null) {
                    loc1 = locs[0];
                    loc2 = locs[1];
                    shouldSqueak = true;
                    shouldUpdateSymmetry = hasSymmetryInfo;
                    shouldClearKingSymmFlag = true;
                }
            }
            // If have new symm info for king, ensure we squeak it (with null locs if no buffer items)
            if (hasSymmetryInfo && hasNewSymmetryForKing) {
                shouldSqueak = true;
                shouldUpdateSymmetry = true;
                shouldClearKingSymmFlag = true;
            }
        } else {
            // NOT in range of rat king: use normal buffer
            // If buffer has stuff, squeak that
            if (discoveredPOILocs.size() > 0) {
                int[] locs = getAndRemoveUpTo2(discoveredPOILocs);
                if (locs != null) {
                    loc1 = locs[0];
                    loc2 = locs[1];
                    shouldSqueak = true;
                    shouldUpdateSymmetry = hasSymmetryInfo;
                    shouldClearRelaySymmFlag = true;
                }
            }
            // If have new symm info to relay, ensure we squeak it (with null locs if no buffer items)
            if (hasSymmetryInfo && hasNewSymmetryToRelay) {
                shouldSqueak = true;
                shouldUpdateSymmetry = true;
                shouldClearRelaySymmFlag = true;
            }
        }

        // No new locs to squeak, and no new symm info to squeak
        if (!shouldSqueak) {
            return false;
        }

        int packed = packDualTaggedLocationsWithSymmetry(loc1, loc2, symmetryBits);
        if (trySqueak(packed)) {
            // Update state after successful squeak
            if (shouldUpdateSymmetry) {
                lastSqueakedSymmetry = symmetryBits;
            }
            if (shouldClearRelaySymmFlag) {
                hasNewSymmetryToRelay = false;
            }
            if (shouldClearKingSymmFlag) {
                hasNewSymmetryForKing = false;
            }
            return true;
        } else {
            // Put back locations if squeak failed
            if (kingInRange) {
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
            return false;
        }
    }

    /**
     * Processes all squeaks. Used by both baby rats and rat kings.
     * Checks each squeak against processedSqueaks set to avoid duplicates.
     * Processes symmetry info first, then tagged locations.
     */
    public static void processAllSqueaks() throws GameActionException {
        Message[] squeaks = Robot.rc.readSqueaks(-1);
        for (int i = squeaks.length; --i >= 0; ) {
            // We can read our own squeaks...
            if (squeaks[i].getSenderID() == Robot.ID) {
                continue;
            }

            int content = squeaks[i].getBytes();
            // Check if we've already processed this squeak
            if (!processedSqueaks.contains(content)) {
                processedSqueaks.add(content);
                processDualLocationSqueak(content);
            }
        }
    }

    /**
     * Processes a dual-location squeak. Checks symmetry bits first, then processes locations.
     * A squeak is processed if it has either tagged locations OR symmetry info.
     * Only skipped if both are null/empty.
     *
     * @param packedSqueak The packed 32-bit squeak containing up to 2 locations and symmetry info
     */
    public static void processDualLocationSqueak(int packedSqueak) throws GameActionException {
        // Extract symmetry bits first (bits 26-28)
        int symmetryBits = extractSymmetryBits(packedSqueak);

        // Extract location bits
        int taggedLoc1 = packedSqueak & 0x1FFF;
        int taggedLoc2 = (packedSqueak >> 13) & 0x1FFF;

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
     * For baby rats, marks flags if we learned new disqualifications that should be relayed.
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
        if ((discarded & SymmetryManager.R) != 0) result |= 0x1; // Rotational
        if ((discarded & SymmetryManager.V) != 0) result |= 0x2; // Vertical
        if ((discarded & SymmetryManager.H) != 0) result |= 0x4; // Horizontal
        return result;
    }

    /**
     * Processes a single tagged location int from a squeak.
     */
    private static void processTaggedLocInt(int taggedLocInt) throws GameActionException {
        int locationInt = taggedLocInt >> TAG_BITS;

        if (locationInt >= 0xFFC) return;

        int x = (locationInt >> 6) & 0x3F;
        int y = locationInt & 0x3F;
        if (x >= 60 || y >= 60) return;

        int typeOrdinal = taggedLocInt & ((1 << TAG_BITS) - 1);

        if (typeOrdinal == LocationType.CHEESE_MINE.ordinal()) {
            MapLocation mapLoc = new MapLocation(x, y);

            Debug.println("Squeak told me bout this chese mine: " + mapLoc);

//            if (!MapData.hasCheeseMine(mapLoc)) {
//                MapData.addCheeseMine(mapLoc);
//                addTaggedLoc(mapLoc, LocationType.CHEESE_MINE);
//            }
            MapData.addCheeseMine(mapLoc);
            if (Robot.rc.getType().isRatKingType())
                addTaggedLocToSharedArray(mapLoc, LocationType.CHEESE_MINE);
        }
    }

    //endregion

    //region ============= RAT KING LOCATIONS (bits 0-64) =============

    public static void writeTaggedRatKingLoc(int index, MapLocation loc, RatKingLocInfo info) throws GameActionException {
        // Runtime check - only rat kings should write rat king locations
        if (!Robot.rc.getType().isRatKingType()) {
            Debug.println("ERROR: Baby rat tried to write rat king location!");
            return;
        }

        if (index < 0 || index >= GameConstants.MAX_NUMBER_OF_RAT_KINGS) return;

        int bitOffset = index * RAT_KING_LOCATION_BITS;
        int encodedLoc = Util.locationToInt(loc);
        // For single enum value: 1 = ALIVE_INDICATOR, 0 = null/not set
        int infoValue = (info == RatKingLocInfo.ALIVE_INDICATOR) ? 1 : 0;

        int combined = (encodedLoc << RAT_KING_INFO_BITS) | infoValue;
        writeBits(bitOffset, RAT_KING_LOCATION_BITS, combined);
    }

    public static TaggedRatKingLocation readTaggedRatKingLoc(int index) throws GameActionException {
        if (index < 0 || index >= GameConstants.MAX_NUMBER_OF_RAT_KINGS) return null;

        int bitOffset = index * RAT_KING_LOCATION_BITS;
        int combined = readBits(bitOffset, RAT_KING_LOCATION_BITS);

        int infoValue = combined & ((1 << RAT_KING_INFO_BITS) - 1);
        int encodedLoc = combined >> RAT_KING_INFO_BITS;

        MapLocation loc = Util.intToLocation(encodedLoc);
        if (loc == null) return null; // Empty slot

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
     * If the bit is the same as last turn (and we've seen it before), the rat king is dead.
     */
    public static boolean isRatKingAlive(int index) throws GameActionException {
        if (index < 0 || index >= GameConstants.MAX_NUMBER_OF_RAT_KINGS) return false;

        int bitOffset = index * RAT_KING_LOCATION_BITS;
        int combined = readBits(bitOffset, RAT_KING_LOCATION_BITS);
        int currentBit = combined & ((1 << RAT_KING_INFO_BITS) - 1);

        int encodedLoc = combined >> RAT_KING_INFO_BITS;
        if (encodedLoc == Util.NULL_LOCATION_INT || encodedLoc >= 0xFFC) {
            previousAliveBits[index] = -1;
            return false;
        }

        int previousBit = previousAliveBits[index];

//        Debug.println("curr: " + currentBit + ", prev: " + previousBit + " for king index " + index);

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
            if (tagged == null) continue;

            MapLocation loc = tagged.location();
            int dist = from.distanceSquaredTo(loc);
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
        System.out.println("num rat kings: " + kingCount);
        return kingCount;
    }

    //endregion

    //region ========== CHEESE MINE LOCATIONS ==============

    /**
     * Adds a mine location to both buffers (for rat king and general).
     * Rat king buffer only empties when in range, general buffer empties at end of turn.
     */
    public static void addMineToPendingBuffer(MapLocation mineLoc) {
        int intLoc = (Util.locationToInt(mineLoc) << TAG_BITS) | LocationType.CHEESE_MINE.ordinal();

        // Add to rat king buffer (FastIntSet handles duplicates automatically)
        discoveredPOILocsForKing.add(intLoc);

        // Also add to general buffer if not already reported
        if (!reportedMineLocs.contains(intLoc)) {
            addDiscoveredPOILoc(intLoc);
            reportedMineLocs.add(intLoc);
        }
    }

    //endregion

    //region ============= TAGGED LOCATIONS (bits 60-639) =============

    /**
     * Writes a tagged location to the specified index in the tagged section.
     *
     * @param index Index in tagged location array (0 to MAX_TAGGED_LOCATIONS-1)
     * @param loc   Location to write
     * @param type  Type tag for this location
     */
    public static void writeTaggedLoc(int index, MapLocation loc, LocationType type) throws GameActionException {
        if (index < 0 || index >= MAX_TAGGED_LOCATIONS) return;

        int bitOffset = RAT_KING_SECTION_END + (index * TAGGED_LOCATION_BITS);
        int encodedLoc = Util.locationToInt(loc);
        int typeOrdinal = type.ordinal();

        // Combine location and type: [location bits][type bits]
        int combined = (encodedLoc << TAG_BITS) | typeOrdinal;
        writeBits(bitOffset, TAGGED_LOCATION_BITS, combined);
    }

    /**
     * Reads a tagged location from the specified index.
     *
     * @param index Index in tagged location array
     * @return TaggedLocation containing the location and type, or null if empty
     */
    public static TaggedLocation readTaggedLoc(int index) throws GameActionException {
        if (index < 0 || index >= MAX_TAGGED_LOCATIONS) return null;

        int bitOffset = RAT_KING_SECTION_END + (index * TAGGED_LOCATION_BITS);
        int combined = readBits(bitOffset, TAGGED_LOCATION_BITS);

        int typeOrdinal = combined & ((1 << TAG_BITS) - 1);
        int encodedLoc = combined >> TAG_BITS;

        MapLocation loc = Util.intToLocation(encodedLoc);
        if (loc == null) return null; // Slot is empty (location part is null marker)

        LocationType type = LocationType.values()[typeOrdinal];
        return new TaggedLocation(loc, type);
    }

    /**
     * Reads raw tagged location int from the specified index.
     * Bytecode optimized: returns raw combined int, -1 if null/invalid.
     * Caller must decode inline to avoid object allocation.
     */
    public static int readTaggedLocRaw(int index) throws GameActionException {
        if (index < 0 || index >= MAX_TAGGED_LOCATIONS) return -1;

        int bitOffset = RAT_KING_SECTION_END + (index * TAGGED_LOCATION_BITS);
        int combined = readBits(bitOffset, TAGGED_LOCATION_BITS);

        // Check if location part is null marker
        int encodedLoc = combined >> TAG_BITS;
        if (encodedLoc >= 0xFFC) return -1; // 4092+ are invalid (includes NULL_LOCATION_INT = 4095)

        return combined;
    }

    /**
     * Clears a tagged location slot by writing the null location marker.
     *
     * @param index Index to clear
     */
    public static void clearTaggedLoc(int index) throws GameActionException {
        if (index < 0 || index >= MAX_TAGGED_LOCATIONS) return;

        int bitOffset = RAT_KING_SECTION_END + (index * TAGGED_LOCATION_BITS);
        // Write null location (4095) shifted, type bits don't matter
        writeBits(bitOffset, TAGGED_LOCATION_BITS, Util.NULL_LOCATION_INT << TAG_BITS);
    }

    /**
     * Finds an empty slot in the tagged location section.
     *
     * @return Index of empty slot, or -1 if full
     */
    public static int findEmptyTaggedSlot() throws GameActionException {
        for (int i = 0; i < MAX_TAGGED_LOCATIONS; i++) {
            if (readTaggedLoc(i) == null) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Add a tagged loc into the shared array
     *
     */
    public static void addTaggedLocToSharedArray(MapLocation loc, LocationType type) throws GameActionException {
        int slot = findEmptyTaggedSlot();
        if (slot != -1) {
            writeTaggedLoc(slot, loc, type);
        }
    }

    public static MapLocation getFirstLocOfType(LocationType type) throws GameActionException {
        for (int i = 0; i < MAX_TAGGED_LOCATIONS; i++) {
            TaggedLocation tagged = readTaggedLoc(i);
            if (tagged != null && tagged.type() == type) {
                return tagged.location();
            }
        }
        return null;
    }

    public static MapLocation getClosestLocOfType(MapLocation from, LocationType type) throws GameActionException {
        MapLocation closest = null;
        int closestDist = Integer.MAX_VALUE;

        for (int i = 0; i < MAX_TAGGED_LOCATIONS; i++) {
            TaggedLocation tagged = readTaggedLoc(i);
            if (tagged == null || tagged.type() != type) continue;

            int dist = from.distanceSquaredTo(tagged.location());
            if (dist < closestDist) {
                closest = tagged.location();
                closestDist = dist;
            }
        }

        return closest;
    }

    public static FastIterableLocSet getAllLocsOfType(LocationType type) throws GameActionException {
        FastIterableLocSet result = new FastIterableLocSet();
        for (int i = 0; i < MAX_TAGGED_LOCATIONS; i++) {
            TaggedLocation tagged = readTaggedLoc(i);
            if (tagged != null && tagged.type() == type) {
                result.add(tagged.location());
            }
        }
        return result;
    }

    public static int taggedLocationToInt(TaggedLocation loc) {
        return (Util.locationToInt(loc.location) << TAG_BITS) | loc.type.ordinal();
    }

    public static TaggedLocation intToTaggedLocation(int loc) {
        return new TaggedLocation(Util.intToLocation(loc >>> TAG_BITS),
            LocationType.values()[loc & ((1 << TAG_BITS) - 1)]);
    }

    //endregion

    //region ============= BIT MANIPULATION CORE =============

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

    //endregion

    //region ============= SYMMETRY =============

    /**
     * Checks the shared array to see if the symmetry has been written to it.
     * Symmetry is globally known when exactly 2 bits are set (2 disqualified = 1 determined).
     *
     * @return true if symmetry has been determined and written to shared array
     */
    public static boolean isSymmetryGloballyKnown() throws GameActionException {
        int symminfo = readBits(RAT_KING_SECTION_END, SYMMETRY_BITS);
        // Check if exactly 2 bits are set (meaning 2 symmetries disqualified, 1 determined)
        return symminfo == 0b011 || symminfo == 0b101 || symminfo == 0b110;
    }

    /**
     * Checks global shared array for symmetry info and updates SymmetryManager if symmetry is known globally.
     * Should be called each turn before updating SymmetryManager if symmetry isn't already determined.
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
            // Bit 0 = Rotational disqualified, Bit 1 = Vertical disqualified, Bit 2 = Horizontal disqualified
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
     * For rat kings: checks if symmetry is determined locally but not in shared array, and writes it if needed.
     * Should be called after processing squeaks and syncing from global array.
     */
    public static void writeSymmetryToSharedArrayIfKnown() throws GameActionException {
        if (!Robot.rc.getType().isRatKingType()) {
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
     * Writes the symmetry disqualifications into the shared array (once determined by rat king).
     * Writes which symmetries are disqualified (3 bits: R, V, H).
     *
     * @param discardedSyms Bitmask of discarded symmetries (uses SymmetryManager constants: R, V, H)
     */
    public static void writeSymmToSharedArray(int discardedSyms) throws GameActionException {
        // Runtime check (assertions may be disabled)
        if (!Robot.rc.getType().isRatKingType()) {
            Debug.println("ERROR: Baby rat tried to write symmetry to shared array!");
            return;
        }

        // Convert SymmetryManager format (R=0b100, V=0b010, H=0b001) to 3-bit format (bits 0-2: R, V, H)
        int symmetryBits = 0;
        if ((discardedSyms & SymmetryManager.R) != 0) symmetryBits |= 0b001; // Rotational
        if ((discardedSyms & SymmetryManager.V) != 0) symmetryBits |= 0b010; // Vertical
        if ((discardedSyms & SymmetryManager.H) != 0) symmetryBits |= 0b100; // Horizontal

        writeBits(RAT_KING_SECTION_END, SYMMETRY_BITS, symmetryBits);

        Debug.println("RAT KING WROTE SYMMETRY TO SHARED ARRAY: " + SymmetryManager.getSymString());
    }


    //endregion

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

