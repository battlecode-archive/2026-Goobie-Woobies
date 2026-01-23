package bot2;

import battlecode.common.*;

public class MovementManager {
    static boolean faceRight = true;

    static boolean canMove(Direction dir) {
        if (!Robot.rc.canMove(dir))
            return false;
        return true;
    }

    static void move(Direction dir) throws GameActionException {
        if (dir == Direction.CENTER)
            return;
        if (Robot.rc.canTurn() && Robot.rc.getDirection() != dir)
            Robot.rc.turn(dir);
        Robot.rc.move(dir);
        MapData.update();
    }

    public static Direction[] getFuzzyDirs(Direction dir) {
        Direction right = dir.rotateRight();
        Direction left = dir.rotateLeft();
        Direction rightRight = right.rotateRight();
        Direction leftLeft = left.rotateLeft();

        return new Direction[] {
                dir,
                right,
                left,
                rightRight,
                leftLeft,
                rightRight.rotateRight(),
                leftLeft.rotateLeft(),
                dir.opposite()
        };
    }
}
