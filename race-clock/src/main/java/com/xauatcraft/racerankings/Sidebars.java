package com.xauatcraft.racerankings;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import static com.xauatcraft.raceclock.PackDisplay.visible;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;

import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

final class Sidebars {
    static final String ID = "race_rankings";
    private static final DisplaySlot SLOT = DisplaySlot.SIDEBAR;
    private final Map<Scoreboard, View> views = new IdentityHashMap<>();
    private final boolean compact;
    private final Map<org.bukkit.entity.Player, View> seen = new IdentityHashMap<>();
    private final PersonalScore scores = new PersonalScore();

    Sidebars(boolean compact) {
        this.compact = compact;
    }

    void update(Rotation.Page page, boolean changed) {
        seen.keySet().removeIf(p -> !p.isOnline());
        Set<Scoreboard> online = new HashSet<>();
        for (var player : Bukkit.getOnlinePlayers()) {
            Scoreboard board = player.getScoreboard();
            online.add(board);
            View view = views.get(board);
            if (view == null || view.objective.getScoreboard() == null) {
                view = new View(board);
                views.put(board, view);
                view.show(page, compact);
            } else if (changed && view.page != page) {
                view.show(page, compact);
            }
            if (seen.put(player, view) != view || changed) {
                scores.send(player, SidebarLayout.personal(page.personal().get(player.getUniqueId()),
                        player.getName(), view.compactRows));
            }
        }
        views.entrySet().removeIf(entry -> {
            if (online.contains(entry.getKey())) {
                return false;
            }
            entry.getValue().close();
            return true;
        });
    }

    void close() {
        views.values().forEach(View::close);
        views.clear();
        seen.clear();
    }

    private static final class View {
        private final Scoreboard board;
        private final Objective objective;
        private boolean compactRows;
        private String previous;
        private Rotation.Page page;

        View(Scoreboard board) {
            this.board = board;
            Objective existing = board.getObjective(ID);
            objective = existing == null ? board.registerNewObjective(ID, Criteria.DUMMY, Component.empty()) : existing;
            objective.numberFormat(NumberFormat.blank());
        }

        void show(Rotation.Page page, boolean compact) {
            this.page = page;
            SidebarLayout.Layout layout = SidebarLayout.layout(page, compact);
            compactRows = layout.title().font() != null;
            Component title = compactRows ? visible(layout.title(), Component.text(page.race().label, net.kyori.adventure.text.format.NamedTextColor.GOLD)) : layout.title();
            if (!objective.displayName().equals(title)) {
                objective.displayName(title);
            }
            List<SidebarLayout.Line> lines = layout.lines();
            for (int n = 0; n <= Rotation.PAGE_SIZE; n++) {
                var score = objective.getScore("rr-line-" + n);
                if (n >= lines.size()) {
                    if (score.isScoreSet()) { score.resetScore(); }
                    continue;
                }
                SidebarLayout.Line line = lines.get(n);
                Component content = line.name();
                if (!Objects.equals(score.customName(), content)) { score.customName(content); }
                if (!Objects.equals(score.numberFormat(), line.number())) { score.numberFormat(line.number()); }
                int order = n == 0 ? Rotation.PAGE_SIZE + 2 : Rotation.PAGE_SIZE + 1 - n;
                if (score.getScore() != order) { score.setScore(order); }
            }
            Objective displayed = board.getObjective(SLOT);
            if (!objective.equals(displayed)) {
                previous = displayed == null ? null : displayed.getName();
                objective.setDisplaySlot(SLOT);
            }
        }

        void close() {
            if (objective.getScoreboard() == null) {
                return;
            }
            boolean inUse = objective.equals(board.getObjective(SLOT));
            objective.unregister();
            if (inUse && previous != null) {
                Objective restore = board.getObjective(previous);
                if (restore != null) {
                    restore.setDisplaySlot(SLOT);
                }
            }
        }
    }
}
