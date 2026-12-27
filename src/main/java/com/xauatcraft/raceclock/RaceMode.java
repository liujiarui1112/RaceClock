package com.xauatcraft.raceclock;

import java.util.Arrays;

enum RaceMode {
    ELYTRA("elytra", "飞行大赛", 30),
    BOAT("iceboat", "冰船狂飙", 30),
    PARKOUR("parkour", "跑酷王国", 60),
    WATER("watercube", "心跳水立方", 0);

    final String id;
    final String label;
    final int returnSeconds;

    RaceMode(String id, String label, int returnSeconds) {
        this.id = id;
        this.label = label;
        this.returnSeconds = returnSeconds;
    }

    String path() {
        return "courses." + id;
    }

    static RaceMode parse(String name) {
        return Arrays.stream(values()).filter(mode -> mode.id.equalsIgnoreCase(name) || mode.label.equals(name))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("请选择 elytra、iceboat 、parkour 或 watercube。"));
    }
}
