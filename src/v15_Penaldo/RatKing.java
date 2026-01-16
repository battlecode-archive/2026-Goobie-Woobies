package v15_Penaldo;

import battlecode.common.*;

public class RatKing extends Robot {
    private static final int[] otherRatKingPreviousAlive = new int[GameConstants.MAX_NUMBER_OF_RAT_KINGS];
    private static int flippedAliveBitThisTurn = -1;
    boolean hasMicro = false;

    public RatKing(RobotController rc) throws GameActionException {
        super(rc);
    }

    @Override
    void beforeTurn() throws GameActionException {
        if ((turnCount == 0) && !SymmetryManager.isSymmetryDetermined()) {
            SymmetryManager.setBase(rc.getLocation());
        }

        flippedAliveBitThisTurn = Comms.writeRatKingLocAndFlipAlive(-1);
        checkOtherRatKingsForDeath();

        MovementManager.update();
        if (turnCount >= 3) {
            // Sync symmetry from global array before processing squeaks (if not already
            // determined)
            Comms.syncSymmetryFromGlobalArray();

            // Process all squeaks (updates SymmetryManager and MapData)
            Comms.processAllSqueaks();

            // After processing squeaks, check if we need to write symmetry to shared array
            Comms.writeSymmetryToSharedArrayIfKnown();
        }

        MicroManager.computeMicroArray();
        hasMicro = MicroManager.doMicro();
        Debug.addIndicatorString("HasMicro: " + hasMicro);
    }

    @Override
    public void turn() throws GameActionException {
        MapLocation m = getThreat();
        if (m != null)
            SpawnManager.spawnDefense(m);

        tryBuild();
        trySpawn();
        AttackManager.attack();
        move();
    }

    @Override
    void afterTurn() throws GameActionException {
        Comms.writeRatKingLocAndFlipAlive(flippedAliveBitThisTurn);

        // Use spare bytecode to gradually initialize tagged location slots
        // This prevents sync issues where 0-initialized slots look like valid data
        int spareBytecode = Clock.getBytecodesLeft() - 500;
        if (spareBytecode > 1000) {
            if (Comms.isTaggedLocsInitialized()) {
                if (Comms.ratKingIndex == 0 && SymmetryManager.isSymmetryDetermined() && Comms.isSymmetryGloballyKnown()
                        && !Comms.isCheeseMinesRewritten()) {
                    Comms.rewriteCheeseMinesWithSpareBytecode(spareBytecode);
                }
            } else {
                Comms.initTaggedLocsWithSpareBytecode(spareBytecode);
            }
        }

        SymmetryManager.checkSym();
    }

    void move() throws GameActionException {
        if (hasMicro || !rc.isMovementReady())
            return;
        MapLocation target = getTarget();
        Debug.addIndicatorString("Target: " + target);
        MovementManager.move(rc.getLocation().directionTo(target));
    }

    MapLocation getTarget() throws GameActionException {
        MapLocation target = null;

        if (target == null)
            target = Robot.centerLoc;

        return target;
    }

    void trySpawn() throws GameActionException {
        int maxRats = rc.getGlobalCheese() > 2000 ? Constants.MAX_RAT_SPAWNS_2 : Constants.MAX_RAT_SPAWNS;
        if (estimatedMaxRats > maxRats)
            return;
        SpawnManager.spawn();
    }

    void tryBuild() throws GameActionException {
        MapLocation me = rc.getLocation();
        MapLocation cat = null;
        RobotInfo[] robots = rc.senseNearbyRobots(Robot.visionRadiusSquared);
        for (RobotInfo r : robots) {
            if (r.getType() != UnitType.CAT)
                continue;
            cat = r.getLocation();
            break;
        }
        if (cat == null)
            return;

        Direction dir = me.directionTo(cat);
        MapLocation dirt = me.add(dir).add(dir);
        if (rc.canPlaceDirt(dirt))
            rc.placeDirt(dirt);

        Pathfinding.moveTo(rc.getLocation().add(dir.opposite()).add(dir.opposite()).add(dir.opposite()));
    }

    /**
     * Checks all other rat kings to see if they've died.
     * If a rat king didn't flip their alive bit, clear their slot.
     */
    private void checkOtherRatKingsForDeath() throws GameActionException {
        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            if (i == Comms.ratKingIndex)
                continue;

            Comms.TaggedRatKingLocation tagged = Comms.readTaggedRatKingLoc(i);
            if (tagged == null) {
                otherRatKingPreviousAlive[i] = -1;
                continue;
            }

            int currentAlive = (tagged.info() == Comms.RatKingLocInfo.ALIVE_INDICATOR) ? 1 : 0;
            int previousAlive = otherRatKingPreviousAlive[i];

            // If bit didn't flip (same as previous) and we've seen it before, rat king is
            // dead
            if (previousAlive != -1 && currentAlive == previousAlive && Robot.turnCount > 0) {
                Comms.clearRatKingSlot(i);
                otherRatKingPreviousAlive[i] = -1;
            } else {
                // Bit flipped or first time seeing it, update previous state
                otherRatKingPreviousAlive[i] = currentAlive;
            }
        }
    }

    MapLocation getThreat() throws GameActionException {
        RobotInfo[] enemies = rc.senseNearbyRobots(Robot.visionRadiusSquared, Robot.opponent);
        if (enemies.length == 0)
            return null;

        MapLocation bestAns = null;
        int enemyRats = 0;
        int bestDist = 0;
        for (RobotInfo r : enemies) {
            if (r.getType() != UnitType.BABY_RAT)
                continue;
            ++enemyRats;
            int d = r.getLocation().distanceSquaredTo(rc.getLocation());
            if (bestAns == null || d < bestDist) {
                bestDist = d;
                bestAns = r.getLocation();
            }
        }

        if (enemyRats > 1)
            return bestAns;
        return null;
        // RobotInfo[] allies = rc.senseNearbyRobots(Robot.visionRadiusSquared,
        // Robot.team);
        // myRats = allies.length;
        // if (myRats < enemyRats + 1 || myRats < 3)
        // return bestAns;
        // return null;
    }

    // private void pickUpNearbyCheese() throws GameActionException {
    // MapLocation myLoc = rc.getLocation();
    //
    // // Scan all tiles in vision for cheese
    // for (MapInfo info : MapData.getMapInfos()) {
    // if (info.getCheeseAmount() > 0) {
    // MapLocation cheeseLoc = info.getMapLocation();
    //
    // // Rat King is 3x3, so check if cheese is within pickup range
    // int dx = Math.abs(cheeseLoc.x - myLoc.x);
    // int dy = Math.abs(cheeseLoc.y - myLoc.y);
    //
    // // Can pick up if within reach (adjacent to our 3x3 body)
    // if (dx <= 2 && dy <= 2) {
    // // Pick up ALL cheese at this location (no cooldown!)
    // while (rc.canPickUpCheese(cheeseLoc)) {
    // rc.pickUpCheese(cheeseLoc);
    // }
    // }
    // }
    // }
    // }
}
