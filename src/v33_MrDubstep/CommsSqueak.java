package v33_MrDubstep;

import battlecode.common.*;
import v33_MrDubstep.Fast.*;

/**
 * Squeak Layout:
 * Non-combat: [bits 0-11: first location] [bits 12-23: second location] [bits 24-27: unused] [bit 28: combat] [bits 29-31: symmetry]
 * Combat: [bits 0-11: location] [bits 12-14: direction] [bits 15-27: unused] [bit 28: combat] [bits 29-31: symmetry]
 */
public class CommsSqueak {
    private static final int LOCATION_MASK = 0xFFF; // 12 bits: (1 << 12) - 1
    private static final int SECOND_LOC_SHIFT = 12;
    private static final int COMBAT_BIT_POSITION = 28;
    private static final int DIR_SHIFT = 12;
    private static final int DIR_MASK = 0x7; // 3 bits: (1 << 3) - 1
    private static final int SYMMETRY_SHIFT = 29;
    private static final int SYMMETRY_MASK = 0x7; // 3 bits: (1 << 3) - 1

    private static final int NULL_LOCATION_INT = Util.NULL_LOCATION_INT;

    public static final FastIntSet discoveredPOILocsForKing = new FastIntSet();
    private static final FastIntSet discoveredPOILocs = new FastIntSet();

    public static boolean hasNewSymmetryToRelay = false;
    public static boolean hasNewSymmetryForKing = false;

    static int allies2;
    static int allies5;
    static FastIntSet processedSqueaks = new FastIntSet();
    static FastIntSet combatSqueaks = new FastIntSet();
    static FastIterableLocSet enemies = new FastIterableLocSet();

    public static boolean trySqueak(int data) throws GameActionException {
        return Robot.rc.squeak(data);
    }

    private static int packDualLocationsWithSymmetry(int loc1, int loc2, int symmetryBits, boolean isCombat) {
        int packed = (loc1 & LOCATION_MASK) | ((loc2 & LOCATION_MASK) << SECOND_LOC_SHIFT);
        if (isCombat) {
            packed |= 1 << COMBAT_BIT_POSITION;
        }
        packed |= (symmetryBits & SYMMETRY_MASK) << SYMMETRY_SHIFT;
        return packed;
    }

    private static int packCombatSqueak(int loc, int dir, int symmetryBits) {
        // Pack: 12 bits loc + 3 bits dir in bits 0-14
        int packed = (loc & LOCATION_MASK) | ((dir & DIR_MASK) << DIR_SHIFT);
        packed |= 1 << COMBAT_BIT_POSITION;
        packed |= (symmetryBits & SYMMETRY_MASK) << SYMMETRY_SHIFT;
        return packed;
    }

    private static int extractSymmetryBits(int packedSqueak) {
        return (packedSqueak >> SYMMETRY_SHIFT) & SYMMETRY_MASK;
    }

    private static int[] getAndRemoveUpTo2(FastIntSet set) {
        if (set.size() == 0) {
            return null;
        }

        StringBuilder keys = set.keys;
        int loc1 = keys.charAt(0);
        int loc2 = (keys.length() > 1) ? keys.charAt(1) : NULL_LOCATION_INT;

        set.remove(loc1);
        if (loc2 != NULL_LOCATION_INT) {
            set.remove(loc2);
        }

        return new int[] { loc1, loc2 };
    }

    private static int getSymmetryBitsForSqueak() throws GameActionException {
        if (CommsArray.isSymmetryGloballyKnown()) {
            return 0;
        }
        return getCurrentSymmetryBits();
    }

    public static void squeakBufferedInfo() throws GameActionException {
        MapLocation myLoc = Robot.rc.getLocation();
        boolean isRatKingInRange = myLoc.distanceSquaredTo(BabyRat.closestRatKing) <= UnitType.RAT_KING
                .getVisionRadiusSquared();

        int loc1 = NULL_LOCATION_INT;
        int loc2 = NULL_LOCATION_INT;
        boolean shouldSqueak = false;
        boolean isCombatSqueak = false;

        // Squeak for combat as first prio
        RobotInfo[] enemies = Robot.rc.senseNearbyRobots(Robot.visionRadiusSquared, Robot.opponent);

        RobotInfo closestEnemyInfo = null;
        if (enemies.length != 0) {
            Debug.addIndicatorString(" !COMB ");
            shouldSqueak = true;
            isCombatSqueak = true;
            // Find closest enemy and get their location and facing direction
            int minDist = Constants.INF;
            for (RobotInfo enemy : enemies) {
                int dist = myLoc.distanceSquaredTo(enemy.getLocation());
                if (closestEnemyInfo == null || dist < minDist) {
                    closestEnemyInfo = enemy;
                    minDist = dist;
                }
            }
            if (closestEnemyInfo != null) {
                loc1 = Util.locationToInt(closestEnemyInfo.getLocation());
            }
        } else {
            // Squeak for king POI and symm as second prio
            if (isRatKingInRange) {
                if (discoveredPOILocsForKing.size() > 0) {
                    int[] locs = getAndRemoveUpTo2(discoveredPOILocsForKing);
                    if (locs != null) {
                        loc1 = locs[0];
                        loc2 = locs[1];
                        Debug.addIndicatorString(" !KPOI ");
                        shouldSqueak = true;
                    }
                }
                if (getSymmetryBitsForSqueak() != 0 && hasNewSymmetryForKing) {
                    Debug.addIndicatorString(" !KSYM ");
                    shouldSqueak = true;
                }
            } else {
                // if (getSymmetryBitsForSqueak() != 0 && hasNewSymmetryToRelay) {
                // Debug.addIndicatorString(" !RSYM ");
                // shouldSqueak = true;
                // }
            }
        }

        if (!shouldSqueak) {
            return;
        }

        // Debug.addIndicatorString(
        // "SQUEAK: K: " + hasNewSymmetryForKing + " R: " + hasNewSymmetryToRelay + " C:
        // " + isCombatSqueak);

        int symmetryBitsToSqueak = 0;
        if (isRatKingInRange && hasNewSymmetryForKing) {
            symmetryBitsToSqueak = getSymmetryBitsForSqueak();
        } else if (!isRatKingInRange && hasNewSymmetryToRelay) {
            symmetryBitsToSqueak = getSymmetryBitsForSqueak();
        }

        int packed;
        if (isCombatSqueak) {
            // For combat squeaks, pack loc + enemy's facing direction
            int dir = 0;
            if (closestEnemyInfo != null) {
                dir = closestEnemyInfo.getDirection().ordinal();
            }
            packed = packCombatSqueak(loc1, dir, symmetryBitsToSqueak);
        } else {
            packed = packDualLocationsWithSymmetry(loc1, loc2, symmetryBitsToSqueak, isCombatSqueak);
        }
        if (trySqueak(packed)) {
            if (symmetryBitsToSqueak != 0) {
                if (isRatKingInRange) {
                    hasNewSymmetryForKing = false;
                } else {
                    hasNewSymmetryToRelay = false;
                }
            }
        } else {
            // prob never happens
            if (!isCombatSqueak) {
                // Only restore POI locations if this wasn't a combat squeak
                if (isRatKingInRange) {
                    if (loc1 != NULL_LOCATION_INT) {
                        discoveredPOILocsForKing.add(loc1);
                    }
                    if (loc2 != NULL_LOCATION_INT) {
                        discoveredPOILocsForKing.add(loc2);
                    }
                } else {
                    if (loc1 != NULL_LOCATION_INT) {
                        discoveredPOILocs.add(loc1);
                    }
                    if (loc2 != NULL_LOCATION_INT) {
                        discoveredPOILocs.add(loc2);
                    }
                }
            }
        }
    }

    public static void readSqueaks() throws GameActionException {
        Message[] squeaks = Robot.rc.readSqueaks(-1);
        for (int i = squeaks.length; --i >= 0;) {
            int content = squeaks[i].getBytes();
            if (processedSqueaks.contains(content))
                continue;

            processDualLocationSqueak(squeaks[i].getSource(), content);
            processedSqueaks.add(content);
        }
        if (Robot.rc.getType().isRatKingType())
            return;
        countAllies(squeaks);
    }

    static void countAllies(Message[] squeaks) throws GameActionException {
        int rangeExtended = 8;

        MapLocation me = Robot.rc.getLocation();
        RobotInfo[] robots = Robot.rc.senseNearbyRobots(Robot.visionRadiusSquared, Robot.team);

        for (Message m : squeaks) {
            int dist = me.distanceSquaredTo(m.getSource());

            if (dist <= GameConstants.ATTACK_DISTANCE_SQUARED) {
                ++allies2;
            } else if (dist <= rangeExtended) {
                ++allies5;
            }
        }

        for (RobotInfo r : robots) {
            int dist = me.distanceSquaredTo(r.getLocation());

            if (dist <= GameConstants.ATTACK_DISTANCE_SQUARED) {
                --allies2;
            }
            if (dist <= rangeExtended) {
                --allies5;
            }
        }
    }

    public static void processDualLocationSqueak(MapLocation squeakLoc, int packedSqueak) throws GameActionException {
        int combatBit = packedSqueak & (1 << COMBAT_BIT_POSITION);
        boolean isRatKing = Robot.rc.getType().isRatKingType();

        // Rat kings ignore squeaks with combat bit set
        if (isRatKing && combatBit != 0) {
            return;
        }

        int symmetryBits = extractSymmetryBits(packedSqueak);

        if (combatBit != 0) {
            // Combat squeak: bits 0-11 contain location, bits 12-14 contain direction
            int loc = packedSqueak & LOCATION_MASK;
            int dir = (packedSqueak >> DIR_SHIFT) & DIR_MASK;
            
            if (loc != NULL_LOCATION_INT && loc < 0xFFC) {
                MapLocation enemyLoc = Util.intToLocation(loc);
                if (enemyLoc != null) {
                    Robot.helpTarget = enemyLoc;
                    if (!enemies.contains(enemyLoc) && !Robot.rc.canSenseLocation(enemyLoc))
                        enemies.add(enemyLoc);
                }
                
                // Pack loc+dir into a single int and add to combatSqueaks FastIntSet
                // Format: (loc << 3) | dir (15 bits total)
                int locDirCombo = (loc << 3) | dir;
                combatSqueaks.add(locDirCombo);
            }
            // Don't process as POI locations for combat squeaks
            // Still process symmetry if present
            if (symmetryBits != 0) {
                processSymmetryInfo(symmetryBits);
            }
            return;
        }

        // Non-combat squeak: extract dual locations
        int loc1 = packedSqueak & LOCATION_MASK;
        int loc2 = (packedSqueak >> SECOND_LOC_SHIFT) & LOCATION_MASK;

        // Non-combat squeak: process as POI locations
        boolean hasLoc1 = loc1 != NULL_LOCATION_INT && loc1 < 0xFFC;
        boolean hasLoc2 = loc2 != NULL_LOCATION_INT && loc2 < 0xFFC;
        boolean hasSymmetry = symmetryBits != 0;

        if (!hasLoc1 && !hasLoc2 && !hasSymmetry) {
            return;
        }

        if (hasSymmetry) {
            processSymmetryInfo(symmetryBits);
        }

        if (hasLoc1) {
            processLocationInt(loc1);
        }
        if (hasLoc2) {
            processLocationInt(loc2);
        }
    }

    private static void processSymmetryInfo(int symmetryBits) {
        int previousSymmetry = getCurrentSymmetryBits();
        boolean isRatKing = Robot.rc.getType().isRatKingType();

        if ((symmetryBits & 0x1) != 0) {
            SymmetryManager.discardR();
        }
        if ((symmetryBits & 0x2) != 0) {
            SymmetryManager.discardV();
        }
        if ((symmetryBits & 0x4) != 0) {
            SymmetryManager.discardH();
        }

        int currentSymmetry = getCurrentSymmetryBits();
        if (currentSymmetry != previousSymmetry) {
            if (!isRatKing) {
                hasNewSymmetryToRelay = true;
                hasNewSymmetryForKing = true;
            }
        }
    }

    private static int getCurrentSymmetryBits() {
        int discarded = SymmetryManager.getDiscardedSyms();
        int result = 0;
        if ((discarded & SymmetryManager.R) != 0)
            result |= 0x1;
        if ((discarded & SymmetryManager.V) != 0)
            result |= 0x2;
        if ((discarded & SymmetryManager.H) != 0)
            result |= 0x4;
        return result;
    }

    private static void processLocationInt(int locationInt) throws GameActionException {
        boolean isRatKing = Robot.rc.getType().isRatKingType();

        if (locationInt >= 0xFFC) {
            if (Debug.FAIL_FAST && isRatKing)
                throw new IllegalStateException("RAT KING: Skipping invalid location int: " + locationInt);
            return;
        }

        int x = (locationInt >> 6) & 0x3F;
        int y = locationInt & 0x3F;
        if (x >= 60 || y >= 60) {
            if (Debug.FAIL_FAST && isRatKing)
                throw new IllegalStateException("RAT KING: Skipping invalid location int: " + locationInt);
            return;
        }

        MapLocation mapLoc = new MapLocation(x, y);

        if (!MapData.hasCheeseMine(mapLoc)) {
            MapData.addCheeseMineToCache(mapLoc);

            if (isRatKing) {
                Debug.addIndicatorString(" Mine from squeak: " + mapLoc);
            }

            if (SymmetryManager.isSymmetryDetermined() && CommsArray.isSymmetryGloballyKnown()) {
                MapLocation symLoc = SymmetryManager.getSymmetric(mapLoc);
                if (symLoc != null && !MapData.hasCheeseMine(symLoc)) {
                    MapData.addCheeseMineToCache(symLoc);
                    if (isRatKing) {
                        Debug.addIndicatorString("Symm mine from squeak: " + symLoc);
                    }
                }

                if (CommsArray.isCheeseMinesRewritten()) {
                    CommsArray.addToSidedCheeseMines(mapLoc);
                    if (symLoc != null) {
                        CommsArray.addToSidedCheeseMines(symLoc);
                    }
                }
            }
        }

        if (isRatKing) {
            if (SymmetryManager.isSymmetryDetermined() && CommsArray.isSymmetryGloballyKnown()
                    && !CommsArray.isCheeseMinesRewritten()) {
                MapLocation symLoc = SymmetryManager.getSymmetric(mapLoc);
                if (symLoc != null) {
                    if (!CommsArray.isLocationInSharedArray(mapLoc)) {
                        CommsArray.writeCheeseMineToSharedArray(mapLoc);
                    }
                    if (!CommsArray.isLocationInSharedArray(symLoc)) {
                        CommsArray.writeCheeseMineToSharedArray(symLoc);
                    }
                } else {
                    CommsArray.writeCheeseMineToSharedArray(mapLoc);
                }
            } else {
                CommsArray.writeCheeseMineToSharedArray(mapLoc);
            }
        }
    }

    public static void addMineToPendingBuffer(MapLocation mineLoc) throws GameActionException {
        boolean isRatKing = Robot.rc.getType().isRatKingType();
        if (isRatKing || mineLoc == null) {
            return;
        }

        if (CommsArray.isLocationInSharedArray(mineLoc)) {
            return;
        }

        int intLoc = Util.locationToInt(mineLoc);
        discoveredPOILocsForKing.add(intLoc);
        discoveredPOILocs.add(intLoc);
    }

    public static void purgeKingBuffersAtStartOfTurn() throws GameActionException {
        // Purge POI locations that are already in shared array
        if (discoveredPOILocsForKing.size() > 0) {
            StringBuilder keys = discoveredPOILocsForKing.keys;
            int[] toRemove = new int[keys.length()];
            int removeCount = 0;

            // First pass: identify what to remove
            for (int i = 0; i < keys.length(); i++) {
                int locationInt = keys.charAt(i);
                MapLocation loc = Util.intToLocation(locationInt);
                if (loc != null && CommsArray.isLocationInSharedArray(loc)) {
                    toRemove[removeCount++] = locationInt;
                }
            }

            // Second pass: remove them
            for (int i = 0; i < removeCount; i++) {
                discoveredPOILocsForKing.remove(toRemove[i]);
            }
        }

        // Purge symmetry flag if the info is already in shared array
        if (hasNewSymmetryForKing) {
            if (CommsArray.isSymmetryGloballyKnown()) {
                Debug.addIndicatorString("PURGED KING SYMM");
                hasNewSymmetryForKing = false;
            } else {
                int currentSymmetryBits = getCurrentSymmetryBits();
                if (currentSymmetryBits != 0) {
                    int sharedSymmetryBits = CommsArray.readSymmetryBitsFromSharedArray();
                    // If our symmetry bits are a subset of what's in shared array, clear the flag
                    // (sharedSymmetryBits contains at least what we wanted to share)
                    if ((sharedSymmetryBits & currentSymmetryBits) == currentSymmetryBits) {
                        hasNewSymmetryForKing = false;
                        Debug.addIndicatorString("PURGED KING SYMM");
                    }
                }
            }
        }
    }
}
