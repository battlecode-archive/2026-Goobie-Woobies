package v02_Colt;

public class Constants {
    // misc
    public final static int INF = 1000000000;
    public final static int cheeseThresholdToGoTransfer = 100; // Threshold of cheese to collect before returning to

    // scores for bugnav (chose these randomly idrk)
    public final static int MOVE_COST_NORMAL = 10; // Movement cost for normal passable tiles
    public final static int MOVE_COST_DIRT = 15; // Movement cost for tiles with dirt

    // exploring
    public final static int EXPLORE_MIN_DISTANCE_SQ = 90; // Minimum distance squared away for new explore target
    public final static int DENSE_EXPLORE_START_RADIUS_SQ = 120; // Starting radius squared for dense exploration
    public final static int DENSE_EXPLORE_END_RADIUS_SQ = 170; // Ending radius squared for dense exploration at max


    /* For semi-persistent map storage. When staleness exceeds these values, data is considered too old and ignored/removed */

    public final static int STALE_DIRT_MAX = 100;

    public final static int STALE_BABY_RAT_BASE = 2;
    // each 100 cheese guaranteed adds 1 turn of extra cooldown, so they can stay stale for longer
    public final static int STALE_BABY_RAT_CHEESE_PER_TURN = 100;

    // rat kings fat ash and maybe slower and more valuable to track so let them be stale longer
    public final static int STALE_RAT_KING_MAX = 20;

    public final static int STALE_CAT_MAX = 5;
}