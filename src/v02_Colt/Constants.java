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
    // round (approx 10 tiles)

    // kiting
    public final static int KITE_SAFE_DISTANCE_MIN = 10; // Stay just outside cat scratch range
    public final static int KITE_SAFE_DISTANCE_MAX = 20; // Don't get too far or cat loses vision
    public final static int KITE_MAX_CHEESE = 100; // Don't kite if carrying more cheese than this
    public final static int KITE_THREAT_DISTANCE = 20; // Distance at which a cat is considered a threat (matches vision range)

    // kiting strategy thresholds
    public final static int KITE_KING_PROTECTION_RANGE = 50; // Start protecting king at this range
    public final static int KITE_ALLY_CLUSTER_THRESHOLD = 3; // Number of allies to consider a cluster
    public final static int KITE_ALLY_CLUSTER_RANGE = 20; // Range to check for ally clusters
    public final static int KITE_AGGRESSIVE_RANGE = 100; // Range from enemy king to kite aggressively

    // squeaking to attract cats
    public final static int SQUEAK_DETECTION_RADIUS_SQ = 16; // Cats can hear squeaks from sqrt(16) = 4 units
    public final static int CAT_VISION_RADIUS_SQ = 17; // Cat vision is sqrt(17) ≈ 4.12 units
    public final static int KITE_SQUEAK_MIN_DISTANCE = 12; // Only squeak if cat is at least this far (safety margin)
    public final static int KITE_SQUEAK_MAX_DISTANCE = 18; // Only squeak if cat is closer than this (attraction range)
}

