package v31_GoopeyDaMenace;

import battlecode.common.*;

public class AttackManager {
    static void attack() throws GameActionException {
        if (!Robot.rc.isActionReady())
            return;

        RobotInfo target = null;
        MapLocation targetLoc = null;
        int myHealth = Robot.rc.getHealth();
        int rawCheese = Robot.rc.getRawCheese();

        int attackRadius = GameConstants.ATTACK_DISTANCE_SQUARED;
        if (Robot.rc.getType().isRatKingType())
            attackRadius = GameConstants.RAT_KING_ATTACK_DISTANCE_SQUARED;
        RobotInfo[] robots = Robot.rc.senseNearbyRobots(attackRadius);

        for (RobotInfo r : robots) {
            if (r.getTeam() == Robot.team)
                continue;

            if (r.getType().isRatKingType()) {
                MapLocation loc = getAttackableLocationNear(r.getLocation());
                if (loc == null)
                    continue;

                if (myHealth <= Constants.USE_ALL_CHEESE_THRESHOLD) {
                    if (rawCheese >= TrapType.RAT_TRAP.buildCost && rawCheese < TrapType.RAT_TRAP.buildCost * 2 && Robot.rc.canPlaceRatTrap(loc)) {
                        Robot.rc.placeRatTrap(loc);
                    } else {
                        Robot.rc.attack(loc, rawCheese);
                    }
                } else {
                    Robot.rc.attack(loc);
                }
                return;
            }

            if (r.getType().isCatType()) {
                MapLocation catLoc = getAttackableCatLocation(r.location);
                if (catLoc == null)
                    continue;
                Debug.addIndicatorString(String.format("WE ATTACKIN A CAT AT (%d, %d)", catLoc.x, catLoc.y));
            } else if (!Robot.rc.canAttack(r.getLocation()))
                continue;

            target = compare(target, r);
            if (target.equals(r) && r.getType().isCatType()) {
                targetLoc = getAttackableCatLocation(r.location);
            } else {
                targetLoc = target.location;
            }
        }

        if (target == null)
            return;

        if (Robot.rc.canTurn())
            Robot.rc.turn(Robot.rc.getLocation().directionTo(targetLoc));

        if (target.getHealth() == Robot.rc.getHealth()) {
            Robot.rc.attack(targetLoc, 1);
            return;
        }

        if (!target.getType().isCatType() && myHealth <= Constants.USE_ALL_CHEESE_THRESHOLD) {
//            if (rawCheese < TrapType.RAT_TRAP.buildCost || rawCheese >= TrapType.RAT_TRAP.buildCost * 2 || !TrapManager.fuzzyPlaceRatTrap(targetLoc))
            if (!(rawCheese >= TrapType.RAT_TRAP.buildCost && TrapManager.fuzzyPlaceRatTrap(targetLoc)))
                Robot.rc.attack(targetLoc, rawCheese);
        } else if (!target.getType().isCatType() || !TrapManager.fuzzyPlaceCatTrap(targetLoc))
            Robot.rc.attack(targetLoc);
    }

    static RobotInfo compare(RobotInfo A, RobotInfo B) {
        if (A == null)
            return B;
        if (B == null)
            return A;
        if (A.getHealth() < B.getHealth())
            return A;
        return B;
    }

    static MapLocation getAttackableLocationNear(MapLocation loc) {
        if (Robot.rc.canAttack(loc))
            return loc;

        for (Direction d : Robot.DIRECTIONS) {
            MapLocation adj = loc.add(d);
            if (Robot.rc.canAttack(adj)) {
                return adj;
            }
        }
        return null;
    }

    static MapLocation getAttackableCatLocation(MapLocation catLoc) {
        if (Robot.rc.canAttack(catLoc))
            return catLoc;

        MapLocation newLoc = catLoc.add(Direction.NORTH);
        if (Robot.rc.canAttack(newLoc))
            return newLoc;

        newLoc = catLoc.add(Direction.EAST);
        if (Robot.rc.canAttack(newLoc))
            return newLoc;

        newLoc = catLoc.add(Direction.NORTHEAST);
        if (Robot.rc.canAttack(newLoc))
            return newLoc;

        return null;
    }
}
