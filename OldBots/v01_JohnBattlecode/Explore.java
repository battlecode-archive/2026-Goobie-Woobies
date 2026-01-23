package v01_JohnBattlecode;


public class Explore {
    MapData mapData;

    public Explore(Robot robot) {
        mapData = new MapData(robot.rc, robot.W, robot.H);
    }
}
