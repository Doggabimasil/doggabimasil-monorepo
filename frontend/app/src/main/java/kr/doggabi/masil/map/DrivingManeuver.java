package kr.doggabi.masil.map;

import java.util.regex.Pattern;

enum DrivingManeuver {
    LEFT, RIGHT, STRAIGHT, U_TURN, ROUNDABOUT, ARRIVAL, UNKNOWN;

    private static final Pattern LEFT_CLOCK = Pattern.compile("왼쪽 [0-9]{1,2}시 방향$");
    private static final Pattern RIGHT_CLOCK = Pattern.compile("오른쪽 [0-9]{1,2}시 방향$");

    static DrivingManeuver from(DirectionsApi.Step step) {
        return switch (step.maneuverType()) {
            case 2, 4, 8, 11, 12, 13, 41, 57, 58, 59, 60, 62, 63, 64, 65, 76, 79, 81 -> LEFT;
            case 3, 5, 14, 15, 16, 42, 66, 67, 68, 69, 71, 72, 73, 74, 77, 80, 82 -> RIGHT;
            case 1, 50, 51, 52, 53, 54, 55, 56, 75, 78 -> STRAIGHT;
            case 6 -> U_TURN;
            case 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32, 33, 34,
                 91, 92, 93, 94, 95, 96, 97, 98, 99, 100, 101, 102, 103, 104 -> ROUNDABOUT;
            case 88 -> ARRIVAL;
            default -> fromInstruction(step.guidance());
        };
    }

    // Older backends only return the Korean instruction. Match its final action, not place names.
    private static DrivingManeuver fromInstruction(String instruction) {
        String action = instruction.strip().replaceFirst("[.!。]$", "");
        if (action.contains("로터리에서") || action.contains("회전 교차로에서")) return ROUNDABOUT;
        if (action.endsWith("좌회전") || action.endsWith("왼쪽 방향") || LEFT_CLOCK.matcher(action).find()) return LEFT;
        if (action.endsWith("우회전") || action.endsWith("오른쪽 방향") || RIGHT_CLOCK.matcher(action).find()) return RIGHT;
        if (action.endsWith("직진") || action.endsWith("직진 방향")) return STRAIGHT;
        if (action.endsWith("유턴")) return U_TURN;
        if (action.endsWith("도착") || action.equals("목적지") || action.equals("목적지까지 이동")) return ARRIVAL;
        return UNKNOWN;
    }
}
