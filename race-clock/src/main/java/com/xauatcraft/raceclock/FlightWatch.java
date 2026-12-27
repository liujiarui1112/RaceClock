package com.xauatcraft.raceclock;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Retired pilots can leave early or return automatically when their own flight ends. */
final class FlightWatch {
    static final int PAGE_SIZE = 4;
    record Pilot(UUID id, String name, UUID token) {}
    static final Comparator<Pilot> BY_NAME = Comparator.comparing(Pilot::name, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(Pilot::id);

    private final JavaPlugin plugin;
    private final Races races;
    private final UUID token;
    int speed = 1;
    int page;
    UUID target;
    private UUID targetRun;
    private List<Pilot> heads = List.of();
    private int lastUse = Integer.MIN_VALUE;

    FlightWatch(JavaPlugin plugin, Races races, UUID token) {
        this.plugin = plugin;
        this.races = races;
        this.token = token;
    }

    static boolean shouldRetire(int remainingChecks, boolean hasRocket) {
        return remainingChecks >= 3 && !hasRocket;
    }

    static boolean outOfFuel(Player p, Races.Session run) {
        var inv = p.getInventory();
        boolean hasRocket = inv.contains(Material.FIREWORK_ROCKET)
                || inv.getItemInOffHand().getType() == Material.FIREWORK_ROCKET;
        // Course.checks contains the rings only. The finish gate never counts.
        return shouldRetire(run.course.checks().size() - run.next, hasRocket);
    }

    static int lastPage(int players) {
        return Math.max(0, players - 1) / PAGE_SIZE;
    }

    static List<Pilot> slice(List<Pilot> pilots, int page) {
        int first = Math.clamp(page, 0, lastPage(pilots.size())) * PAGE_SIZE;
        return List.copyOf(pilots.subList(first, Math.min(first + PAGE_SIZE, pilots.size())));
    }

    // Non-sprinting forward flight, 20 TPS. Paper exposes twice the ability acceleration.
    // 26.2 single-rocket horizontal steady speed at pitch 0 is about 33.453 blocks/s.
    static float flySpeed(int level) {
        double max = 2 * 33.453 * (1 - .91) * 2 / (.98 * 20);
        return (float) (.10 + (max - .10) * (Math.clamp(level, 1, 9) - 1) / 8);
    }

    void start(Player p) {
        p.closeInventory();
        p.setItemOnCursor(null);
        var inv = p.getInventory();
        inv.clear();
        inv.setArmorContents(new ItemStack[4]);
        inv.setItemInOffHand(null);
        p.setGliding(false);
        p.setVelocity(new Vector());
        p.setGameMode(GameMode.ADVENTURE);
        if (p.getGameMode() != GameMode.ADVENTURE) throw new IllegalStateException("Adventure mode was denied");
        p.setInvisible(true);
        p.setCollidable(false);
        p.getCollidableExemptions().clear();
        p.setCanPickupItems(false);
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (!other.equals(p)) other.hidePlayer(plugin, p);
        }
        maintain(p);
        inv.setItem(0, icon(Material.COPPER_BULB, "切换自由旁观模式"));
        inv.setItem(1, icon(Material.SOUL_TORCH, "速度+1"));
        inv.setItem(2, icon(Material.TORCH, "速度-1"));
        inv.setItem(3, icon(Material.BIRCH_HANGING_SIGN, "上一页"));
        inv.setItem(8, icon(Material.BIRCH_HANGING_SIGN, "下一页"));
        inv.setHeldItemSlot(0);
        refresh(p, 0);
    }

    void maintain(Player p) {
        if (!p.getAllowFlight()) p.setAllowFlight(true);
        if (!p.isFlying()) p.setFlying(true);
        if (p.isSprinting()) p.setSprinting(false);
        if (p.getFlySpeed() != flySpeed(speed)) p.setFlySpeed(flySpeed(speed));
        if (!p.isInvisible()) p.setInvisible(true);
        if (p.getFallDistance() > 0) p.setFallDistance(0);
    }

    private ItemStack icon(Material type, String name) {
        ItemStack item = races.assets.item(type, 1, token);
        item.editMeta(m -> m.displayName(Component.text(name).decoration(TextDecoration.ITALIC, false)));
        return item;
    }

    private boolean eligible(Player viewer, Player pilot) {
        if (pilot == null || !pilot.isOnline() || pilot.isDead() || pilot.equals(viewer)
                || pilot.getWorld() != viewer.getWorld()) return false;
        Races.Session run = races.session(pilot);
        Races.Session observer = races.session(viewer);
        return run != null && run.flyingInRace() && observer != null && run.flightRound.equals(observer.flightRound)
                && (pilot.getUniqueId().equals(target) || viewer.canSee(pilot));
    }

    private void refresh(Player p, int turn) {
        var roster = Bukkit.getOnlinePlayers().stream().filter(other -> eligible(p, other))
                .map(other -> new Pilot(other.getUniqueId(), other.getName(), races.session(other).token))
                .sorted(BY_NAME).toList();
        page = Math.min(page, lastPage(roster.size()));
        int next = Math.clamp(page + turn, 0, lastPage(roster.size()));
        if (turn != 0 && next == page) hint(p, turn < 0 ? "没有上一页啦" : "没有下一页啦");
        page = next;
        List<Pilot> visible = slice(roster, page);
        if (visible.equals(heads)) return;
        heads = visible;
        for (int i = 0; i < PAGE_SIZE; i++) {
            ItemStack head = null;
            if (i < heads.size()) {
                Pilot pilot = heads.get(i);
                head = icon(Material.PLAYER_HEAD, pilot.name());
                head.editMeta(SkullMeta.class, meta -> meta.setOwningPlayer(Bukkit.getPlayer(pilot.id())));
            }
            p.getInventory().setItem(4 + i, head);
        }
    }

    private static void hint(Player p, String text) {
        p.sendActionBar(Component.text(text, NamedTextColor.YELLOW));
    }

    void use(Player p, ItemStack stack) {
        if (stack == null || !races.assets.usable(stack, stack.getType(), token)) return;
        int now = Bukkit.getCurrentTick();
        if (now == lastUse) return; // Block, entity and air callbacks can describe the same click.
        lastUse = now;
        int slot = p.getInventory().getHeldItemSlot();
        switch (slot) {
            case 0 -> {
                free(p);
                hint(p, "自由旁观  速度 " + speed);
            }
            case 1, 2 -> {
                speed = Math.clamp(speed + (slot == 1 ? 1 : -1), 1, 9);
                maintain(p);
                hint(p, "自由旁观速度 " + speed);
            }
            case 3, 8 -> refresh(p, slot == 3 ? -1 : 1);
            case 4, 5, 6, 7 -> {
                if (slot - 4 >= heads.size() || !(stack.getItemMeta() instanceof SkullMeta meta)) return;
                Pilot choice = heads.get(slot - 4);
                Player pilot = Bukkit.getPlayer(choice.id());
                if (meta.getOwningPlayer() == null || !meta.getOwningPlayer().getUniqueId().equals(choice.id())
                        || !eligible(p, pilot) || !choice.token().equals(races.session(pilot).token)) {
                    refresh(p, 0);
                    hint(p, "该选手已离开比赛");
                    return;
                }
                if (!choice.id().equals(target)) {
                    release(p);
                    target = choice.id();
                    targetRun = choice.token();
                    p.hidePlayer(plugin, pilot);
                }
                p.setVelocity(new Vector());
                if (follow(p)) hint(p, "正在旁观 " + choice.name() + "  右键铜灯切换自由旁观");
            }
        }
    }

    void tick(Player p, long tick) {
        if (target != null) follow(p);
        if (tick % 10 == 0) refresh(p, 0);
    }

    // A native spectator or SetCamera would replace the local hotbar. Keep this client's
    // camera and align eyes (a gliding pilot is much lower than a standing observer).
    private boolean follow(Player p) {
        Player pilot = Bukkit.getPlayer(target);
        if (eligible(p, pilot) && targetRun.equals(races.session(pilot).token)) {
            Location view = pilot.getEyeLocation().subtract(0, p.getEyeHeight(), 0);
            Location here = p.getLocation();
            boolean aligned = here.distanceSquared(view) < 1e-10 && here.getYaw() == view.getYaw()
                    && here.getPitch() == view.getPitch();
            if (aligned || races.warp(p, view)) return true;
        }
        release(p);
        refresh(p, 0);
        hint(p, "已切换到自由旁观");
        return false;
    }

    private void free(Player p) {
        if (target != null) follow(p);
        release(p);
        p.setVelocity(new Vector());
    }

    private void release(Player p) {
        if (target == null) return;
        Player pilot = Bukkit.getPlayer(target);
        if (pilot != null && !races.watching(pilot)) p.showPlayer(plugin, pilot);
        target = null;
        targetRun = null;
    }

    void close(Player p) {
        release(p);
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (!other.equals(p)) other.showPlayer(plugin, p);
        }
        p.setVelocity(new Vector());
        // PlayerRecovery owns the pre-race inventory, flight state and physical flags.
    }
}
