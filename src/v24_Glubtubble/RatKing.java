package v24_Glubtubble;

import battlecode.common.*;

public class RatKing extends Robot {
    private int flippedAliveBitThisTurn = -1;
    // Track previous alive bits and turns without flip for OTHER rat kings (not self)
    private static final int[] otherRatKingPreviousAliveBits = new int[] { -1, -1, -1, -1, -1 };
    private static final int[] otherRatKingTurnsWithoutFlip = new int[] { 0, 0, 0, 0, 0 };
    boolean hasMicro = false;
    static int spawnedRats = 0;
    static int cheeseSpentSpawning = 0;
    static boolean spawnedRatKing = false;

    public RatKing(RobotController rc) throws GameActionException {
        super(rc);
        RatKingMicroManager.init();
        SpawnManager.doDirs();
    }

    @Override
    void beforeTurn() throws GameActionException {
        if ((turnCount >= 3) || !(CommsArray.ratKingIndex == 0 && SymmetryManager.isSymmetryDetermined()
                && CommsArray.isSymmetryGloballyKnown()
                && !CommsArray.isCheeseMinesRewritten())) {
            MapData.updateMapInfos();
        }

        if ((turnCount == 0) && !SymmetryManager.isSymmetryDetermined()) {
            SymmetryManager.setBase(Robot.centerLoc);
        }

        MovementManager.update();
        if (turnCount >= 2) {
            CommsArray.syncSymmetryFromGlobalArray();
            CommsSqueak.readSqueaks();
            CommsArray.writeSymmetryToSharedArrayIfKnown();
        }

        RatKingMicroManager.computeMicroArray();
        hasMicro = RatKingMicroManager.doMicro();
        Debug.addIndicatorString("HasMicro: " + hasMicro);

        int sharedArrayCount = CommsArray.getLocationsInSharedArraySize();
        boolean rewritten = CommsArray.isCheeseMinesRewritten();
        String cheeseMineInfo = "CM: " + sharedArrayCount;
        if (rewritten) {
            cheeseMineInfo += " (" + (sharedArrayCount * 2) + ")";
        }
        Debug.addIndicatorString(cheeseMineInfo);
    }

    @Override
    public void turn() throws GameActionException {
        MapLocation m = getThreat();
        if (m != null)
            SpawnManager.spawnDefense(m);

        tryBuild();
        trySpawn();
        AttackManager.attack();
        CheeseManager.tryGrabCheese();
        move();
    }

    @Override
    void afterTurn() throws GameActionException {
        flippedAliveBitThisTurn = CommsArray.writeRatKingLocHealthAndFlipAlive(flippedAliveBitThisTurn, rc.getHealth());

        trySetFormationRallyPoint();

        int spareBytecode = Clock.getBytecodesLeft() - 500;
        if (spareBytecode > 2000) {
            if (CommsArray.isCheeseMinesInitialized()) {
                if (CommsArray.ratKingIndex == 0 && SymmetryManager.isSymmetryDetermined()
                        && CommsArray.isSymmetryGloballyKnown()
                        && !CommsArray.isCheeseMinesRewritten()) {
                    Debug.println("RAT KING: Attempting to rewrite cheese mines. Spare bytecode: " + spareBytecode);
                    CommsArray.rewriteCheeseMines(spareBytecode);
                }
            } else {
                CommsArray.initCheeseMines(spareBytecode);
            }
        }

        Debug.addIndicatorString("[Rats S: " + spawnedRats + "|" + cheeseSpentSpawning + "]");

        // SymmetryManager.checkSym();

        // Check and clear dead rat kings (tracks OTHER rat kings, not self)
        if (turnCount > 0) {
            checkAndClearDeadRatKings();
            CommsArray.livingRatKingCount = CommsArray.countLivingRatKings();
        }
    }

    void move() throws GameActionException {
        if (hasMicro || !rc.isMovementReady())
            return;
        MapLocation target = getTarget();
        Debug.addIndicatorString("Target: " + target);
        Pathfinding.moveTo(target);
    }

    MapLocation getTarget() throws GameActionException {
        MapLocation target = null;

        target = MapData.getClosestCheeseMine(rc.getLocation());

        if (target == null)
            target = Robot.centerLoc;

        return target;
    }

    void trySpawn() throws GameActionException {
        int globalCheese = rc.getGlobalCheese();

        // If above 3000 cheese, spawn regardless of limit
        if (globalCheese >= 3000) {
            SpawnManager.spawn();
            return;
        }

        int maxRats = getMaxRatsForCheese(globalCheese);

        // if (globalCheese < 100)
        // return;

        if (estimatedMaxRats > maxRats)
            return;
        SpawnManager.spawn();
    }

    int getMaxRatsForCheese(int globalCheese) {
        if (globalCheese < 50)
            return 0;
        if (globalCheese < 200)
            return 4;
        if (globalCheese < 400)
            return 8;
        if (globalCheese < 800)
            return 12;
        if (globalCheese < 1400)
            return 16;
        if (globalCheese < 2400)
            return 20;
        // 2000-2999: continue pattern with 24
        return 24;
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
     * Checks and clears dead rat kings (those that haven't flipped their alive bit for 2 turns).
     */
    private void checkAndClearDeadRatKings() throws GameActionException {
        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            // Skip our own index
            if (i == CommsArray.ratKingIndex) {
                continue;
            }

            MapLocation ratKingLoc = CommsArray.readRatKingLoc(i);
            if (ratKingLoc == null) {
                // Slot is already empty, reset tracking
                otherRatKingPreviousAliveBits[i] = -1;
                otherRatKingTurnsWithoutFlip[i] = 0;
                continue;
            }

            boolean currentAlive = CommsArray.readRatKingAlive(i);
            int currentAliveInt = currentAlive ? 1 : 0;
            int previousAlive = otherRatKingPreviousAliveBits[i];

            if (previousAlive == -1) {
                // First time seeing this rat king
                otherRatKingPreviousAliveBits[i] = currentAliveInt;
                otherRatKingTurnsWithoutFlip[i] = 0;
            } else if (currentAliveInt == previousAlive) {
                // Bit didn't flip, ncrement counter
                otherRatKingTurnsWithoutFlip[i]++;
                if (otherRatKingTurnsWithoutFlip[i] >= 2 && Robot.turnCount > 1) {
                    // Bro is cooked
                    CommsArray.clearRatKingSlot(i);
                    otherRatKingPreviousAliveBits[i] = -1;
                    otherRatKingTurnsWithoutFlip[i] = 0;
                }
            } else {
                // Bit flipped, rat king is alive
                otherRatKingPreviousAliveBits[i] = currentAliveInt;
                otherRatKingTurnsWithoutFlip[i] = 0;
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

        RobotInfo[] allies = rc.senseNearbyRobots(Robot.visionRadiusSquared, Robot.team);
        if (allies.length < enemyRats + 1)
            return bestAns;
        return null;
    }

    void trySetFormationRallyPoint() throws GameActionException {
        int ratKingsAlive = CommsArray.countLivingRatKings();
        if (ratKingsAlive == GameConstants.MAX_NUMBER_OF_RAT_KINGS)
            return;
        if (rc.getGlobalCheese() < 100)
            return;
        if (estimatedMinRats < 8)
            return;
        if (ratKingsAlive >= GameConstants.MAX_NUMBER_OF_RAT_KINGS_AFTER_CUTOFF && rc.getRoundNum() >= GameConstants.RAT_KING_CUTOFF_ROUND) {
            if (CommsArray.readFormationRallyPoint() != null)
                CommsArray.clearFormationRallyPoint();
            return;
        }

        MapLocation currentRally = CommsArray.readFormationRallyPoint();
        if (currentRally != null)
            return;

        int myHealth = rc.getHealth();
        boolean ballin = rc.getGlobalCheese() > (2450 + (ratKingsAlive - 1) * 150);

        if (!(myHealth < Constants.RAT_KING_HURT_HP && !spawnedRatKing) && !ballin
                && !(ratKingsAlive < 2 && rc.getRoundNum() > 1900))
            return;

        MapLocation myLoc = rc.getLocation();

        RobotInfo[] nearbyEnemies = rc.senseNearbyRobots(visionRadiusSquared, opponent);
        boolean underThreat = nearbyEnemies.length > 3;

        MapLocation preferredRallyPoint;

        if (underThreat) {
            Direction awayFromEnemies = getDirectionAwayFromEnemies(nearbyEnemies);
            if (awayFromEnemies != null) {
                preferredRallyPoint = myLoc.add(awayFromEnemies).add(awayFromEnemies).add(awayFromEnemies);
            } else {
                preferredRallyPoint = myLoc;
            }
        } else {
            preferredRallyPoint = MapData.getCheeseMineRally(myLoc);
        }

        RatKing.spawnedRatKing = true;
        CommsArray.writeFormationRallyPoint(preferredRallyPoint);
    }

    Direction getDirectionAwayFromEnemies(RobotInfo[] enemies) {
        if (enemies.length == 0)
            return null;

        MapLocation myLoc = rc.getLocation();
        int avgX = 0, avgY = 0;

        for (RobotInfo enemy : enemies) {
            avgX += enemy.getLocation().x;
            avgY += enemy.getLocation().y;
        }

        avgX /= enemies.length;
        avgY /= enemies.length;

        MapLocation enemyCenter = new MapLocation(avgX, avgY);
        return enemyCenter.directionTo(myLoc);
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
