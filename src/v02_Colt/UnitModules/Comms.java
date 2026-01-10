package v02_Colt.UnitModules;

import battlecode.common.GameActionException;
import battlecode.common.GameConstants;
import battlecode.common.MapLocation;
import battlecode.common.Message;
import scala.Int;
import v02_Colt.Debug;
import v02_Colt.Fast.FastIntSet;
import v02_Colt.Fast.FastIterableLocSet;
import v02_Colt.Robot;

import java.util.ArrayList;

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
    // bits for symmetry type
    private static final int SYMMETRY_BITS = 2;

    // types of info stored with rat king locations. Num entries determines how many bits used
    public enum RatKingLocInfo {
        ALIVE_INDICATOR
    }

    // bits needed for rat king location info
    private static final int RAT_KING_INFO_BITS = Util.bitsNeeded(RatKingLocInfo.values().length);
    // bits per rat king location (location + info)
    private static final int RAT_KING_LOCATION_BITS = LOCATION_BITS + RAT_KING_INFO_BITS;
    // bit offset where rat king section ends (5 rat kings * 13 bits + 2 symmetry = 67)
    private static final int RAT_KING_SECTION_END =
        GameConstants.MAX_NUMBER_OF_RAT_KINGS * RAT_KING_LOCATION_BITS + SYMMETRY_BITS;

    // types of locs that are stored as tagged locations. Num entries here determines how many bits used for tag
    // (2 entries == 1 bit, 3-4 entries == 2 bits, etc.)
    public enum LocationType {
        WALL,
        CHEESE_MINE,    // Location of a cheese mine
//        RUSH_TARGET     // A loc we want to rush
    }

    // how many things we have for tag_bits, is how many location types there are (2 things == 1 bit needed, 3 things
    // == 2 bits needed, etc.)
    private static final int TAG_BITS = Util.bitsNeeded(LocationType.values().length);
    // how many bits a tagged location will take up
    private static final int TAGGED_LOCATION_BITS = LOCATION_BITS + TAG_BITS;
    // how many tagged locs we can store!!!
    private static final int MAX_TAGGED_LOCATIONS = (TOTAL_BITS - RAT_KING_SECTION_END) / TAGGED_LOCATION_BITS;

    public static FastIntSet reportedMineLocs = new FastIntSet();

    private static FastIntSet lastMessages = new FastIntSet();

    /* Rat kings specifics */

    // rat kings index in array, 0-4 (for rat kings only)
    public static int ratKingIndex = 0;

    /* Baby rat specifics */

    // empty

    /**
     * Initializes Comms module.
     * Should be called once during robot initialization.
     */
    public static void init() throws GameActionException {
        if (Robot.rc.getType().isRatKingType()) {
            assignRatKingIndex();
        }
    }


    /**
     * Finds and assigns the first available index for this rat king.
     */
    private static void assignRatKingIndex() throws GameActionException {
        assert Robot.rc.getType().isRatKingType();

        int currentRound = Robot.rc.getRoundNum();

        // on round 1, all slots are uninitialized, so choose first index and set others to null
        if (currentRound == 1) {
            ratKingIndex = 0;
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
        writeTaggedRatKingLoc(ratKingIndex, Robot.rc.getLocation(), RatKingLocInfo.ALIVE_INDICATOR);
    }

    //region ============== SQUEAK HANDLING ==============

    // Reusable buffer for squeak messages to avoid ArrayList allocation
    private static final int[] squeakBuffer = new int[20];
    private static int squeakBufferCount = 0;

    /**
     * Reads new squeaks. Returns count of new messages.
     * Use getSqueakAt(i) to access individual messages.
     */
    public static int readSqueaksCount() {
        FastIntSet newMessages = new FastIntSet();
        squeakBufferCount = 0;
        for (Message message : Robot.rc.readSqueaks(-1)) {
            int content = message.getBytes();
            if (!lastMessages.contains(content) && squeakBufferCount < squeakBuffer.length) {
                newMessages.add(content);
                squeakBuffer[squeakBufferCount++] = content;
            }
        }
        lastMessages = newMessages;
        return squeakBufferCount;
    }

    /**
     * Get squeak at index after calling readSqueaksCount().
     */
    public static int getSqueakAt(int index) {
        return squeakBuffer[index];
    }

    /**
     * Reads all squeaks into an ArrayList.
     * @return ArrayList of squeak messages
    */
    public static java.util.ArrayList<Integer> readSqueaks() {
        Debug.bytecodeBefore("Comms.readSqueaks");
        java.util.ArrayList<Integer> messages = new java.util.ArrayList<>();
        int count = readSqueaksCount();
        for (int i = 0; i < count; i++) {
            messages.add(squeakBuffer[i]);
        }
        Debug.bytecodeAfter("Comms.readSqueaks");
        return messages;
    }

    //endregion

    //region ============= RAT KING LOCATIONS (bits 0-64) =============

    /**
     * Writes a tagged rat king location (location + info) to the specified index.
     *
     * @param index Rat king index (0-4)
     * @param loc   Location to write (or null to clear)
     * @param info  Info to write (or null if clearing)
     */
    public static void writeTaggedRatKingLoc(int index, MapLocation loc, RatKingLocInfo info) throws GameActionException {
        if (index < 0 || index >= GameConstants.MAX_NUMBER_OF_RAT_KINGS) return;

        int bitOffset = index * RAT_KING_LOCATION_BITS;
        int encodedLoc = Util.locationToInt(loc);
        // For single enum value: 1 = ALIVE_INDICATOR, 0 = null/not set
        int infoValue = (info == RatKingLocInfo.ALIVE_INDICATOR) ? 1:0;

        int combined = (encodedLoc << RAT_KING_INFO_BITS) | infoValue;
        writeBits(bitOffset, RAT_KING_LOCATION_BITS, combined);
    }

    /**
     * Reads a tagged rat king location from the specified index.
     *
     * @param index Rat king index (0-4)
     * @return TaggedRatKingLocation containing location and info, or null if empty
     */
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
     * Writes this rat king's location and sets the alive bit.
     * Combines location write and alive bit set for efficiency.
     */
    public static void writeRatKingLocAndFlipAlive() throws GameActionException {
        Debug.bytecodeBefore("Comms.writeRatKingLocAndFlipAlive");
        MapLocation myLoc = Robot.rc.getLocation();
        TaggedRatKingLocation current = readTaggedRatKingLoc(ratKingIndex);

        // Flip the alive bit: toggle between set and cleared
        boolean currentlyAlive = (current != null && current.info() == RatKingLocInfo.ALIVE_INDICATOR);
        RatKingLocInfo newInfo = currentlyAlive ? null:RatKingLocInfo.ALIVE_INDICATOR;

        writeTaggedRatKingLoc(ratKingIndex, myLoc, newInfo);
        Debug.bytecodeAfter("Comms.writeRatKingLocAndFlipAlive");
    }

    /**
     * Checks if a rat king is alive by checking if the alive bit was flipped.
     *
     * @param index Rat king index (0-4)
     * @return true if alive, false if dead or empty
     */
    public static boolean isRatKingAlive(int index) throws GameActionException {
        TaggedRatKingLocation tagged = readTaggedRatKingLoc(index);
        return tagged != null && tagged.info() == RatKingLocInfo.ALIVE_INDICATOR;
    }

    /**
     * Clears a rat king slot by writing null location and null info.
     *
     * @param index Rat king index to clear
     */
    public static void clearRatKingSlot(int index) throws GameActionException {
        writeTaggedRatKingLoc(index, null, null);
    }

    /**
     * Gets all rat king locations.
     *
     * @return Array of up to 5 locations (null entries for empty slots)
     */
    public static MapLocation[] getAllRatKingLocs() throws GameActionException {
        MapLocation[] locs = new MapLocation[GameConstants.MAX_NUMBER_OF_RAT_KINGS];
        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            TaggedRatKingLocation tagged = readTaggedRatKingLoc(i);
            locs[i] = (tagged != null) ? tagged.location():null;
        }
        return locs;
    }

    /**
     * Gets the closest rat king location to a given position.
     *
     * @param from Location to measure distance from
     * @return The closest rat king location, or null if none found
     */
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

    //endregion

    //region ========== CHEESE MINE LOCATIONS ==============

    /**
     * Attempts to squeak, reporting a cheese mine location. Only run if cheese had not yet been reported.
     *
     * @return true if not yet reported
     */
    public static boolean trySqueakMineLoc(MapLocation mineLoc) {
        int intLoc = Comms.taggedLocationToInt(new TaggedLocation(mineLoc, LocationType.CHEESE_MINE));
        if (!reportedMineLocs.contains(intLoc) && Robot.rc.squeak(intLoc)) {
            reportedMineLocs.add(intLoc);
            return true;
        }
        return false;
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
     * Adds a new tagged location, finding an empty slot automatically.
     *
     * @param loc  Location to add
     * @param type Type of location
     * @return The index where it was stored, or -1 if no space
     */
    public static int addTaggedLoc(MapLocation loc, LocationType type) throws GameActionException {
        int slot = findEmptyTaggedSlot();
        if (slot >= 0) {
            writeTaggedLoc(slot, loc, type);
        }
        return slot;
    }

    /**
     * Gets the first tagged location of a specific type.
     *
     * @param type The type to search for
     * @return The location, or null if not found
     */
    public static MapLocation getFirstLocOfType(LocationType type) throws GameActionException {
        for (int i = 0; i < MAX_TAGGED_LOCATIONS; i++) {
            TaggedLocation tagged = readTaggedLoc(i);
            if (tagged != null && tagged.type() == type) {
                return tagged.location();
            }
        }
        return null;
    }

    /**
     * Gets the closest tagged location of a specific type.
     *
     * @param from Location to measure from
     * @param type The type to search for
     * @return The closest location of that type, or null if none found
     */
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

    /**
     * Gets all tagged locations of a specific type.
     *
     * @param type The type to search for
     * @return Array of all locations of that type (may contain nulls at end, use count)
     */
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
        return new TaggedLocation(Util.intToLocation(loc >>> TAG_BITS), LocationType.values()[(int) Math.pow(2,
            TAG_BITS) & loc]);
    }

    //endregion

    //region ============= BIT MANIPULATION CORE =============

    /**
     * Writes a value to the bit buffer at the specified bit offset.
     * Handles writing across slot boundaries automatically.
     *
     * @param bitOffset Starting bit position (0-639)
     * @param numBits   Number of bits to write (1-20)
     * @param value     The value to write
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
     *
     * @param bitOffset Starting bit position (0-639)
     * @param numBits   Number of bits to read (1-20)
     * @return The value read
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
