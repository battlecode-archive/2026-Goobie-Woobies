package v04_CatKite;

public class Constants {
    public final static int INF = 1000000000;
    public final static int cheeseThresholdToGoTransfer = 50; // Threshold of cheese to collect before returning to
    // rat king

    public final static int MOVE_COST_NORMAL = 10; // Movement cost for normal passable tiles
    public final static int MOVE_COST_DIRT = 15; // Movement cost for tiles with dirt

    // Kiting constants
    public final static int KITE_SAFE_DISTANCE_MIN = 10; // Stay just outside cat scratch range
    public final static int KITE_SAFE_DISTANCE_MAX = 20; // Don't get too far or cat loses vision
    public final static int KITE_MAX_CHEESE = 100; // Don't kite if carrying more cheese than this
    public final static int KITE_THREAT_DISTANCE = 20; // Distance at which a cat is considered a threat
}
