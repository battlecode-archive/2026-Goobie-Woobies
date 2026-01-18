package v22_MarcusYoureRanThrough;

import battlecode.common.*;

public class RatKing extends Robot {
    private static final int[] otherRatKingPreviousAlive = new int[GameConstants.MAX_NUMBER_OF_RAT_KINGS];
    private static final int[] otherRatKingTurnsWithoutFlip = new int[GameConstants.MAX_NUMBER_OF_RAT_KINGS];
    private int flippedAliveBitThisTurn = -1;
    boolean hasMicro = false;
    static int spawnedRats = 0;
    static int cheeseSpentSpawning = 0;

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
        checkAndClearRallyIfNewRatKingFormed();

        int spareBytecode = Clock.getBytecodesLeft() - 500;
        if (spareBytecode > 1000) {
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

        SymmetryManager.checkSym();

        checkOtherRatKingsForDeath();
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
        //     return;

        if (estimatedMaxRats > maxRats)
            return;
        SpawnManager.spawn();
    }

    int getMaxRatsForCheese(int globalCheese) {
        if (globalCheese < 50) return 0;
        if (globalCheese < 200) return 4;
        if (globalCheese < 400) return 8;
        if (globalCheese < 800) return 12;
        if (globalCheese < 1400) return 16;
        if (globalCheese < 2400) return 20;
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

    private void checkOtherRatKingsForDeath() throws GameActionException {
        CommsArray.livingRatKingCount = 1;

        for (int i = 0; i < GameConstants.MAX_NUMBER_OF_RAT_KINGS; i++) {
            if (i == CommsArray.ratKingIndex)
                continue;

            MapLocation ratKingLoc = CommsArray.readRatKingLoc(i);
            if (ratKingLoc == null) {
                otherRatKingPreviousAlive[i] = -1;
                otherRatKingTurnsWithoutFlip[i] = 0;
                continue;
            }

            boolean currentAlive = CommsArray.readRatKingAlive(i);
            int currentAliveInt = currentAlive ? 1 : 0;
            int previousAlive = otherRatKingPreviousAlive[i];

            if (previousAlive == -1) {
                // First time seeing this rat king
                otherRatKingPreviousAlive[i] = currentAliveInt;
                otherRatKingTurnsWithoutFlip[i] = 0;
            } else if (currentAliveInt == previousAlive) {
                otherRatKingTurnsWithoutFlip[i]++;
                if (otherRatKingTurnsWithoutFlip[i] >= 2 && Robot.turnCount > 1) {
                    // Bro is cooked
                    CommsArray.clearRatKingSlot(i);
                    otherRatKingPreviousAlive[i] = -1;
                    otherRatKingTurnsWithoutFlip[i] = 0;
                }
            } else {
                // Bit flipped, rat king is alive
                otherRatKingPreviousAlive[i] = currentAliveInt;
                otherRatKingTurnsWithoutFlip[i] = 0;
                ++CommsArray.livingRatKingCount;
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
        MapLocation currentRally = CommsArray.readFormationRallyPoint();
        if (currentRally != null) return;

        int ratKingsAlive = CommsArray.countLivingRatKings();

//        if (CommsArray.countLivingRatKings() >= 2) {
//            return;
//        }

        int myHealth = rc.getHealth();
        boolean ballin = rc.getGlobalCheese() > (2450 + (ratKingsAlive - 1) * 150);

        if (!(myHealth < Constants.RAT_KING_FORMATION_RALLY_HP) && !ballin && !(ratKingsAlive < 2 && rc.getRoundNum() > 1900))
            return;

        if (rc.getGlobalCheese() < 100) return;
        if (estimatedMinRats < 8) return;

        MapLocation myLoc = rc.getLocation();

        RobotInfo[] nearbyEnemies = rc.senseNearbyRobots(visionRadiusSquared, opponent);
        boolean underThreat = nearbyEnemies.length > 3;

        MapLocation preferredRallyPoint;

        if (underThreat) {
            Direction awayFromEnemies = getDirectionAwayFromEnemies(nearbyEnemies);
            if (awayFromEnemies != null) {
                preferredRallyPoint = myLoc.add(awayFromEnemies).add(awayFromEnemies);
            } else {
                preferredRallyPoint = myLoc;
            }
        } else {
            MapLocation nearestMine = MapData.getClosestCheeseMine(myLoc);
            if (nearestMine != null) {
                int distToMine = myLoc.distanceSquaredTo(nearestMine);
                if (distToMine <= 50) {
                    preferredRallyPoint = nearestMine;
                } else {
                    Direction towardsMine = myLoc.directionTo(nearestMine);
                    preferredRallyPoint = myLoc.add(towardsMine).add(towardsMine).add(towardsMine);
                }
            } else {
                preferredRallyPoint = myLoc;
            }
        }

        MapLocation validRallyPoint = findValidFormationSpot(preferredRallyPoint);

        if (!rc.onTheMap(validRallyPoint)) {
            validRallyPoint = findValidFormationSpot(myLoc);
        }


        CommsArray.writeFormationRallyPoint(validRallyPoint);
    }

    Direction getDirectionAwayFromEnemies(RobotInfo[] enemies) {
        if (enemies.length == 0) return null;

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

    MapLocation findValidFormationSpot(MapLocation preferredLoc) throws GameActionException {
        if (isValidFormationCenter(preferredLoc)) {
            return preferredLoc;
        }

        for (int radius = 1; radius <= 3; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dy = -radius; dy <= radius; dy++) {
                    if (Math.abs(dx) != radius && Math.abs(dy) != radius) continue;

                    MapLocation candidate = preferredLoc.translate(dx, dy);
                    if (isValidFormationCenter(candidate)) {
                        return candidate;
                    }
                }
            }
        }

        return preferredLoc;
    }

    boolean isValidFormationCenter(MapLocation center) throws GameActionException {
        if (!rc.onTheMap(center)) return false;

        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                MapLocation tile = center.translate(dx, dy);

                if (!rc.onTheMap(tile)) return false;

                if (MapData.isWall(tile)) return false;

                if (rc.canSenseLocation(tile)) {
                    MapInfo info = rc.senseMapInfo(tile);
                    if (!info.isPassable()) return false;

                    RobotInfo robot = rc.senseRobotAtLocation(tile);
                    if (robot != null) {
                        if (robot.getType() == UnitType.RAT_KING || robot.getType() == UnitType.CAT) {
                            return false;
                        }
                    }
                }
            }
        }

        return true;
    }

    void checkAndClearRallyIfNewRatKingFormed() throws GameActionException {
        MapLocation currentRally = CommsArray.readFormationRallyPoint();
        if (currentRally == null) {
            return;
        }

        // Clear rally if we've hit our max of 2 kings
        if (CommsArray.countLivingRatKings() >= 2) {
            CommsArray.clearFormationRallyPoint();
            Debug.println("[RALLY] 2+ rat kings exist, clearing rally");
            return;
        }

        // Clear rally if health recovered
        int myHealth = rc.getHealth();
        if (myHealth > Constants.RAT_KING_FORMATION_RALLY_HP + 50) {
            CommsArray.clearFormationRallyPoint();
            Debug.println("[RALLY] Health recovered, clearing rally");
            return;
        }

        // Clear rally if too dangerous
        if (rc.canSenseLocation(currentRally)) {
            RobotInfo[] enemiesAtRally = rc.senseNearbyRobots(currentRally, 8, opponent);
            if (enemiesAtRally.length > 5) {
                CommsArray.clearFormationRallyPoint();
                Debug.println("[RALLY] Rally point too dangerous, clearing");
            }
        }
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
