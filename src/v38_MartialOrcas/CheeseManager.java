package v38_MartialOrcas;

import battlecode.common.*;

public class CheeseManager {
    static void tryTransfer() throws GameActionException {
        int amount = Robot.rc.getRawCheese();
        MapLocation me = Robot.rc.getLocation();

        Direction d = BabyRat.closestRatKing.directionTo(me);
        MapLocation l = BabyRat.closestRatKing.add(d);

        if (me.distanceSquaredTo(l) > GameConstants.CHEESE_TRANSFER_RADIUS_SQUARED)
            return;

        if (Robot.rc.canTransferCheese(l, amount)) {
            Robot.rc.transferCheese(l, amount);
            return;
        }
        l = BabyRat.closestRatKing.add(Direction.NORTH);
        if (Robot.rc.canTransferCheese(l, amount)) {
            Robot.rc.transferCheese(l, amount);
            return;
        }
        l = BabyRat.closestRatKing.add(Direction.NORTHEAST);
        if (Robot.rc.canTransferCheese(l, amount)) {
            Robot.rc.transferCheese(l, amount);
            return;
        }
        l = BabyRat.closestRatKing.add(Direction.EAST);
        if (Robot.rc.canTransferCheese(l, amount)) {
            Robot.rc.transferCheese(l, amount);
            return;
        }
        l = BabyRat.closestRatKing.add(Direction.SOUTHEAST);
        if (Robot.rc.canTransferCheese(l, amount)) {
            Robot.rc.transferCheese(l, amount);
            return;
        }
        l = BabyRat.closestRatKing.add(Direction.SOUTH);
        if (Robot.rc.canTransferCheese(l, amount)) {
            Robot.rc.transferCheese(l, amount);
            return;
        }
        l = BabyRat.closestRatKing.add(Direction.SOUTHWEST);
        if (Robot.rc.canTransferCheese(l, amount)) {
            Robot.rc.transferCheese(l, amount);
            return;
        }
        l = BabyRat.closestRatKing.add(Direction.WEST);
        if (Robot.rc.canTransferCheese(l, amount)) {
            Robot.rc.transferCheese(l, amount);
            return;
        }
        l = BabyRat.closestRatKing.add(Direction.NORTHWEST);
        if (Robot.rc.canTransferCheese(l, amount)) {
            Robot.rc.transferCheese(l, amount);
        }
    }

    static void tryGrabCheese() throws GameActionException {
//        if (Robot.rc.getType().isRatKingType() && Robot.rc.getGlobalCheese() >= Constants
//        .RAT_KING_NEED_CHEESE_THRESHOLD) {
//            if (Robot.rc.canPickUpCheese(Robot.rc.getLocation()))
//                Robot.rc.pickUpCheese(Robot.rc.getLocation());
//            return;
//        }

//        MapInfo[] infos = Robot.rc.senseNearbyMapInfos(GameConstants.CHEESE_PICK_UP_RADIUS_SQUARED);
//        for (MapInfo info : infos) {
//            if (info.getCheeseAmount() <= 0)
//                continue;
//
//            if (!Robot.rc.canPickUpCheese(info.getMapLocation()))
//                continue;
//
//            Robot.rc.pickUpCheese(info.getMapLocation());
//        }

        MapLocation me = Robot.rc.getLocation();
        MapLocation loc = me;
        if (Robot.rc.canPickUpCheese(loc))
            Robot.rc.pickUpCheese(loc);
        loc = me.translate(0, 1);
        if (Robot.rc.canPickUpCheese(loc))
            Robot.rc.pickUpCheese(loc);
        loc = me.translate(1, 1);
        if (Robot.rc.canPickUpCheese(loc))
            Robot.rc.pickUpCheese(loc);
        loc = me.translate(1, 0);
        if (Robot.rc.canPickUpCheese(loc))
            Robot.rc.pickUpCheese(loc);
        loc = me.translate(1, -1);
        if (Robot.rc.canPickUpCheese(loc))
            Robot.rc.pickUpCheese(loc);
        loc = me.translate(0, -1);
        if (Robot.rc.canPickUpCheese(loc))
            Robot.rc.pickUpCheese(loc);
        loc = me.translate(-1, -1);
        if (Robot.rc.canPickUpCheese(loc))
            Robot.rc.pickUpCheese(loc);
        loc = me.translate(-1, 0);
        if (Robot.rc.canPickUpCheese(loc))
            Robot.rc.pickUpCheese(loc);
        loc = me.translate(-1, 1);
        if (Robot.rc.canPickUpCheese(loc))
            Robot.rc.pickUpCheese(loc);
    }

    static MapLocation findNearestCheese() {
        MapLocation me = Robot.rc.getLocation();
        MapLocation target = null;
        int minDist = Constants.INF;

        MapInfo[] infos = Robot.rc.senseNearbyMapInfos();
        for (MapInfo info : infos) {
            if (info.getCheeseAmount() <= 0)
                continue;

            MapLocation loc = info.getMapLocation();
            int dist = me.distanceSquaredTo(loc);
            if (target == null || dist < minDist) {
                minDist = dist;
                target = loc;
            }
        }

        return target;
    }
}
