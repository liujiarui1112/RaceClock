package com.xauatcraft.raceclock;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.IntFunction;

/** Checkpoints are one-based. Only an unqualified disconnect affects all of them. */
record FlightLinks(Set<Integer> ids, int checkpoint, boolean disconnect) {
    static final String USAGE = "用法 /elytra 1 2 connect 3、/elytra 2 disconnect 3 或 /elytra 2 disconnect。"
            + "用 /elytra list 查看绑定，/elytra arrow 1 2 checkpoint 3 4 选看箭头和圆环，/elytra off 关闭。";

    FlightLinks {
        ids = java.util.Collections.unmodifiableSet(new LinkedHashSet<>(ids));
    }

    static FlightLinks parse(String[] args) {
        int end = args.length - 2;
        boolean all = args.length >= 2 && args[args.length - 1].equalsIgnoreCase("disconnect");
        if (all) end++;
        if (end < 1) throw new IllegalArgumentException(USAGE);
        boolean disconnect = args[end].equalsIgnoreCase("disconnect");
        if (!disconnect && !args[end].equalsIgnoreCase("connect")) throw new IllegalArgumentException(USAGE);
        int checkpoint = all ? 0 : number(args[end + 1], "检查点");
        var ids = new LinkedHashSet<Integer>();
        for (int i = 0; i < end; i++) ids.add(number(args[i], "箭头"));
        return new FlightLinks(ids, checkpoint, disconnect);
    }

    static int number(String token, String label) {
        if (!token.matches("[0-9]{1,9}") || Integer.parseInt(token) == 0)
            throw new IllegalArgumentException(label + "编号必须是正整数。");
        return Integer.parseInt(token);
    }

    // Validate the complete batch before touching any checkpoint, even for bulk removal.
    List<Course.Gate> apply(List<Course.Gate> points, IntFunction<String> arrowWorld) {
        if (checkpoint > points.size())
            throw new IllegalArgumentException("检查点 " + checkpoint + " 不存在，请用 /elytra list 核对编号。");
        for (int id : ids) {
            String world = arrowWorld.apply(id);
            if (world == null) throw new IllegalArgumentException("箭头 " + id + " 不存在，本次未修改。");
            if (!disconnect && !world.equals(points.get(checkpoint - 1).low().world()))
                throw new IllegalArgumentException("箭头 " + id + " 与检查点不在同一世界，本次未修改。");
        }
        var updated = new ArrayList<Course.Gate>(points.size());
        for (int i = 0; i < points.size(); i++) {
            Course.Gate point = points.get(i);
            if (checkpoint != 0 && i + 1 != checkpoint) {
                updated.add(point);
                continue;
            }
            var selected = new TreeSet<>(point.arrows());
            if (disconnect) selected.removeAll(ids);
            else selected.addAll(ids);
            updated.add(point.withArrows(List.copyOf(selected)));
        }
        return List.copyOf(updated);
    }

    static String describe(Course.Gate point) {
        return point.arrows().isEmpty() ? "未绑定指引箭头。"
                : "绑定的指引箭头为 " + numbers(point.arrows()) + "。";
    }

    static String numbers(Collection<Integer> ids) {
        return ids.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining("、"));
    }

    static boolean previewKind(String word) {
        return word.equalsIgnoreCase("arrow") || word.equalsIgnoreCase("checkpoint") || word.equalsIgnoreCase("ring");
    }

    record Selection(List<Integer> arrows, List<Integer> checkpoints, Set<Integer> withArrows) {
        static Selection parse(String[] args, Collection<Integer> available, int count) {
            var arrows = new LinkedHashSet<Integer>();
            var checkpoints = new LinkedHashSet<Integer>();
            var linked = new LinkedHashSet<Integer>();
            String current = null;
            boolean missing = true;
            for (String token : args) {
                if (previewKind(token)) {
                    if (current != null && missing) throw new IllegalArgumentException(USAGE);
                    current = token.toLowerCase(Locale.ROOT);
                    missing = true;
                } else {
                    if (current == null) throw new IllegalArgumentException(USAGE);
                    boolean arrow = current.equals("arrow");
                    String label = arrow ? "箭头" : "检查点";
                    int id = number(token, label);
                    if (arrow ? !available.contains(id) : id > count)
                        throw new IllegalArgumentException(label + " " + id + " 不存在，请用 /elytra list 核对编号。");
                    if (arrow) arrows.add(id);
                    else {
                        checkpoints.add(id);
                        if (current.equals("checkpoint")) linked.add(id);
                    }
                    missing = false;
                }
            }
            if (missing) throw new IllegalArgumentException(USAGE);
            return new Selection(List.copyOf(arrows), List.copyOf(checkpoints), Set.copyOf(linked));
        }
    }

    static List<String> suggest(String[] args, Collection<Integer> available, int count) {
        if (args.length == 0) return List.of();
        int last = args.length - 1;
        var prefix = args[last].toLowerCase(Locale.ROOT);
        var values = new ArrayList<String>();
        if (last > 0 && args[0].equalsIgnoreCase("list"))
            return java.util.stream.IntStream.rangeClosed(1, count).mapToObj(String::valueOf)
                    .filter(s -> s.startsWith(prefix)).toList();
        if (last > 0 && previewKind(args[0])) {
            var shownArrows = new LinkedHashSet<Integer>();
            var shownPoints = new LinkedHashSet<Integer>();
            boolean arrow = false;
            for (int i = 0; i < last; i++) {
                if (previewKind(args[i])) arrow = args[i].equalsIgnoreCase("arrow");
                else if (args[i].matches("[0-9]{1,9}"))
                    (arrow ? shownArrows : shownPoints).add(Integer.parseInt(args[i]));
                else return List.of();
            }
            if (arrow) {
                for (int id : available) if (!shownArrows.contains(id)) values.add(Integer.toString(id));
            } else {
                for (int n = 1; n <= count; n++) if (!shownPoints.contains(n)) values.add(Integer.toString(n));
            }
            if (!previewKind(args[last-1])) {
                if (arrow) values.addAll(List.of("checkpoint", "ring"));
                else values.add("arrow");
            }
            return values.stream().filter(s -> s.startsWith(prefix)).toList();
        }
        var chosen = new LinkedHashSet<Integer>();
        for (int i = 0; i < last; i++) {
            if (i > 0 && i == last - 1 && (args[i].equalsIgnoreCase("connect") || args[i].equalsIgnoreCase("disconnect"))) {
                for (int n = 1; n <= count; n++) values.add(Integer.toString(n));
                return values.stream().filter(s -> s.startsWith(prefix)).toList();
            }
            if (!args[i].matches("[0-9]{1,9}") || !available.contains(Integer.parseInt(args[i]))) return List.of();
            chosen.add(Integer.parseInt(args[i]));
        }
        if (last == 0) values.addAll(List.of("list", "arrow", "checkpoint", "ring", "all", "off"));
        else values.addAll(List.of("connect", "disconnect"));
        for (int id : available) if (!chosen.contains(id)) values.add(Integer.toString(id));
        return values.stream().filter(s -> s.startsWith(prefix)).toList();
    }
}
