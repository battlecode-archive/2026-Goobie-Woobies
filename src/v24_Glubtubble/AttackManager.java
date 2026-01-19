package v24_Glubtubble;

import battlecode.common.*;

public class AttackManager {
    static void attack() throws GameActionException {
        if (!Robot.rc.isActionReady())
            return;

        RobotInfo target = null;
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

                Robot.rc.attack(loc);
                return;
            }

            if (!Robot.rc.canAttack(r.getLocation()))
                continue;

            target = compare(target, r);
        }

        if (target == null)
            return;

        if (Robot.rc.canTurn())
            Robot.rc.turn(Robot.rc.getLocation().directionTo(target.getLocation()));

        if (target.getHealth() == Robot.rc.getHealth()) {
            Robot.rc.attack(target.getLocation(), 1);
            return;
        }
        Robot.rc.attack(target.getLocation());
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
}
