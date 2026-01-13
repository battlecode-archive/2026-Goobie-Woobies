package v08_BurnoutIHardlyKnowHer.Movement;

import battlecode.common.MapInfo;
import battlecode.common.MapLocation;
import battlecode.common.RobotController;
import v08_BurnoutIHardlyKnowHer.Debug;

import java.util.Arrays;

public class Pathfind {

    // Constants
    static final long TOP_LEFT = 0b1000000000000000000000000000000000000000000000000000000000000000L;
    static final long TOP_RIGHT = 0b0000000100000000000000000000000000000000000000000000000000000000L;
    static final long BOTTOM_LEFT = 0b0000000000000000000000000000000000000000000000000000000010000000L;
    static final long BOTTOM_RIGHT = 0b0000000000000000000000000000000000000000000000000000000000000001L;

    static final long TOP_EDGE = 0b1111111100000000000000000000000000000000000000000000000000000000L;
    static final long BOTTOM_EDGE = 0b0000000000000000000000000000000000000000000000000000000011111111L;
    static final long LEFT_EDGE = 0b1000000010000000100000001000000010000000100000001000000010000000L;
    static final long RIGHT_EDGE = 0b0000000100000001000000010000000100000001000000010000000100000001L;

    private RobotController rc;

    private static final long[][] MAP = new long[][]
        {{1, 1, 1, 0, 1, 1, 1, 1},
            {1, 1, 1, 0, 1, 1, 1, 1},
            {1, 1, 1, 0, 1, 1, 1, 1},
            {1, 1, 1, 0, 1, 1, 1, 1},
            {1, 1, 1, 0, 1, 1, 1, 1},
            {1, 1, 1, 0, 0, 0, 0, 1},
            {1, 1, 1, 1, 1, 1, 1, 1},
            {1, 1, 1, 1, 1, 1, 1, 1}};

    private static final long[][] MAP2 = new long[][]
        {{1, 1, 1, 0, 1, 1, 1, 1, 1, 0},
            {1, 1, 1, 0, 1, 1, 1, 1, 1, 1},
            {1, 1, 1, 0, 1, 1, 1, 1, 1, 0},
            {1, 1, 1, 0, 1, 1, 1, 1, 1, 1},
            {1, 1, 1, 0, 1, 1, 1, 1, 1, 0},
            {1, 1, 1, 0, 0, 0, 0, 1, 1, 1},
            {1, 1, 1, 1, 1, 1, 1, 1, 1, 0},
            {1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
            {1, 0, 0, 0, 0, 0, 0, 0, 0, 1},
            {1, 1, 1, 1, 1, 1, 1, 1, 1, 1}};

    private final long[][] currentMap;

    public Pathfind(int mapWidth, int mapHeight) {
        int columns = (int) Math.ceil(mapWidth / 8.0);
        int rows = (int) Math.ceil(mapHeight / 8.0);
        this.currentMap = new long[columns][rows];
        for (long[] row : this.currentMap) {
            Arrays.fill(row, 0b1111111111111111111111111111111111111111111111111111111111111111L);
        }
    }

    // ***********************************
    // ******** Utility Functions ********
    // ***********************************

    // Pad map to multiples of 8 and return longs where each long encodes an 8x8 block
    public static long[][] map2Longs(int[][] map) {
        int rows = map.length;
        int cols = map[0].length;
        int paddedRows = ((rows + 7) / 8) * 8;
        int paddedCols = ((cols + 7) / 8) * 8;

        int[][] m = new int[paddedRows][paddedCols];
        for (int i = 0; i < rows; i++) {
            System.arraycopy(map[i], 0, m[i], 0, cols);
        }

        int height = paddedRows / 8;
        int width = paddedCols / 8;
        long[][] longs = new long[height][width];
        for (int i = 0; i < height; i++) {
            for (int j = 0; j < width; j++) {
                long val = 0L;
                for (int k = 0; k < 8; k++) {
                    for (int l = 0; l < 8; l++) {
                        val <<= 1;
                        val |= (m[i * 8 + k][j * 8 + l] & 1);
                    }
                }
                longs[i][j] = val;
            }
        }
        return longs;
    }

    // Convert array of longs back to int matrix
    public static int[][] longs2Map(long[][] longs) {
        int h = longs.length;
        int w = longs[0].length;
        int rows = h * 8;
        int cols = w * 8;
        int[][] map = new int[rows][cols];
        for (int i = 0; i < h; i++) {
            for (int j = 0; j < w; j++) {
                long val = longs[i][j];
                for (int k = 7; k >= 0; k--) {
                    for (int l = 7; l >= 0; l--) {
                        map[i * 8 + k][j * 8 + l] = (int) (val & 1L);
                        val >>>= 1;
                    }
                }
            }
        }
        return map;
    }

    public void registerLocations(MapInfo[] infos) {
        for (MapInfo info : infos) {
            MapLocation loc = info.getMapLocation();
            int chunkX = loc.x / 8;
            int chunkY = loc.y / 8;
            int localChunkX = loc.x % 8;
            int localChunkY = loc.y % 8;
            if (info.isPassable()) {
                currentMap[chunkY][chunkX] |= 0b1000000000000000000000000000000000000000000000000000000000000000L >>> localChunkY * 8 + localChunkX;
            } else {
                currentMap[chunkY][chunkX] &= 0b0111111111111111111111111111111111111111111111111111111111111111L >>> localChunkY * 8 + localChunkX;
            }
        }
    }

    public static void printMap(int[][] arr, int[][] passability, int[] start, int[] end) {
        for (int i = 0; i < arr.length; i++) {
            for (int j = 0; j < arr[0].length; j++) {
                if (passability != null && passability.length == arr.length && passability[0].length == arr[0].length && passability[i][j] == 0) {
                    // blocked tile
                    System.out.print("0");
                } else if (end != null && end[0] == i && end[1] == j && arr[i][j] == 0) {
                    System.out.print("E");
                } else if (arr[i][j] != 0) {
                    if (start != null && start[0] == i && start[1] == j) {
                        System.out.print("S");
                    } else {
                        System.out.print("1");
                    }
                } else {
                    System.out.print("0");
                }
            }
            System.out.println();
        }
    }

    public static void printMap(int[][] arr, int[][] passability) {
        printMap(arr, passability, null, null);
    }

    // **********************************
    // ******** Pathfinding Code ********
    // **********************************

    // Convolve a long map with 3x3 kernel
    private long convolve(long map) {
        long leftMask = 0b1111111011111110111111101111111011111110111111101111111011111110L; // mask for (map<<1)
        long rightMask = 0b0111111101111111011111110111111101111111011111110111111101111111L; // mask for (map>>1)
        long h_shift = (((map << 1) & leftMask) | ((map >>> 1) & rightMask)) | map;
        return h_shift | (h_shift >>> 8) | (h_shift << 8);
    }

    private long bitmask(long paths, long passability) {
        return paths & passability;
    }

    // helpers for encoding coordinates into a single code
    private int toCode(int y, int x) {
        return y * 10 + x;
    }

    private int[] fromCode(int code) {
        return new int[]{code / 10, code % 10};
    }

    // Pathfinding using single 8x8 long
    public Long bfPathfind(long longMap, int[] start, int[] end, int maxSteps, boolean printPath) throws InterruptedException {
        int startIndex = start[0] * 8 + start[1];
        int endIndex = end[0] * 8 + end[1];
        if (((longMap << startIndex) & TOP_LEFT) == 0 || ((longMap << endIndex) & TOP_LEFT) == 0) {
            if (printPath) Debug.println("Invalid start or end point");
            return null;
        }

        long paths = TOP_LEFT >>> startIndex;

        if (printPath) {
            printMap(longs2Map(new long[][]{{paths}}), longs2Map(new long[][]{{longMap}}), start, end);
//            // thread.sleep(1000);
            Debug.println("\n---------------------------");
        }

        for (int i = 0; i < maxSteps; i++) {
            paths = bitmask(convolve(paths), longMap);
            if (printPath) {
                printMap(longs2Map(new long[][]{{paths}}), longs2Map(new long[][]{{longMap}}), start, end);
//                // thread.sleep(1000);
                Debug.println("\n---------------------------");
            }
            if (((paths << endIndex) & TOP_LEFT) != 0) return paths;
        }
        return paths;
    }

    // Pathfinding using 2D array of longs
    public long[][][] bfPathfind(long[][] longsMap, int[] start, int[] end, int maxSteps, boolean printPath) throws InterruptedException {
        int startLongY = start[0] / 8;
        int startLongX = start[1] / 8;
        long startingLong = longsMap[startLongY][startLongX];

        int endLongY = end[0] / 8;
        int endLongX = end[1] / 8;
        long endingLong = longsMap[endLongY][endLongX];

        int localStartY = start[0] % 8;
        int localStartX = start[1] % 8;
        int localEndY = end[0] % 8;
        int localEndX = end[1] % 8;

        int startBitIndex = localStartY * 8 + localStartX;
        int endBitIndex = localEndY * 8 + localEndX;

        if (((startingLong << startBitIndex) & TOP_LEFT) == 0 || ((endingLong << endBitIndex) & TOP_LEFT) == 0) {
            if (printPath) Debug.println("Invalid start or end point");
            return null;
        }

        int H = longsMap.length;
        int W = longsMap[0].length;
        long[][][] paths = new long[maxSteps + 1][H][W];
        paths[0][startLongY][startLongX] = TOP_LEFT >>> startBitIndex;

        if (printPath) {
            printMap(longs2Map(paths[0]), longs2Map(longsMap), start, end);
//            // thread.sleep(1000);
            Debug.println("\n---------------------------");
        }

        java.util.ArrayList<Integer> convList = new java.util.ArrayList<>();
        convList.add(toCode(startLongY, startLongX));

        for (int step = 0; step < maxSteps; step++) {
            for (int idx = 0; idx < convList.size(); idx++) {
                int code = convList.get(idx);
                int[] yx = fromCode(code);
                int y = yx[0];
                int x = yx[1];

                paths[step + 1][y][x] = convolve(paths[step][y][x]);

                // up
                if (y > 0) {
                    int upCode = toCode(y - 1, x);
                    if (convList.contains(upCode)) {
                        paths[step + 1][y][x] |= (paths[step][y - 1][x] << 56) & TOP_EDGE;
                    } else if ((paths[step][y][x] & TOP_EDGE) != 0) {
                        convList.add(upCode);
                        paths[step + 1][y - 1][x] |= (paths[step][y][x] << 56) & TOP_EDGE;
                    }
                }

                // down
                if (y < H - 1) {
                    int downCode = toCode(y + 1, x);
                    if (convList.contains(downCode)) {
                        paths[step + 1][y][x] |= (paths[step][y + 1][x] >>> 56) & BOTTOM_EDGE;
                    } else if ((paths[step][y][x] & BOTTOM_EDGE) != 0) {
                        convList.add(downCode);
                        paths[step + 1][y + 1][x] |= (paths[step][y][x] >>> 56) & BOTTOM_EDGE;
                    }
                }

                // left
                if (x > 0) {
                    int leftCode = toCode(y, x - 1);
                    if (convList.contains(leftCode)) {
                        paths[step + 1][y][x] |= (paths[step][y][x - 1] << 7) & LEFT_EDGE;
                    } else if ((paths[step][y][x] & LEFT_EDGE) != 0) {
                        convList.add(leftCode);
                        paths[step + 1][y][x - 1] |= (paths[step][y][x] << 7) & LEFT_EDGE;
                    }
                }

                // right
                if (x < W - 1) {
                    int rightCode = toCode(y, x + 1);
                    if (convList.contains(rightCode)) {
                        paths[step + 1][y][x] |= (paths[step][y][x + 1] >>> 7) & RIGHT_EDGE;
                    } else if ((paths[step][y][x] & RIGHT_EDGE) != 0) {
                        convList.add(rightCode);
                        paths[step + 1][y][x + 1] |= (paths[step][y][x] >>> 7) & RIGHT_EDGE;
                    }
                }

                // apply passability mask for this long
                paths[step + 1][y][x] = bitmask(paths[step + 1][y][x], longsMap[y][x]);
            }

            if (printPath) {
                // clear screen
                System.out.print("\033[2J\033[H");
                printMap(longs2Map(paths[step + 1]), longs2Map(longsMap), start, end);
//                // thread.sleep(1000);
            }

            if (((paths[step + 1][endLongY][endLongX] << endBitIndex) & TOP_LEFT) != 0) {
                return paths;
            }
        }
        return paths;
    }


}