package v01_JohnBattlecode;

import battlecode.common.RobotController;

public class Explore {
    MapData mapData;

    RobotController rc;

    Explore() {
        this.rc = Robot.rc;
        mapData = new MapData();
    }
}
