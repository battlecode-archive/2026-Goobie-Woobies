package v14_Pessi;

public class Constants {
    // misc
    public final static int INF = 1000000000;
    public final static int cheeseThresholdToGoTransfer = 100;
    final static int HURT_HP = 40;

    public final static int MOVE_COST_NORMAL = 10; // Movement cost for normal passable tiles
    public final static int MOVE_COST_DIRT = 15; // Movement cost for tiles with dirt

    // exploring
    public final static int EXPLORE_MIN_DISTANCE_SQ = 90; // Minimum distance squared away for new explore target
    public final static int DENSE_EXPLORE_START_RADIUS_SQ = 120; // Starting radius squared for dense exploration
    public final static int DENSE_EXPLORE_END_RADIUS_SQ = 170; // Ending radius squared for dense exploration at max
    public final static int CHEESE_MINE_BLACKLIST_COOLDOWN = (Robot.W + Robot.H) / 4;

    /*
     * For semi-persistent map storage. When staleness exceeds these values, data is
     * considered too old and ignored/removed
     */

    public final static int STALE_DIRT_MAX = 100;

    public final static int STALE_BABY_RAT_BASE = 2;
    // each 100 cheese guaranteed adds 1 turn of extra cooldown, so they can stay
    // stale for longer
    public final static int STALE_BABY_RAT_CHEESE_PER_TURN = 100;

    public final static int STALE_RAT_KING_MAX = 20;

    public final static int STALE_CAT_MAX = 5;
}
