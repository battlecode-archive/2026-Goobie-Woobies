package EXPERIMENTAL_v35_Pathfinder;

import java.util.Arrays;

import EXPERIMENTAL_v35_Pathfinder.Fast.FastIntSet;
import battlecode.common.Clock;
import battlecode.common.Direction;
import battlecode.common.GameActionException;
import battlecode.common.MapLocation;

public class BFS {
    // Constants
    private static final long TOP_LEFT      = 0b1000000000000000000000000000000000000000000000000000000000000000L;
    private static final long TOP_RIGHT     = 0b0000000100000000000000000000000000000000000000000000000000000000L;
    private static final long BOTTOM_LEFT   = 0b0000000000000000000000000000000000000000000000000000000010000000L;
    private static final long BOTTOM_RIGHT  = 0b0000000000000000000000000000000000000000000000000000000000000001L;

    private static final long TOP_EDGE      = 0b1111111100000000000000000000000000000000000000000000000000000000L;
    private static final long BOTTOM_EDGE   = 0b0000000000000000000000000000000000000000000000000000000011111111L;
    private static final long LEFT_EDGE     = 0b1000000010000000100000001000000010000000100000001000000010000000L;
    private static final long RIGHT_EDGE    = 0b0000000100000001000000010000000100000001000000010000000100000001L;

    public static long[] map;

    public static int W;
    public static int H;

    private static int[][] testmap = new int[][] {
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1},
      {1, 1, 1, 1, 0, 1, 1, 1, 1, 0, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 0, 1, 1, 1, 1, 1, 0, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 0, 1, 1, 1, 1, 0, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {1, 1, 1, 1, 1, 1, 1, 1, 1, 0, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
      {0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
    };
    
    public static void init() throws GameActionException {
        W = (int)Math.ceil(Robot.W / 8.0);
        H = (int)Math.ceil(Robot.H / 8.0);
        map = new long[W * H];
        Arrays.fill(map, 0b1111111111111111111111111111111111111111111111111111111111111111L);
        Direction[] dirs = BFS.bfPathfind(map2Longs(testmap), new MapLocation(0, 30), new MapLocation(0, 0), 51);
        if (dirs != null) {
            for (Direction dir : dirs) {
                System.out.println("DIRECTION: " + dir);
            }
        }
        Robot.rc.resign();
    }

    public static void printMap(int[][] arr, int[][] passability, MapLocation start, MapLocation end) {
        for (int i = 0; i < arr.length; i++) {
            for (int j = 0; j < arr[0].length; j++) {
                if (passability != null && passability.length == arr.length && passability[0].length == arr[0].length && passability[i][j] == 0) {
                    // blocked tile
                    System.out.print("0");
                } else if (end != null && end.y == i && end.x == j && arr[i][j] == 0) {
                    System.out.print("E");
                } else if (arr[i][j] != 0) {
                    if (start != null && start.y == i && start.x == j) {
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

    // **********************************
    // ******** Pathfinding Code ********
    // **********************************

    // Pathfinding using 1D array of longs
    public static Direction[] bfPathfind(long[][] longsMap, MapLocation start, MapLocation end, int maxSteps) throws GameActionException {
        Debug.printBytecode("BEFORE PATHFINDING", 3);
        if (end == null)
            return null;
        int startLongY = start.y / 8;
        int startLongX = start.x / 8;
        long startingLong = longsMap[startLongY][startLongX];

        int endLongY = end.y / 8;
        int endLongX = end.x / 8;
        long endingLong = longsMap[endLongY][endLongX];

        int localStartY = start.y % 8;
        int localStartX = start.x % 8;
        int localEndY = end.y % 8;
        int localEndX = end.x % 8;

        int startBitIndex = localStartY * 8 + localStartX;
        int endBitIndex = localEndY * 8 + localEndX;

        if (((startingLong << startBitIndex) & TOP_LEFT) == 0 || ((endingLong << endBitIndex) & TOP_LEFT) == 0) {
            return null;
        }

        int h = longsMap.length;
        int w = longsMap[0].length;

        long[][][] paths = new long[maxSteps + 1][h][w];
        paths[0][startLongY][startLongX] = TOP_LEFT >>> startBitIndex;

        boolean[][] expanded = new boolean[h][w];
        expanded[startLongY][startLongX] = true;
        int[] convList = new int[h * w];
        FastIntSet convSet = new FastIntSet();
        int convListIdx = 0;
        convList[convListIdx] = (startLongY << 8) | startLongX;
        convSet.add(convList[convListIdx++]);

        int avg = 0;
        int convs = 0;

        for (int step = 0; step < maxSteps; step++) {
            for (int idx = 0; idx < convListIdx; idx++) {
                ++convs;
                int bc = Clock.getBytecodesLeft();
                // 12 Bytecode
                int y = convList[idx] >>> 8;
                int x = convList[idx] & 0xFF;
                long l = paths[step][y][x];

                long hShift = (((l << 1) & 0b1111111011111110111111101111111011111110111111101111111011111110L) | ((l >>> 1) & 0b0111111101111111011111110111111101111111011111110111111101111111L)) | l;
                paths[step + 1][y][x] = hShift | (hShift >>> 8) | (hShift << 8);

                // up
                if (y > 0) {
                    int upCode = ((y - 1) << 8) | x;
                    if (convSet.contains(upCode)) {
                        paths[step + 1][y][x] |= (paths[step][y - 1][x] << 56) & TOP_EDGE;
                    } else if ((paths[step][y][x] & TOP_EDGE) != 0) {
                        convList[convListIdx++] = upCode;
                        convSet.add(upCode);
                        paths[step + 1][y - 1][x] |= (paths[step][y][x] << 56) & TOP_EDGE;
                    }
                }

                // down
                if (y < h - 1) {
                    int downCode = ((y + 1) << 8) | x;
                    if (convSet.contains(downCode)) {
                        paths[step + 1][y][x] |= (paths[step][y + 1][x] >>> 56) & BOTTOM_EDGE;
                    } else if ((paths[step][y][x] & BOTTOM_EDGE) != 0) {
                        convList[convListIdx++] = downCode;
                        convSet.add(downCode);
                        paths[step + 1][y + 1][x] |= (paths[step][y][x] >>> 56) & BOTTOM_EDGE;
                    }
                }

                // left
                if (x > 0) {
                    int leftCode = (y << 8) | (x - 1);
                    if (convSet.contains(leftCode)) {
                        paths[step + 1][y][x] |= (paths[step][y][x - 1] << 7) & LEFT_EDGE;
                    } else if ((paths[step][y][x] & LEFT_EDGE) != 0) {
                        convList[convListIdx++] = leftCode;
                        convSet.add(leftCode);
                        paths[step + 1][y][x - 1] |= (paths[step][y][x] << 7) & LEFT_EDGE;
                    }
                }

                // right
                if (x < w - 1) {
                    int rightCode = (y << 8) | (x + 1);
                    if (convSet.contains(rightCode)) {
                        paths[step + 1][y][x] |= (paths[step][y][x + 1] >>> 7) & RIGHT_EDGE;
                    } else if ((paths[step][y][x] & RIGHT_EDGE) != 0) {
                        convList[convListIdx++] = rightCode;
                        convSet.add(rightCode);
                        paths[step + 1][y][x + 1] |= (paths[step][y][x] >>> 7) & RIGHT_EDGE;
                    }
                }

                // apply passability mask for this long
                paths[step + 1][y][x] = paths[step + 1][y][x] & longsMap[y][x];

                int diff = bc - Clock.getBytecodesLeft();
                System.out.println(diff);
                avg += diff;
                System.out.println("Current average: " + avg);
                if (Clock.getBytecodesLeft() < 500) Clock.yield();
            }

            if (((paths[step + 1][endLongY][endLongX] << endBitIndex) & TOP_LEFT) != 0) {
                Direction[] dirs = Direction.values();
                // Reconstruct path
                Direction[] directions = new Direction[step + 1];
                int directionsIdx = step;
                MapLocation current = end;
                int currentStep = step + 1;
                while (currentStep > 0) {
                    int prevStep = currentStep - 1;
                    boolean found = false;
                    for (Direction dir : dirs) {
                        if (dir == Direction.CENTER) continue;
                        MapLocation prevLoc = current.add(dir);
                        int prevY = prevLoc.y;
                        int prevX = prevLoc.x;
                        int prevLongY = prevY / 8;
                        int prevLongX = prevX / 8;

                        int prevBitIndex = (prevY % 8) * 8 + (prevX % 8);
                        if (prevLongY >= 0 && prevLongY < h && prevLongX >= 0 && prevLongX < w &&
                            ((paths[prevStep][prevLongY][prevLongX] << prevBitIndex) & TOP_LEFT) != 0) {
                            directions[directionsIdx--] = dir;
                            current = prevLoc;
                            currentStep = prevStep;
                            found = true;
                            break;
                        }
                    }
                    if (!found) {
                        System.out.println("Average: " + (avg / convs) + " for " + convs + " convolution iterations.");
                        Debug.printBytecode("AFTER PATHFINDING", 3);
                        return null;
                    }
                }
                System.out.println("Average: " + (avg / convs) + " for " + convs + " convolution iterations.");
                Debug.printBytecode("AFTER PATHFINDING", 3);
                return directions;
            }
        }
        System.out.println("Average: " + (avg / convs) + " for " + convs + " convolution iterations.");
        Debug.printBytecode("AFTER PATHFINDING", 3);
        return null;
    }

    public static void main(String[] args) throws GameActionException {
        Direction[] dirs = BFS.bfPathfind(map2Longs(testmap), new MapLocation(0, 30), new MapLocation(0, 0), 51);
        if (dirs != null) {
            for (Direction dir : dirs) {
                System.out.println("DIRECTION: " + dir);
            }
        }
    }
}