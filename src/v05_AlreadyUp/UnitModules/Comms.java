package v05_AlreadyUp.UnitModules;

import battlecode.common.*;
import v05_AlreadyUp.Debug;
import v05_AlreadyUp.Fast.FastIntSet;
import v05_AlreadyUp.Fast.FastIterableLocSet;
import v05_AlreadyUp.Robot;

/**
 * Bit-stream based communication system.
 * <p>
 * Treats the 64-slot shared array (each slot 10 bits) as a contiguous 640-bit buffer.
 * This allows efficient packing of data that doesn't align to 10-bit boundaries.
 * <p>
 * Memory Layout:
 * [0-64]   : 5 Rat King locations (12 bits location + RAT_KING_INFO_BITS info each = 65 bits)
 * [65-67]  : Symmetry elimination bits (3 bits: one for each symmetry we know it ISN'T)
 * [68-639] : Tagged locations (12 bits location + TAG_BITS bits type each)
 * <p>
 */
public class Comms {
    // total bits (640)
    private static final int TOTAL_BITS = 10 * GameConstants.SHARED_ARRAY_SIZE;

    // bits for a maploc (6 for each coord)
    private static final int LOCATION_BITS = 12;
    // bits for symmetry elimination (3 bits: one for each symmetry we know it ISN'T)
    private static final int SYMMETRY_BITS = 3;

    // types of info stored with rat king locations. Num entries determines how many bits used
    public enum RatKingLocInfo {
        ALIVE_INDICATOR
    }

    // bits needed for rat king location info
    private static final int RAT_KING_INFO_BITS = Util.bitsNeeded(RatKingLocInfo.values().length);
    // bits per rat king location (location + info)
    private static final int RAT_KING_LOCATION_BITS = LOCATION_BITS + RAT_KING_INFO_BITS;
    // bit offset where rat king section ends (5 rat kings * 13 bits + 3 symmetry = 68)
    private static final int RAT_KING_SECTION_END =
        GameConstants.MAX_NUMBER_OF_RAT_KINGS * RAT_KING_LOCATION_BITS + SYMMETRY_BITS;
    
    // Bit offset for symmetry section (starts right after rat king locations)
    private static final int SYMMETRY_BIT_OFFSET = GameConstants.MAX_NUMBER_OF_RAT_KINGS * RAT_KING_LOCATION_BITS;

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
    private static final int MAX_TAGGED_LOCATIONS = (TOTAL_BITS - RAT_KING_SECTION_END) / TAGGED_LOCATION_BITS;

    // Null tagged location value: (NULL_LOCATION_INT << TAG_BITS) | 0
    private static final int NULL_TAGGED_LOCATION_INT = (Util.NULL_LOCATION_INT << TAG_BITS);

    // Range within which baby rats can squeak buffered locations to rat kings
    public static final int SQUEAK_TO_KING_RANGE_SQ = UnitType.RAT_KING.visionConeRadiusSquared;

    // rat kings index in array, 0-4 (for rat kings only)
    public static int ratKingIndex = 0;
    public static FastIntSet reportedMineLocs = new FastIntSet();

    // Buffer of tagged locations pending to be sent to rat king
    // Baby rats add to this when they see tagged locations, and send when near a king
    private static final int[] pendingTaggedLocsForKing = new int[30];
    private static int pendingTaggedLocCount = 0;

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
        assert Robot.rc.getType().isRatKingType();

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

    public static void processAllSqueaks() throws GameActionException {
        Message[] squeaks = Robot.rc.readSqueaks(-1);
        for (int i = squeaks.length; --i >= 0; ) {
            int content = squeaks[i].getBytes();
            if (!processedSqueaks.contains(content)) {
                processedSqueaks.add(content);
                processDualLocationSqueak(content);
            }
        }
    }

    //endregion

    //region ============= RAT KING LOCATIONS (bits 0-64) =============

    public static void writeTaggedRatKingLoc(int index, MapLocation loc, RatKingLocInfo info) throws GameActionException {
        if (index < 0 || index >= GameConstants.MAX_NUMBER_OF_RAT_KINGS) return;

        int bitOffset = index * RAT_KING_LOCATION_BITS;
        int encodedLoc = Util.locationToInt(loc);
        // For single enum value: 1 = ALIVE_INDICATOR, 0 = null/not set
        int infoValue = (info == RatKingLocInfo.ALIVE_INDICATOR) ? 1:0;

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
        RatKingLocInfo info = (infoValue == 1) ? RatKingLocInfo.ALIVE_INDICATOR:null;
        return new TaggedRatKingLocation(loc, info);
    }

    /**
     * Writes this rat king's location and flips the alive bit.
     */
    public static int writeRatKingLocAndFlipAlive(int prevAliveBit) throws GameActionException {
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
            locs[i] = (tagged != null) ? tagged.location():null;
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

    //region ========== TAGGED LOCATIONS PENDING BUFFER ==============

    public static void addTaggedLocToPendingBuffer(MapLocation loc, LocationType type) {
        int intLoc = (Util.locationToInt(loc) << TAG_BITS) | type.ordinal();

        for (int i = pendingTaggedLocCount; --i >= 0; ) {
            if (pendingTaggedLocsForKing[i] == intLoc) {
                return;
            }
        }

        if (pendingTaggedLocCount < pendingTaggedLocsForKing.length) {
            pendingTaggedLocsForKing[pendingTaggedLocCount++] = intLoc;
        }

        if (!reportedMineLocs.contains(intLoc)) {
            if (Robot.rc.squeak(packDualTaggedLocations(intLoc, NULL_TAGGED_LOCATION_INT))) {
                reportedMineLocs.add(intLoc);
            }
        }
    }

    /**
     * Packs two tagged location ints into one 32-bit int for dual-location squeaking.
     * Layout: [bits 0-12: first loc] [bits 13-25: second loc] [bits 26-31: unused]
     */
    private static int packDualTaggedLocations(int loc1, int loc2) {
        return (loc1 & 0x1FFF) | ((loc2 & 0x1FFF) << 13);
    }

    /**
     * Called each turn by baby rat to try squeaking buffered tagged locations to a nearby rat king.
     * Sends up to 2 locations per squeak for efficiency.
     *
     * @return true if any locations were squeaked
     */
    public static boolean trySqueakBufferedLocsToKing() throws GameActionException {
        if (pendingTaggedLocCount == 0) {
            return false;
        }

        MapLocation myLoc = Robot.rc.getLocation();
        int myX = myLoc.x, myY = myLoc.y;
        boolean kingInRange = false;

        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            int bitOffset = i * RAT_KING_LOCATION_BITS;
            int combined = readBits(bitOffset, RAT_KING_LOCATION_BITS);
            int encodedLoc = combined >> RAT_KING_INFO_BITS;

            int kx = (encodedLoc >> 6) & 0x3F;
            int ky = encodedLoc & 0x3F;
            if (kx >= 60 || ky >= 60) continue;

            int dx = kx - myX, dy = ky - myY;
            if (dx * dx + dy * dy <= SQUEAK_TO_KING_RANGE_SQ) {
                kingInRange = true;
                break;
            }
        }

        if (!kingInRange) {
            return false;
        }

        // Get up to 2 locations from buffer
        int loc1 = pendingTaggedLocsForKing[--pendingTaggedLocCount];
        int loc2 = NULL_TAGGED_LOCATION_INT;
        if (pendingTaggedLocCount > 0) {
            loc2 = pendingTaggedLocsForKing[--pendingTaggedLocCount];
        }

        // Pack and squeak
        int packed = packDualTaggedLocations(loc1, loc2);
        if (Robot.rc.squeak(packed)) {
            return true;
        } else {
            pendingTaggedLocsForKing[pendingTaggedLocCount++] = loc1;
            if (loc2 != NULL_TAGGED_LOCATION_INT) {
                pendingTaggedLocsForKing[pendingTaggedLocCount++] = loc2;
            }
            return false;
        }
    }

    /**
     * Processes a dual-location squeak for rat kings.
     * Extracts both locations and processes each one efficiently.
     * Bytecode optimized: inline unpacking, no array allocation, direct MapData checks.
     *
     * @param packedSqueak The packed 32-bit squeak containing up to 2 locations
     */
    public static void processDualLocationSqueak(int packedSqueak) throws GameActionException {
        int taggedLoc1 = packedSqueak & 0x1FFF;
        int taggedLoc2 = (packedSqueak >> 13) & 0x1FFF;

        processTaggedLocInt(taggedLoc1);
        processTaggedLocInt(taggedLoc2);
    }

    /**
     * Processes a single tagged location int from a squeak.
     * Bytecode optimized: inline decoding, direct MapData deduplication.
     */
    private static void processTaggedLocInt(int taggedLocInt) throws GameActionException {
        int locationInt = taggedLocInt >> TAG_BITS;

        if (locationInt >= 0xFFC) return;

        int x = (locationInt >> 6) & 0x3F;
        int y = locationInt & 0x3F;
        if (x >= 60 || y >= 60) return;

        int typeOrdinal = taggedLocInt & ((1 << TAG_BITS) - 1);
        LocationType type = LocationType.values()[typeOrdinal];
        MapLocation mapLoc = new MapLocation(x, y);

        // Handle different location types
        if (type == LocationType.CHEESE_MINE) {
            if (!MapData.hasCheeseMine(mapLoc)) {
                MapData.addCheeseMine(mapLoc);
                addTaggedLoc(mapLoc, LocationType.CHEESE_MINE);
            }
        } else if (type == LocationType.WALL) {
            if (!MapData.isWall(mapLoc)) {
                MapData.addWall(mapLoc);
                addTaggedLoc(mapLoc, LocationType.WALL);
            }
        }
    }

    //endregion

    //region ============= SYMMETRY STORAGE =============

    /**
     * Symmetry type constants (matching Symmetry.java)
     */
    public static final int SYMMETRY_ROTATIONAL = 0;
    public static final int SYMMETRY_VERTICAL = 1;
    public static final int SYMMETRY_HORIZONTAL = 2;

    /**
     * Writes symmetry elimination bits to shared array.
     * Each bit represents a symmetry we know it ISN'T:
     * - Bit 0: ROTATIONAL is NOT the symmetry (set to 1 if eliminated)
     * - Bit 1: VERTICAL is NOT the symmetry (set to 1 if eliminated)
     * - Bit 2: HORIZONTAL is NOT the symmetry (set to 1 if eliminated)
     * 
     * When 2 bits are set, we know the symmetry:
     * - Bits 0,1 set → HORIZONTAL (rotational and vertical eliminated)
     * - Bits 0,2 set → VERTICAL (rotational and horizontal eliminated)
     * - Bits 1,2 set → ROTATIONAL (vertical and horizontal eliminated)
     * 
     * @param eliminatedSymmetries Array of 3 booleans: [rotational, vertical, horizontal]
     *                            true means that symmetry is eliminated
     */
    public static void writeSymmetryElimination(boolean[] eliminatedSymmetries) throws GameActionException {
        int value = 0;
        if (eliminatedSymmetries[SYMMETRY_ROTATIONAL]) value |= (1 << 0);
        if (eliminatedSymmetries[SYMMETRY_VERTICAL]) value |= (1 << 1);
        if (eliminatedSymmetries[SYMMETRY_HORIZONTAL]) value |= (1 << 2);
        writeBits(SYMMETRY_BIT_OFFSET, SYMMETRY_BITS, value);
    }

    /**
     * Reads symmetry elimination bits from shared array.
     * 
     * @return Array of 3 booleans: [rotational, vertical, horizontal]
     *         true means that symmetry is eliminated
     */
    public static boolean[] readSymmetryElimination() throws GameActionException {
        int value = readBits(SYMMETRY_BIT_OFFSET, SYMMETRY_BITS);
        boolean[] eliminated = new boolean[3];
        eliminated[SYMMETRY_ROTATIONAL] = (value & (1 << 0)) != 0;
        eliminated[SYMMETRY_VERTICAL] = (value & (1 << 1)) != 0;
        eliminated[SYMMETRY_HORIZONTAL] = (value & (1 << 2)) != 0;
        return eliminated;
    }

    /**
     * Marks a specific symmetry as eliminated in the shared array.
     * Uses OR operation to preserve other elimination bits.
     * 
     * @param symmetryType One of SYMMETRY_ROTATIONAL, SYMMETRY_VERTICAL, or SYMMETRY_HORIZONTAL
     */
    public static void markSymmetryEliminated(int symmetryType) throws GameActionException {
        int currentValue = readBits(SYMMETRY_BIT_OFFSET, SYMMETRY_BITS);
        int newValue = currentValue | (1 << symmetryType);
        writeBits(SYMMETRY_BIT_OFFSET, SYMMETRY_BITS, newValue);
    }

    /**
     * Gets the known symmetry from shared array, if known.
     * 
     * @return Symmetry type (SYMMETRY_ROTATIONAL, SYMMETRY_VERTICAL, or SYMMETRY_HORIZONTAL),
     *         or -1 if symmetry is not yet known
     */
    public static int getKnownSymmetry() throws GameActionException {
        boolean[] eliminated = readSymmetryElimination();
        int eliminatedCount = 0;
        for (boolean b : eliminated) {
            if (b) eliminatedCount++;
        }
        
        // If 2 symmetries are eliminated, we know the third one
        if (eliminatedCount == 2) {
            if (!eliminated[SYMMETRY_ROTATIONAL]) return SYMMETRY_ROTATIONAL;
            if (!eliminated[SYMMETRY_VERTICAL]) return SYMMETRY_VERTICAL;
            if (!eliminated[SYMMETRY_HORIZONTAL]) return SYMMETRY_HORIZONTAL;
        }
        
        return -1; // Not yet known
    }

    /**
     * Checks if symmetry is known globally (stored in shared array).
     * Symmetry is known when exactly 2 elimination bits are set.
     * 
     * @return true if symmetry is known (2 bits set), false otherwise
     */
    public static boolean isSymmetryKnownGlobally() throws GameActionException {
        int value = readBits(SYMMETRY_BIT_OFFSET, SYMMETRY_BITS);
        int bitCount = Integer.bitCount(value);
        return bitCount == 2; // 2 symmetries eliminated = 1 remaining = known
    }

    //endregion

    //region ============= TAGGED LOCATIONS (bits 68-639) =============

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

    public static int addTaggedLoc(MapLocation loc, LocationType type) throws GameActionException {
        int slot = findEmptyTaggedSlot();
        if (slot >= 0) {
            writeTaggedLoc(slot, loc, type);
        }
        return slot;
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
     * Returns info about the comms layout for debugging.
     */
    public static String getLayoutInfo() {
        return String.format(
            "Comms Layout: %d total bits, Rat Kings: 0-%d (%d bits each = %d loc + %d info), " +
                "Tagged: %d-%d (%d bits each = %d loc + %d tag), Max tagged: %d, Types: %d",
            TOTAL_BITS,
            RAT_KING_SECTION_END - 1, RAT_KING_LOCATION_BITS, LOCATION_BITS, RAT_KING_INFO_BITS,
            RAT_KING_SECTION_END, TOTAL_BITS - 1,
            TAGGED_LOCATION_BITS, LOCATION_BITS, TAG_BITS,
            MAX_TAGGED_LOCATIONS, LocationType.values().length
        );
    }

    /**
     * Gets the maximum number of tagged locations that can be stored.
     */
    public static int getMaxTaggedLocations() {
        return MAX_TAGGED_LOCATIONS;
    }
}

