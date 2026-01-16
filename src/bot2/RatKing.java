package bot2;

import battlecode.common.*;

public class RatKing extends Robot {
    int estimatedMinRats;
    int estimatedMaxRats;

    RatKing(RobotController rc) throws GameActionException {
        super(rc);
        rkManager.getMyIndex();
        SpawnManager.doDirs();
    }

    @Override
    void startTurn() throws GameActionException {
        Comms.readSqueaks();
        Debug.addIndicatorString("Global Cheese: " + rc.getGlobalCheese());
        calculateRatCountRange();
        MapData.updateClosestMine();
    }

    @Override
    void runTurn() throws GameActionException {
        tryBuild();
        move();
        trySpawn();
    }

    @Override
    void endTurn() throws GameActionException {
        AttackManager.attack();
        rkManager.writeLocation();
    }

    void trySpawn() throws GameActionException {
        if (estimatedMaxRats > Constants.MAX_RAT_SPAWNS)
            return;
        // BuildManager.tryBuildRatAround();
        SpawnManager.spawn();
    }

    void move() throws GameActionException {
        if (!rc.isMovementReady())
            return;
        MapLocation target = getTarget();
        pathfinding.moveTo(target);
    }

    MapLocation getTarget() throws GameActionException {
        if (MapData.closestMine != null) {
            return MapData.closestMine;
        }
        return Robot.centerLoc;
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

        if (rc.canMove(dir.opposite()))
            rc.move(dir.opposite());
    }

    void calculateRatCountRange() {
        int currentCost = rc.getCurrentRatCost();
        int costIncrement = (currentCost - 10) / 10;
        estimatedMinRats = costIncrement * 4;
        estimatedMaxRats = estimatedMinRats + 3;
    }
}
