package com.xauatcraft.raceclock;

import java.util.Arrays;

public enum RaceMode {
    ELYTRA("elytra", "飞行大赛", 30),
    BOAT("iceboat", "冰船狂飙", 30),
    PARKOUR("parkour", "跑酷王国", 60),
    WATER("watercube", "心跳水立方", 0);

    public final String id;
    public final String label;
    final int returnSeconds;

    RaceMode(String id, String label, int returnSeconds) {
        this.id = id;
        this.label = label;
        this.returnSeconds = returnSeconds;
    }

    boolean supportsPortal() {
        return this == ELYTRA || this == BOAT;
    }

    String entranceLabel() {
        return "加入" + label;
    }

    String path() {
        return "courses." + id;
    }

    public static RaceMode byId(String id) {
        for (RaceMode mode : values()) if (mode.id.equals(id)) return mode;
        return null;
    }

    static RaceMode parse(String name) {
        return Arrays.stream(values()).filter(mode -> mode.id.equalsIgnoreCase(name) || mode.label.equals(name))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("请选择 elytra、iceboat 、parkour 或 watercube。"));
    }
}
