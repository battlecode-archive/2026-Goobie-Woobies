package v01_JohnBattlecode;

import battlecode.common.RobotController;

public class Explore {
    public MapData mapData;

    RobotController rc;

    public Explore() {
        this.rc = Robot.rc;
        mapData = new MapData();
    }
}
