// shamelesslyer copied from https://github.com/chenyx512/battlecode25-gonewhalin/blob/main/src/bot1/Debug.java
package v02_Colt;

import battlecode.common.*;

public class Debug {
    static final boolean VERBOSE = true;
    public static final boolean FAIL_FAST = true; // turn this off for uploads prob
    public static final boolean INFO = true;
    public static final boolean INDICATORS = true;
    public static final boolean PATHING = true;
    public static final boolean MICRO = true;
    public static final boolean MAP_DATA = false;
    public static final boolean CHECK_BYTECODE = false;

    // Bytecode profiling: set to a specific bot ID to enable profiling for that bot only, or -1 to disable
    public static final int BYTECODE_PROFILING_BOT_ID = 10865;

    private static StringBuilder sb;
    private static int startRound = -1;
    private static int bytecodeProfilingDepth = 0; // Track nesting level for indentation

    static void init() {
        sb = new StringBuilder();
    }

    /**
     * Starts bytecode checking by storing the current round number.
     * Should be called at the start of each turn.
     */
    public static void startBytecodeCheck() {
        if (CHECK_BYTECODE && RobotPlayer.rc != null) {
            startRound = RobotPlayer.rc.getRoundNum();
        }
    }

    /**
     * Checks if bytecode was exceeded by comparing round numbers.
     * If round number changed during the turn, we exceeded bytecode and should resign.
     * Should be called at the end of each turn.
     */
    public static void checkBytecode() throws GameActionException {
        if (CHECK_BYTECODE && RobotPlayer.rc != null && startRound != -1) {
            int endRound = RobotPlayer.rc.getRoundNum();
            if (startRound != endRound) {
                String errorMsg = String.format(
                    "BYTECODE EXCEEDED! Robot ID: %d, Start Round: %d, End Round: %d, Turn Count: %d",
                    RobotPlayer.rc.getID(), startRound, endRound, Robot.turnCount
                );
                System.out.println(errorMsg);
                System.err.println(errorMsg);
                RobotPlayer.rc.resign();
                throw new IllegalStateException(errorMsg);
            }
        }
    }

    static void flush() {
        if (RobotPlayer.rc != null) {
            RobotPlayer.rc.setIndicatorString(sb.toString());
        }
        sb = new StringBuilder();
    }

    public static void addIndicatorString(boolean cond, String s) {
        if (VERBOSE && cond) {
            sb.append(s);
            sb.append(", ");
        }
    }

    public static void addIndicatorString(String s) {
        Debug.addIndicatorString(Debug.INFO, s);
    }

    public static void failFast(GameActionException ex) {
        throw new IllegalStateException(ex);
    }

    public static void failFast(String message) {
        throw new IllegalStateException(message);
    }

    public static void betterAssert(boolean cond, String msg) {
        if (!cond) {
            failFast(msg);
        }
    }

    public static void println(boolean cond, String s) {
        if (VERBOSE && cond) {
            System.out.println(s);
        }
    }

    public static void println(boolean cond, String s, int id) {
        if (VERBOSE && cond && (id < 0 || (RobotPlayer.rc != null && RobotPlayer.rc.getID() == id))) {
            System.out.println(s);
        }
    }

    public static void println(String s) {
        Debug.println(Debug.INFO, s);
    }

    public static void println(String s, int id) {
        Debug.println(Debug.INFO, s, id);
    }

    public static void print(boolean cond, String s) {
        if (VERBOSE && cond) {
            System.out.print(s);
        }
    }

    public static void setIndicatorDot(boolean cond, MapLocation loc, int r, int g, int b) throws GameActionException {
        if (VERBOSE && INDICATORS && cond && loc != null && RobotPlayer.rc != null) {
            RobotPlayer.rc.setIndicatorDot(loc, r, g, b);
        }
    }

    public static void setIndicatorLine(boolean cond, MapLocation startLoc, MapLocation endLoc, int r, int g, int b) throws GameActionException {
        if (VERBOSE && INDICATORS && cond && startLoc != null && endLoc != null && RobotPlayer.rc != null) {
            RobotPlayer.rc.setIndicatorLine(startLoc, endLoc, r, g, b);
        }
    }

    public static void setIndicatorDot(MapLocation loc, int r, int g, int b) throws GameActionException {
        setIndicatorDot(INDICATORS, loc, r, g, b);
    }

    public static void setIndicatorLine(MapLocation startLoc, MapLocation endLoc, int r, int g, int b) throws GameActionException {
        setIndicatorLine(INDICATORS, startLoc, endLoc, r, g, b);
    }

    /**
     * Prints bytecode count before an operation.
     * Only prints if BYTECODE_PROFILING_BOT_ID matches the current robot's ID.
     * Includes indentation based on call depth.
     *
     * @param label The label for this profiling point
     */
    public static void bytecodeBefore(String label) {
        if (BYTECODE_PROFILING_BOT_ID >= 0 && RobotPlayer.rc != null && RobotPlayer.rc.getID() == BYTECODE_PROFILING_BOT_ID) {
            StringBuilder indent = new StringBuilder();
            for (int i = 0; i < bytecodeProfilingDepth; i++) {
                indent.append("    "); // 4 spaces per level
            }
            System.out.println(indent + "bytecode before " + label + ": " + Clock.getBytecodeNum());
            bytecodeProfilingDepth++;
        }
    }

    /**
     * Prints bytecode count after an operation.
     * Only prints if BYTECODE_PROFILING_BOT_ID matches the current robot's ID.
     * Includes indentation based on call depth.
     *
     * @param label The label for this profiling point
     */
    public static void bytecodeAfter(String label) {
        if (BYTECODE_PROFILING_BOT_ID >= 0 && RobotPlayer.rc != null && RobotPlayer.rc.getID() == BYTECODE_PROFILING_BOT_ID) {
            bytecodeProfilingDepth--;
            if (bytecodeProfilingDepth < 0) {
                bytecodeProfilingDepth = 0; // Safety check
            }
            StringBuilder indent = new StringBuilder();
            for (int i = 0; i < bytecodeProfilingDepth; i++) {
                indent.append("    "); // 4 spaces per level
            }
            System.out.println(indent + "bytecode after " + label + ": " + Clock.getBytecodeNum());
        }
    }
}
