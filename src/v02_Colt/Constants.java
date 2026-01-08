package v02_Colt;

public class Constants {
    // misc
    public final static int INF = 1000000000;
    public final static int cheeseThresholdToGoTransfer = 50; // Threshold of cheese to collect before returning to

    // scores for bugnav
    public final static int MOVE_COST_NORMAL = 10; // Movement cost for normal passable tiles
    public final static int MOVE_COST_DIRT = 15; // Movement cost for tiles with dirt

    // exploring
    public final static int EXPLORE_MIN_DISTANCE_SQ = 90; // Minimum distance squared for new explore targets
    public final static int DENSE_EXPLORE_START_RADIUS_SQ = 120; // Starting radius squared for dense exploration
    // (approx 4 tiles)
    public final static int DENSE_EXPLORE_END_RADIUS_SQ = 170; // Ending radius squared for dense exploration at max
    // round (approx 10 tiles)
}