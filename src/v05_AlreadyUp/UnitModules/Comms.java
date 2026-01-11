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
 * [65-66]  : Symmetry type (2 bits)
 * [67-639] : Tagged locations (12 bits location + TAG_BITS bits type each)
 * <p>
 */
public class Comms {
    // total bits (640)
    private static final int TOTAL_BITS = 10 * GameConstants.SHARED_ARRAY_SIZE;

    // bits for a maploc (6 for each coord)
    private static final int LOCATION_BITS = 12;
    // bits for symmetry broken bits (3 bits: bit0=rotational, bit1=vertical, bit2=horizontal)
    private static final int SYMMETRY_BITS = 3;

    // types of info stored with rat king locations. Num entries determines how many bits used
    public enum RatKingLocInfo {
        ALIVE_INDICATOR
    }

    // bits needed for rat king location info
    private static final int RAT_KING_INFO_BITS = Util.bitsNeeded(RatKingLocInfo.values().length);
    // bits per rat king location (location + info)
    private static final int RAT_KING_LOCATION_BITS = LOCATION_BITS + RAT_KING_INFO_BITS;
    // bit offset where rat king section ends (5 rat kings * 13 bits + 3 symmetry broken bits = 68)
    private static final int RAT_KING_SECTION_END =
        GameConstants.MAX_NUMBER_OF_RAT_KINGS * RAT_KING_LOCATION_BITS + SYMMETRY_BITS;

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
    public static final int NULL_TAGGED_LOCATION_INT = (Util.NULL_LOCATION_INT << TAG_BITS);

    // Range within which baby rats can squeak buffered locations to rat kings
    public static final int SQUEAK_TO_KING_RANGE_SQ = UnitType.RAT_KING.visionConeRadiusSquared;

    // Bit offset for symmetry in shared array (after rat king locations)
    private static final int SYMMETRY_BIT_OFFSET = GameConstants.MAX_NUMBER_OF_RAT_KINGS * RAT_KING_LOCATION_BITS;

    // Symmetry broken bits format: 3 bits where bit0=rotational broken, bit1=vertical broken, bit2=horizontal broken
    // 0 = no symmetries ruled out yet, 1-7 = various combinations of broken symmetries
    private static final int SYMMETRY_BROKEN_BITS = 3;

    // rat kings index in array, 0-4 (for rat kings only)
    public static int ratKingIndex = 0;
    public static FastIntSet reportedMineLocs = new FastIntSet();

    // Buffer of mine locations pending to be sent to rat king
    // Baby rats add to this when they see mines, and send when near a king
    private static final int[] pendingMineLocsForKing = new int[30];
    private static int pendingMineCount = 0;

    // Track what symmetry info has been successfully squeaked to rat king
    // Bits: bit0=rotational reported, bit1=vertical reported, bit2=horizontal reported
    // Starts at 0 (nothing reported yet)
    // Also updated when rat king writes to shared array directly
    public static int lastReportedSymm = 0;

    // Buffer for new symmetry info that hasn't been squeaked yet
    // Updated when new contradictions are found
    private static int pendingSymmBits = 0;

    // Track if we need to tell rat king about known symmetry contradictions
    // Set to true when new contradiction found, false after successfully squeaking to king
    // Set back to true if we find another contradiction
    private static boolean shouldTellKingAboutKnownSymmetryContradictions = false;

    // Track progress of initializing tagged location slots to null (first rat king only)
    // -1 means initialization complete, >= 0 means next slot to clear
    private static int taggedLocInitProgress = 0;
    private static boolean isFirstRatKing = false;

    // Track squeaks we've processed to avoid duplicates
    private static final FastIntSet processedSqueaks = new FastIntSet();

    // Track previous alive bit states for each rat king to detect if they flipped
    // -1 = never seen, 0 = bit was 0 last turn, 1 = bit was 1 last turn
    private static final int[] previousAliveBits = new int[GameConstants.MAX_NUMBER_OF_RAT_KINGS];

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

    /**
     * Unified squeak processing for all units.
     * Called once per turn in Robot.generalBeforeTurn.
     * Reads all squeaks in a single loop and processes:
     * - Tagged locations (stored in local MapData; rat kings also write to shared array)
     * - Symmetry bits (if symm unknown; rat kings can write confirmed symm to shared array)
     *
     * @param isRatKing Whether the current unit is a rat king
     */
    public static void processAllSqueaks(boolean isRatKing) throws GameActionException {
        boolean processSymmetry = !Symmetry.isKnown();

        // TODO: can optimize this to not get all squeaks, just squeaks from last 2(?) rounds
        Message[] squeaks = Robot.rc.readSqueaks(-1);
        for (int i = squeaks.length; --i >= 0; ) {
            int content = squeaks[i].getBytes();

            // Track processed squeaks to avoid duplicates
            if (processedSqueaks.contains(content)) {
                continue;
            }
            processedSqueaks.add(content);
            int robotId = Robot.rc.getID();
            if ((robotId == 10661 || robotId == 1) && processedSqueaks.size() % 10 == 0) {
                Debug.println("processedSqueaks size: " + processedSqueaks.size() + " (robot " + robotId + ")");
            }
            processDualLocationSqueak(content, processSymmetry, isRatKing);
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
     * Called at the START of turn to signal aliveness.
     */
    public static void writeRatKingLocAndFlipAlive() throws GameActionException {
        MapLocation myLoc = Robot.rc.getLocation();
        int bitOffset = ratKingIndex * RAT_KING_LOCATION_BITS;
        int combined = readBits(bitOffset, RAT_KING_LOCATION_BITS);

        int currentInfoBit = combined & ((1 << RAT_KING_INFO_BITS) - 1);
        int flippedInfoBit = currentInfoBit ^ 1;

//        if (Robot.rc.getID() == 1)
//            Debug.println("flipped bit:" + flippedInfoBit);

        // Write location and flipped bit
        int encodedLoc = Util.locationToInt(myLoc);
        int newCombined = (encodedLoc << RAT_KING_INFO_BITS) | flippedInfoBit;
        writeBits(bitOffset, RAT_KING_LOCATION_BITS, newCombined);
    }

    /**
     * Writes this rat king's location WITHOUT flipping the alive bit.
     * Called at the END of turn to ensure baby rats see fresh position data.
     */
    public static void writeRatKingLocation() throws GameActionException {
        MapLocation myLoc = Robot.rc.getLocation();
        int bitOffset = ratKingIndex * RAT_KING_LOCATION_BITS;
        int combined = readBits(bitOffset, RAT_KING_LOCATION_BITS);

        // Preserve the current alive bit
        int currentInfoBit = combined & ((1 << RAT_KING_INFO_BITS) - 1);

        // Write updated location with same alive bit
        int encodedLoc = Util.locationToInt(myLoc);
        int newCombined = (encodedLoc << RAT_KING_INFO_BITS) | currentInfoBit;
        writeBits(bitOffset, RAT_KING_LOCATION_BITS, newCombined);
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

    //region ============= SYMMETRY =============

    /**
     * Read the broken symmetry bits from the shared array.
     * Returns a 3-bit integer where bit0=rotational broken, bit1=vertical broken, bit2=horizontal broken.
     *
     * @return 3-bit integer representing broken symmetries (0-7)
     */
    public static int readBrokenSymmetries() throws GameActionException {
        return readBits(SYMMETRY_BIT_OFFSET, SYMMETRY_BROKEN_BITS);
    }

    /**
     * Write broken symmetry bits to the shared array.
     * Only writes bits that aren't already set
     *
     * @param brokenBits 3-bit integer where bit0=rotational broken, bit1=vertical broken, bit2=horizontal broken
     * @return true if any new bits were written (i.e., if brokenBits had bits not already in shared array)
     */
    public static boolean writeBrokenSymmetries(int brokenBits) throws GameActionException {
        if (brokenBits < 0 || brokenBits > 7) return false;
        
        int currentBits = readBrokenSymmetries();
        int newBits = currentBits | brokenBits;
        
        if (newBits != currentBits) {
            writeBits(SYMMETRY_BIT_OFFSET, SYMMETRY_BROKEN_BITS, newBits);
            Debug.println("Wrote broken symmetries to shared array: " + formatSymmBitsRuledOut(newBits) + " (bits=" + newBits + ")");
            return true;
        }
        return false;
    }

    /**
     * Check if a specific symmetry type is already marked as broken in the shared array.
     *
     * @param symmetryType Symmetry.ROTATIONAL, VERTICAL, or HORIZONTAL
     * @return true if that symmetry is marked as broken
     */
    public static boolean isSymmetryBrokenInComms(int symmetryType) throws GameActionException {
        if (symmetryType < Symmetry.ROTATIONAL || symmetryType > Symmetry.HORIZONTAL) return false;
        int brokenBits = readBrokenSymmetries();
        int bitMask = 1 << symmetryType; // bit0 for ROTATIONAL, bit1 for VERTICAL, bit2 for HORIZONTAL
        return (brokenBits & bitMask) != 0;
    }

    //endregion

    //region ========== TAGGED LOC SQUEAKING STUFF ==============

    /**
     * Formats symmetry broken bits into human-readable string.
     * @param brokenBits 3-bit integer where bit0=rotational, bit1=vertical, bit2=horizontal
     * @return Human-readable string like "ROTATIONAL,VERTICAL" or "NONE"
     */
    private static String formatSymmBits(int brokenBits) {
        if (brokenBits == 0) return "NONE";
        StringBuilder sb = new StringBuilder();
        if ((brokenBits & 1) != 0) sb.append("ROTATIONAL,");
        if ((brokenBits & 2) != 0) sb.append("VERTICAL,");
        if ((brokenBits & 4) != 0) sb.append("HORIZONTAL,");
        return sb.length() > 0 ? sb.substring(0, sb.length() - 1) : "NONE";
    }

    /**
     * Formats symmetry broken bits with clear indication they are RULED OUT.
     * @param brokenBits 3-bit integer where bit0=rotational, bit1=vertical, bit2=horizontal
     * @return Human-readable string like "RULED OUT: ROTATIONAL,VERTICAL" or "NONE RULED OUT"
     */
    public static String formatSymmBitsRuledOut(int brokenBits) {
        if (brokenBits == 0) return "NONE RULED OUT";
        return "RULED OUT: " + formatSymmBits(brokenBits);
    }

    /**
     * Check for new symmetry contradictions and update tracking.
     * Should be called whenever symmetry state might have changed.
     * Sets shouldTellKingAboutKnownSymmetryContradictions when new contradictions are found.
     * Checks shared array to avoid detecting already-written symmetries as "new".
     */
    public static void updatePendingSymmInfo() throws GameActionException {
        if (Symmetry.isKnown()) {
            pendingSymmBits = 0;
            shouldTellKingAboutKnownSymmetryContradictions = false;
            return;
        }

        int currentBrokenBits = Symmetry.getBrokenBits();
        
        // Check shared array to see what's already written
        // This prevents detecting already-written symmetries as "new" (for both rat kings and baby rats)
        int alreadyInSharedArray = readBrokenSymmetries();
        
        // New broken bits = what we know locally that hasn't been reported (via squeak) AND isn't in shared array
        int newBrokenBits = currentBrokenBits & ~lastReportedSymm & ~alreadyInSharedArray;
        if (newBrokenBits != 0) {
            pendingSymmBits = newBrokenBits;
            shouldTellKingAboutKnownSymmetryContradictions = true;
            int robotId = Robot.rc.getID();
            if (robotId == 10661 || robotId == 1) {
                Debug.println("New contradictions - " + formatSymmBitsRuledOut(newBrokenBits) + " (bits=" + newBrokenBits + ", robot " + robotId + ")");
            }
        } else {
            // No new contradictions - clear the flag
            pendingSymmBits = 0;
            shouldTellKingAboutKnownSymmetryContradictions = false;
        }
    }

    public static void addMineToPendingBuffer(MapLocation mineLoc) {
        int intLoc = (Util.locationToInt(mineLoc) << TAG_BITS) | LocationType.CHEESE_MINE.ordinal();

        // Check if already in pending buffer
        for (int i = pendingMineCount; --i >= 0; ) {
            if (pendingMineLocsForKing[i] == intLoc) {
                return;
            }
        }

        // Add to pending buffer if space available
        if (pendingMineCount < pendingMineLocsForKing.length) {
            pendingMineLocsForKing[pendingMineCount++] = intLoc;
        }

        // Immediate squeak for discovery (broadcast to nearby baby rats)
        // Always include current known symm contradiction info to help other baby rats
        if (!reportedMineLocs.contains(intLoc)) {
            int symmBits = Symmetry.isKnown() ? 0:Symmetry.getBrokenBits();
            int robotId = Robot.rc.getID();
            if (robotId == 10661 || robotId == 1) {
                Debug.println("Squeaking new mine " + mineLoc + " with " + formatSymmBitsRuledOut(symmBits) + " (bits=" + symmBits + ", robot " + robotId + ")");
            }
            if (Robot.rc.squeak(packSqueakWithSymmInfo(intLoc, NULL_TAGGED_LOCATION_INT, symmBits))) {
                reportedMineLocs.add(intLoc);
            }
        }
    }

    /**
     * Packs two tagged location ints and symmetry info into one 32-bit int for squeaking.
     * Layout: [bits 0-12: first loc] [bits 13-25: second loc] [bits 26-28: unused] [bits 29-31: symm broken bits]
     *
     * @param loc1           First tagged location int
     * @param loc2           Second tagged location int
     * @param symmBrokenBits 3-bit value where bit0=rotational broken, bit1=vertical, bit2=horizontal
     */
    public static int packSqueakWithSymmInfo(int loc1, int loc2, int symmBrokenBits) {
        return (loc1 & 0x1FFF) | ((loc2 & 0x1FFF) << 13) | ((symmBrokenBits & 0x7) << 29);
    }

    /**
     * Processes a dual-location squeak.
     * Extracts both locations and symmetry info, processes each efficiently.
     *
     * @param packedSqueak    The packed 32-bit squeak containing up to 2 locations + 3 symm bits
     * @param processSymmetry Whether to process symmetry info (skip if symmetry already known)
     * @param isRatKing       Whether the caller is a rat king (determines if we write to shared array)
     */
    public static void processDualLocationSqueak(int packedSqueak, boolean processSymmetry, boolean isRatKing) throws GameActionException {
        int taggedLoc1 = packedSqueak & 0x1FFF;
        int taggedLoc2 = (packedSqueak >> 13) & 0x1FFF;
        int symmBrokenBits = (packedSqueak >> 29) & 0x7;

        // All units store locations in local MapData, but only rat kings write to shared array
        processTaggedLocInt(taggedLoc1, isRatKing);
        processTaggedLocInt(taggedLoc2, isRatKing);

        // Process symmetry info if not already known
        if (processSymmetry && symmBrokenBits != 0) {
            int robotId = Robot.rc.getID();
            if (robotId == 10661 || robotId == 1) {
                Debug.println("Received squeak with " + formatSymmBitsRuledOut(symmBrokenBits) + " (bits=" + symmBrokenBits + ", RK:" + isRatKing + ", robot " + robotId + ")");
            }
            boolean changed = Symmetry.applyBrokenBits(symmBrokenBits);
            if (changed && (robotId == 10661 || robotId == 1)) {
                int currentBits = Symmetry.getBrokenBits();
                Debug.println("Applied contradictions from squeak, now " + formatSymmBitsRuledOut(currentBits) + " (bits=" + currentBits + ", robot " + robotId + ")");
            }
            // If symmetry was determined from squeak, it's already handled by RatKing's update logic
            // (RatKing reads shared array and updates local state)
        }
    }

    /**
     * Processes a single tagged location int from a squeak.
     * Bytecode optimized: inline decoding, direct MapData deduplication.
     *
     * @param taggedLocInt The tagged location int to process
     * @param isRatKing    Whether to write to shared array (only rat kings should do this)
     */
    private static void processTaggedLocInt(int taggedLocInt, boolean isRatKing) throws GameActionException {
        int locationInt = taggedLocInt >> TAG_BITS;

        if (locationInt >= 0xFFC) return;

        int x = (locationInt >> 6) & 0x3F;
        int y = locationInt & 0x3F;
        if (x >= 60 || y >= 60) return;

        int typeOrdinal = taggedLocInt & ((1 << TAG_BITS) - 1);

        if (typeOrdinal == LocationType.CHEESE_MINE.ordinal()) {
            MapLocation mapLoc = new MapLocation(x, y);

            if (!MapData.hasCheeseMine(mapLoc)) {
                MapData.addCheeseMine(mapLoc);
                if (isRatKing) {
                    addTaggedLoc(mapLoc, LocationType.CHEESE_MINE);
                }
            }
        }
    }

    /**
     * Called each turn by baby rat to try squeaking buffered mine locations + symm info to a nearby rat king.
     * Sends up to 2 locations per squeak for efficiency.
     * <p>
     * Strategy:
     * - Only squeaks if we have new tagged locs OR new symmetry contradiction info OR both
     * - If we have tagged locs: include known symm contradiction info (if
     * shouldTellKingAboutKnownSymmetryContradictions)
     * - If we have 0 tagged locs but should tell king about symm: squeak with null locs + current known contradictions
     * - Note: Immediate squeaks (in addMineToPendingBuffer) broadcast ALL known symm to baby rats
     *
     * @return true if any info was squeaked
     */
    public static boolean trySqueakBufferedInfoToKing() throws GameActionException {
        // Only squeak if we have new tagged locs OR new symmetry contradiction info
        boolean hasNewTaggedLocs = pendingMineCount > 0;
        boolean hasNewSymmInfo = shouldTellKingAboutKnownSymmetryContradictions;

        if (!hasNewTaggedLocs && !hasNewSymmInfo) {
            if (Robot.rc.getID() == 10661) {
                Debug.println("No new tagged locs or symm info to squeak to king");
            }
            return false;
        }

        if (Robot.rc.getID() == 10661) {
            Debug.println("NEW tagged locs or symm info to squeak to king");
        }

        // Check distance to rat kings using shared array locations
        // (not vision-based, so we can squeak even when facing away from king)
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

        // Get current known symmetry contradictions (all of them, not just new ones)
        int currentKnownSymmBits = Symmetry.isKnown() ? 0:Symmetry.getBrokenBits();
        int loc1 = NULL_TAGGED_LOCATION_INT;
        int loc2 = NULL_TAGGED_LOCATION_INT;
        int symmBitsForThisSqueak = hasNewSymmInfo ? currentKnownSymmBits:0;

        if (hasNewTaggedLocs) {
            loc1 = pendingMineLocsForKing[--pendingMineCount];
            if (pendingMineCount > 0) {
                loc2 = pendingMineLocsForKing[--pendingMineCount];
            }
        }

        // Pack and squeak
        int packed = packSqueakWithSymmInfo(loc1, loc2, symmBitsForThisSqueak);
        int robotId = Robot.rc.getID();
        if (robotId == 10661 || robotId == 1) {
            if (hasNewTaggedLocs && hasNewSymmInfo) {
                Debug.println("Squeaking to king: " + pendingMineCount + " mines left, " + formatSymmBitsRuledOut(symmBitsForThisSqueak) + " (bits=" + symmBitsForThisSqueak + ", robot " + robotId + ")");
            } else if (hasNewTaggedLocs) {
                Debug.println("Squeaking to king: " + pendingMineCount + " mines left (robot " + robotId + ")");
            } else if (hasNewSymmInfo) {
                Debug.println("Squeaking to king: " + formatSymmBitsRuledOut(symmBitsForThisSqueak) + " (bits=" + symmBitsForThisSqueak + ", robot " + robotId + ")");
            }
        }
        if (Robot.rc.squeak(packed)) {
            // Successfully squeaked - update tracking
            if (hasNewSymmInfo && symmBitsForThisSqueak != 0) {
                // Mark all current known contradictions as reported
                lastReportedSymm |= currentKnownSymmBits;
                pendingSymmBits = 0;
                shouldTellKingAboutKnownSymmetryContradictions = false;
                if (robotId == 10661 || robotId == 1) {
                    Debug.println("Updated lastReportedSymm to: " + formatSymmBitsRuledOut(lastReportedSymm) + " (bits=" + lastReportedSymm + "), shouldTellKing=false (robot " + robotId + ")");
                }
            }
            return true;
        } else {
            // Failed to squeak, put locations back in buffer
            if (loc1 != NULL_TAGGED_LOCATION_INT) {
                pendingMineLocsForKing[pendingMineCount++] = loc1;
            }
            if (loc2 != NULL_TAGGED_LOCATION_INT) {
                pendingMineLocsForKing[pendingMineCount++] = loc2;
            }
            if (robotId == 10661 || robotId == 1) {
                Debug.println("Failed to squeak to king (robot " + robotId + ")");
            }
            return false;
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

