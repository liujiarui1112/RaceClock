package com.xauatcraft.raceclock;

import com.xauatcraft.minigame.Arrival;
import com.xauatcraft.minigame.GameChat;
import com.xauatcraft.minigame.PlayerRecovery;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.logging.Level;

final class Races {
    enum Phase { QUEUED, AT_PLATE, FROZEN, LIVE, REWIND, WATCHING, FINISHING, RESULT }

    static final class Session {
        final UUID token = UUID.randomUUID();
        final RaceMode mode;
        final RaceHud hud = new RaceHud();
        final RaceRules.Clock clock = new RaceRules.Clock();
        final Location entrance;
        final boolean neon;
        Phase phase;
        Course course;
        List<Entrances.Level> levels;
        long lastWaterClick = -1;
        boolean respawning;
        boolean leaveOnRespawn;
        Location spawn;
        Location last;
        Location lastTrail;
        UUID flightRound;
        FlightWatch watch;
        Location checkpoint;
        Location beforeKit;
        Course.Point lastPlate;
        RaceAssets.BoatKind boatKind;
        Boat boat;
        Boat interruptedRide;
        Interaction boatStartLock;
        BlockDisplay marker;
        int next;
        long deadline;
        long elapsed;
        boolean skipped;

        Session(RaceMode mode, Phase phase, Location entrance, boolean neon) {
            this.mode = mode;
            this.phase = phase;
            this.entrance = entrance;
            this.neon = neon;
        }

        boolean racing() {
            return phase == Phase.FROZEN || phase == Phase.LIVE || phase == Phase.REWIND || phase == Phase.FINISHING;
        }

        boolean flyingInRace() {
            return mode == RaceMode.ELYTRA && flightRound != null
                    && (phase == Phase.FROZEN || phase == Phase.LIVE || phase == Phase.REWIND);
        }

        boolean locked() {
            return phase == Phase.FROZEN || phase == Phase.REWIND || phase == Phase.FINISHING;
        }
    }

    private static final class Queue {
        final Set<UUID> players = new LinkedHashSet<>();
        long deadline = -1;
        long retryAt;
        boolean waitingForSpace;
    }

    private static final Component PREFIX = Component.text("[竞速计时] ", NamedTextColor.GREEN);
    private static final Title.Times COUNTDOWN = Title.Times.times(Duration.ZERO, Duration.ofMillis(1100), Duration.ZERO);
    private static final Title.Times WELCOME = Title.Times.times(Duration.ZERO, Duration.ofSeconds(2), Duration.ofMillis(300));
    private final JavaPlugin plugin;
    private final PlayerRecovery recovery;
    final BestTimes bestTimes;
    private final Function<RaceMode, Location> entranceLocation;
    Entrances entrances;
    final RaceAssets assets;
    final FlightGuide guide;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Map<RaceMode, Queue> queues = new EnumMap<>(RaceMode.class);
    private final Set<UUID> internal = new HashSet<>();
    // Leaving while standing on the start plate must not count as stepping on it again.
    private final Set<UUID> leftOnStart = new HashSet<>();
    private Course parkourCourse;
    private long tick;

    Races(JavaPlugin plugin, PlayerRecovery recovery, BestTimes bestTimes, Function<RaceMode, Location> entranceLocation) {
        this.plugin = plugin;
        this.recovery = recovery;
        this.bestTimes = bestTimes;
        this.entranceLocation = entranceLocation;
        assets = new RaceAssets(plugin);
        guide = new FlightGuide(plugin);
        queues.put(RaceMode.ELYTRA, new Queue());
        queues.put(RaceMode.BOAT, new Queue());
        refreshParkour();
    }

    void refreshParkour() {
        try {
            parkourCourse = Course.read(plugin.getConfig(), RaceMode.PARKOUR);
        } catch (IllegalArgumentException incomplete) {
            parkourCourse = null;
        }
    }

    Session session(Player player) {
        return sessions.get(player.getUniqueId());
    }

    private final Set<UUID> testing = new HashSet<>();

    void revokeTesting() {
        testing.clear();
        for (Player p : Bukkit.getOnlinePlayers()) correctMode(p);
    }

    void toggleTest(Player player) {
        boolean enabled = testing.add(player.getUniqueId());
        if (!enabled) {
            testing.remove(player.getUniqueId());
            correctMode(player);
        }
        GameChat.send(player, "小游戏调试模式已" + (enabled ? "开启" : "关闭"));
    }

    void rememberRide(Player player) {
        Session run = session(player);
        if (run != null && run.racing() && run.boat != null && player.getVehicle() == run.boat
                && !internal(player) && !(player.isOp() && testing.contains(player.getUniqueId()))) {
            run.interruptedRide = run.boat;
        }
    }

    private void correctMode(Player player) {
        if (!player.isOp()) testing.remove(player.getUniqueId());
        Session current = session(player);
        if (current != null && current.phase == Phase.WATCHING && !player.isDead()) {
            if (player.getGameMode() != GameMode.ADVENTURE)
                own(player, () -> player.setGameMode(GameMode.ADVENTURE));
            current.watch.maintain(player);
            return;
        }
        if (current != null && current.racing() && !testing.contains(player.getUniqueId())
                && !player.isDead() && player.getGameMode() != GameMode.SURVIVAL) {
            own(player, () -> player.setGameMode(GameMode.SURVIVAL));
        }
        if (current != null && current.interruptedRide != null) {
            Boat boat = current.interruptedRide;
            current.interruptedRide = null;
            if (current.racing() && !player.isDead() && player.getGameMode() == GameMode.SURVIVAL
                    && player.getVehicle() == null && boat.isValid() && ownBoat(player, boat)
                    && boat.getWorld() == player.getWorld() && boat.getLocation().distanceSquared(player.getLocation()) < 36)
                own(player, () -> boat.addPassenger(player));
        }
    }

    boolean internal(Player player) {
        return internal.contains(player.getUniqueId());
    }

    boolean protectedPlayer(Player player) {
        Session session = session(player);
        return session == null ? recovery.pending(player) : session.racing() || session.phase == Phase.WATCHING
                || session.phase == Phase.RESULT && recovery.pending(player);
    }

    boolean protectedPlate(Block block) {
        Course.Point point = Course.Point.at(block.getLocation());
        return sessions.values().stream().filter(run -> run.mode == RaceMode.PARKOUR && run.racing()).anyMatch(run ->
                run.course.start().low().equals(point) || run.course.finish().low().equals(point)
                        || run.course.checks().stream().anyMatch(gate -> gate.low().equals(point)));
    }

    void join(Player player, RaceMode mode) {
        if (!canJoin(player)) {
            return;
        }
        Session old = session(player);
        if (old != null && old.mode == mode && old.phase != Phase.RESULT && old.phase != Phase.WATCHING) {
            if (old.phase == Phase.QUEUED) {
                options(player, old);
            } else {
                message(player, "你已进入" + mode.label + "。");
            }
            return;
        }
        if (mode == RaceMode.WATER) {
            startWater(player, old);
            return;
        }
        Course course = configured(player, mode);
        if (course == null) {
            return;
        }
        Location arrival = mode == RaceMode.PARKOUR ? course.parkourArrival() : null;
        if (mode == RaceMode.PARKOUR && arrival == null) {
            message(player, "起点压力板上方受阻或缺少支撑。");
            return;
        }
        if (!removeSession(player, old, false)) {
            return;
        }
        if (old != null && old.racing() && old.phase != Phase.FINISHING) {
            message(player, "已切换到" + mode.label + "，原局计时作废。");
        }
        if (mode == RaceMode.PARKOUR) {
            var run = newSession(player, mode, Phase.AT_PLATE);
            run.course = course;
            if (!arrive(player, arrival)) {
                sessions.remove(player.getUniqueId());
                message(player, "未能传送到起点压力板上。");
                return;
            }
            plate(player, player.getLocation());
            return;
        }
        var run = newSession(player, mode, Phase.QUEUED);
        Queue queue = queues.get(mode);
        queue.players.add(player.getUniqueId());
        updateQueue(queue);
        options(player, run);
        showQueue(mode, queue);
    }

    void requireWaterIdle() {
        if (sessions.values().stream().anyMatch(s -> s.mode == RaceMode.WATER))
            throw new IllegalArgumentException("心跳水立方正在进行，请等参赛玩家全部结束后再修改路线。");
    }

    private void startWater(Player player, Session old) {
        long start = System.nanoTime();
        if (entrances == null) { message(player, "需要先启用 Citizens。"); return; }
        List<Entrances.Level> levels;
        try {
            levels = entrances.waterLevels();
            if (!CitizensEntrances.safeJump(levels.getFirst().jump())) throw new IllegalArgumentException("第一关起跳点受阻。");
        } catch (IllegalArgumentException | IllegalStateException ex) {
            message(player, "心跳水立方未就绪。" + ex.getMessage()); return;
        }
        if (!removeSession(player, old, false)) return;
        Session run = newSession(player, RaceMode.WATER, Phase.LIVE);
        run.levels = levels;
        try {
            prepare(player, run, null, levels.getFirst().jump().clone());
            player.setNoDamageTicks(0);
            run.clock.resume(start);
            if (!returnToCheckpoint(player, run)) return;
            run.hud.show(player, run.clock.millis(System.nanoTime()), neon(player, run));
            player.sendMessage(PREFIX.append(Component.text("心跳水立方已开表。最后一关点击「结束游戏」，其余关卡点击「下一关」。右键书重试本关，计时继续。 ")).append(controls(run, false)));
            waterTitle(player, run);
        } catch (RuntimeException | IOException error) {
            plugin.getLogger().log(Level.WARNING, "Watercube start failed", error);
            removeSession(player, run, true);
            message(player, "未能开始心跳水立方。");
        }
    }

    private void waterTitle(Player p, Session run) {
        p.showTitle(Title.title(Component.text("心跳水立方",NamedTextColor.AQUA),
            Component.text("第 " + (run.next+1) + " / " + run.levels.size() + " 关", NamedTextColor.WHITE), WELCOME));
    }

    boolean waterLive(Player player) {
        Session run = session(player);
        return run != null && run.mode == RaceMode.WATER && run.phase == Phase.LIVE;
    }

    void waterDeath(Player player) {
        Session run = session(player);
        run.respawning = true;
        run.lastWaterClick = tick;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline() || session(player) != run || !run.respawning) return;
            if (player.isDead()) player.spigot().respawn();
            else waterRevived(player);
        });
    }

    void waterRevived(Player player) {
        Session run = session(player);
        run.respawning = false;
        if (run.leaveOnRespawn) {
            leave(player, run.token.toString());
            return;
        }
        run.lastWaterClick = tick;
        if (!CitizensEntrances.safeJump(run.checkpoint)) {
            message(player, "起跳点已不可用，比赛中止。");
            removeSession(player,run,true);
            return;
        }
        if (player.getWorld() != run.checkpoint.getWorld()
                || player.getLocation().distanceSquared(run.checkpoint) > .0001) {
            if (!returnToCheckpoint(player, run)) return;
        } else {
            Arrival.align(player, run.checkpoint);
        }
        own(player, () -> assets.kit(player, RaceMode.WATER, run.token));
        player.setNoDamageTicks(0);
        player.setFreezeTicks(0);
        player.setVelocity(new Vector());
        player.setFallDistance(0);
        updateHud(player);
        player.sendActionBar(Component.text("已复活 · 第 " + (run.next+1) + " 关 · 计时继续", NamedTextColor.AQUA));
    }

    void retryWater(Player p) {
        if (p.isDead()) return;
        Session run = session(p);
        if (run == null || run.mode != RaceMode.WATER || run.phase != Phase.LIVE) {
            message(p, "仅心跳水立方比赛中可以重试本关。");return;
        }
        if (!CitizensEntrances.safeJump(run.checkpoint)) {
            message(p, "起跳点已不可用，比赛中止。");
            removeSession(p,run,true);return;
        }
        if (returnToCheckpoint(p,run)) waterTitle(p,run);
    }

    void waterNext(Player p, int number, UUID npc, Location at) {
        long click = System.nanoTime();
        Session run = session(p);
        if (run == null || run.mode != RaceMode.WATER || run.phase != Phase.LIVE) {
            message(p, "请先右键「" + RaceMode.WATER.entranceLabel() + "」进入。");return;
        }
        if (run.respawning || run.lastWaterClick == tick || p.isDead() || internal(p)) return;
        if (number != run.next + 1 || !npc.equals(run.levels.get(run.next).npc())) {
            message(p,"请先完成第 " + (run.next+1) + " 关。");return;
        }
        if (at == null || at.getWorld() != p.getWorld() || at.distanceSquared(p.getLocation()) > 36) {
            message(p,"请靠近本关的 NPC。");return;
        }
        run.lastWaterClick=tick;
        if (number == run.levels.size()) {
            finish(p,run,click);
            settle(p,run);
            return;
        }
        Location next = run.levels.get(number).jump().clone();
        if (!CitizensEntrances.safeJump(next)) {
            message(p,"下一关起跳点不可用，请联系管理员。");
            removeSession(p,run,true);return;
        }
        if (!arrive(p,next)) {message(p,"传送失败，请重试。");return;}
        p.setVelocity(new Vector());p.setFallDistance(0);
        run.next++;run.checkpoint=next;
        waterTitle(p,run);
    }

    private boolean canJoin(Player player) {
        if (!player.hasPermission("raceclock.play") || player.isDead()) {
            message(player, "请使用有参赛权限的存活角色加入。");
            return false;
        }
        return true;
    }

    private Course configured(Player player, RaceMode mode) {
        try {
            return Course.read(plugin.getConfig(), mode);
        } catch (IllegalArgumentException error) {
            message(player, mode.label + "场地尚未就绪。" + error.getMessage());
            return null;
        }
    }

    private Session newSession(Player player, RaceMode mode, Phase phase) {
        boolean neon = !"text".equals(plugin.getConfig().getString("hud.players." + player.getUniqueId(),
                plugin.getConfig().getString("hud.default", "auto")));
        var run = new Session(mode, phase, mode == RaceMode.WATER ? null : entranceLocation.apply(mode), neon);
        leftOnStart.remove(player.getUniqueId());
        sessions.put(player.getUniqueId(), run);
        return run;
    }

    void select(Player player, boolean solo, String token) {
        Session run = session(player);
        if (!matches(run, token) || run.phase != Phase.QUEUED) {
            message(player, "请先加入飞行大赛或冰船狂飙的候场队列。");
            return;
        }
        if (!solo) {
            showQueue(run.mode, queues.get(run.mode));
            message(player, "已加入" + run.mode.label + "多人候场。");
            return;
        }
        Course course = configured(player, run.mode);
        if (course == null) {
            return;
        }
        List<Location> spots = course.spawns(1, occupied(player.getUniqueId()));
        if (spots.isEmpty()) {
            message(player, "暂时没有安全的起点位置。你仍在候场，可以稍后重试单人模式。");
            return;
        }
        dequeue(player, run);
        startGroup(course, List.of(player), spots);
    }

    private static boolean matches(Session run, String token) {
        return run != null && (token == null || run.token.toString().equals(token));
    }

    void leave(Player player, String token) {
        Session run = session(player);
        if (!matches(run, token)) {
            message(player, "这条竞速操作已失效。");
            return;
        }
        if (run.respawning && player.isDead()) {
            run.leaveOnRespawn = true;
            return;
        }
        if (run.mode == RaceMode.ELYTRA && run.racing() && player.isGliding()) {
            player.setGliding(false);
            player.setVelocity(new Vector());
        }
        if (parkourCourse != null && parkourCourse.start().low().equals(Course.Point.at(player.getLocation()))) {
            leftOnStart.add(player.getUniqueId());
        }
        if (removeSession(player, run, false)) {
            player.sendMessage(PREFIX.append(Component.text("已原地退出" + run.mode.label + "。 "))
                    .append(exitControls(run)));
        }
    }

    static Component exitControls(Session run) {
        return GameChat.controls("/raceclock", true, run.mode.id, run.token);
    }

    static Component controls(Session run, boolean finished) {
        if (finished && run.mode == RaceMode.WATER) {
            return GameChat.link("返回大厅", "/raceclock lobby " + run.token);
        }
        return GameChat.controls("/raceclock", finished, run.mode.id, run.token);
    }

    void goLobby(Player player, String token) {
        Session run = session(player);
        if (run != null && !matches(run, token)) {
            message(player, "这条操作属于上一场比赛，请使用当前的按钮。");
            return;
        }
        if (player.isDead() || (run == null && !player.hasPermission("raceclock.play"))) {
            message(player, "请使用有参赛权限的存活角色返回大厅。");
            return;
        }
        // Resolve the lobby before removing a run. A missing destination must not cost a race.
        Location target;
        try {
            target = RaceClockPlugin.DESTINATIONS.lobby(plugin);
        } catch (IllegalStateException missing) {
            String hint = run != null && run.mode == RaceMode.WATER ? "可用 /raceclock leave 原地退出。" : "";
            message(player, missing.getMessage() + hint);
            return;
        }
        if (removeSession(player, run, false)) sendToLobby(player, target);
    }

    private void sendToLobby(Player player, Location target) {
        if (!arrive(player, target)) message(player, "未能传送到大厅，请检查传送权限。");
    }

    Location returnPoint(RaceMode mode) {
        return entranceLocation.apply(mode);
    }

    void returnToEntrance(Player player, RaceMode mode) {
        if (!canJoin(player)) return;
        Session run = session(player);
        if (run != null && run.phase != Phase.RESULT && run.phase != Phase.FINISHING && run.phase != Phase.WATCHING) {
            player.sendMessage(PREFIX.append(Component.text("请使用当前比赛的按钮。 ")).append(controls(run, false)));
            return;
        }
        if (run != null && run.mode != mode) {
            player.sendMessage(PREFIX.append(Component.text("请先结束本场结算。 ")).append(controls(run, true)));
            return;
        }
        Location target = returnPoint(mode);
        if (target == null || !target.isWorldLoaded()) {
            message(player, mode.label + "入口不可用，请联系管理员。");
            return;
        }
        if (!removeSession(player, run, false)) return;
        if (!arrive(player, target)) message(player, "返回入口失败，请检查传送权限。");
    }

    void returnFromResult(Player player, String token) {
        Session run = session(player);
        if (!matches(run, token) || run.phase != Phase.RESULT) {
            message(player, "当前没有可返回入口的完赛结算。");
            return;
        }
        removeSession(player, run, true);
    }

    private boolean removeSession(Player player, Session run, boolean sendHome) {
        if (run == null) {
            return restore(player);
        }
        dequeue(player, run);
        run.hud.hide(player);
        boolean wasRacing = run.racing() || run.phase == Phase.WATCHING;
        cleanup(player, run);
        sessions.remove(player.getUniqueId(), run);
        player.sendActionBar(Component.empty());
        // The last pilot may have just received the out-of-fuel title this tick.
        if (wasRacing && !(sendHome && run.phase == Phase.WATCHING)) {
            player.clearTitle();
        }
        if (!restore(player)) {
            return false;
        }
        if (sendHome && run.mode == RaceMode.WATER) {
            // Leaving or finishing must release the session even if the lobby was removed.
            try {
                sendToLobby(player, RaceClockPlugin.DESTINATIONS.lobby(plugin));
            } catch (IllegalStateException missing) {
                message(player, missing.getMessage() + "本局已结束，可稍后再点「返回大厅」。");
            }
        } else if (sendHome) {
            Location target = returnPoint(run.mode);
            if (target == null) {
                target = run.entrance == null ? run.beforeKit : run.entrance;
            }
            if (target == null || !arrive(player, target)) {
                message(player, "未能传送到入口，请检查该玩法的返回点和传送权限。");
            }
        }
        return true;
    }

    private void cleanup(Player player, Session run) {
        if (run.watch != null) {
            run.watch.close(player);
            run.watch = null;
        }
        if (run.mode == RaceMode.ELYTRA) guide.hide(player);
        own(player, () -> {
            removeBoat(run);
            if (run.marker != null) {
                run.marker.remove();
                run.marker = null;
            }
        });
    }

    private static void removeBoat(Session run) {
        if (run.boat != null) {
            run.boat.remove();
            run.boat = null;
        }
        releaseBoatSteering(run);
    }

    private static void releaseBoatSteering(Session run) {
        if (run.boatStartLock != null) {
            run.boatStartLock.remove();
            run.boatStartLock = null;
        }
    }

    void disconnect(Player player) {
        leftOnStart.remove(player.getUniqueId());
        testing.remove(player.getUniqueId());
        removeSession(player, session(player), false);
    }

    boolean restore(Player player) {
        internal.add(player.getUniqueId());
        try {
            boolean restored = recovery.restore(player);
            if (!restored && !player.isDead()) {
                message(player, "正在等待恢复赛前状态，请稍后重试。");
            }
            return restored;
        } catch (IOException | RuntimeException error) {
            plugin.getLogger().log(Level.WARNING, "Could not restore " + player.getUniqueId(), error);
            message(player, "赛前状态恢复暂未完成，已保留恢复记录。");
            return false;
        } finally {
            internal.remove(player.getUniqueId());
        }
    }

    private void dequeue(Player player, Session run) {
        Queue queue = queues.get(run.mode);
        if (queue != null && queue.players.remove(player.getUniqueId())) {
            updateQueue(queue);
        }
    }

    private void updateQueue(Queue queue) {
        queue.deadline = RaceRules.queueDeadline(tick, queue.deadline, queue.players.size());
        if (queue.deadline < 0) {
            queue.retryAt = 0;
            queue.waitingForSpace = false;
        }
    }

    private void showQueue(RaceMode mode, Queue queue) {
        String hint = queue.deadline < 0 ? "等待更多玩家" : queue.waitingForSpace ? "等待起点腾出位置"
                : RaceRules.seconds(queue.deadline - tick) + " 秒后开赛";
        for (UUID id : queue.players) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                player.sendActionBar(Component.text(mode.label + "  " + queue.players.size() + " 人  " + hint, NamedTextColor.YELLOW));
            }
        }
    }

    void tick() {
        tick++;
        long now = System.nanoTime();
        var current = List.copyOf(sessions.entrySet());
        boolean hasObservers = false;
        for (var entry : current) {
            Player player = Bukkit.getPlayer(entry.getKey());
            Session run = entry.getValue();
            if (player == null || session(player) != run) {
                continue;
            }
            correctMode(player);
            switch (run.phase) {
                case AT_PLATE -> plate(player, player.getLocation());
                case FROZEN -> {
                    if (tick >= run.deadline) {
                        if (run.mode == RaceMode.BOAT && !launchBoat(player, run)) continue;
                        run.last = position(player, run);
                        run.clock.resume(now);
                        run.phase = Phase.LIVE;
                        player.clearTitle();
                        run.hud.show(player, 0, neon(player, run));
                    } else {
                        hold(player, run);
                        if ((run.deadline - tick) % RaceRules.TICKS == 0) {
                            countdown(player, run);
                        }
                    }
                }
                case LIVE -> {
                    if (run.respawning) continue;
                    if (run.mode == RaceMode.WATER && player.getVehicle() instanceof Boat) {
                        // Also cover forced mounts from other plugins. Never remove the scenery boat.
                        own(player, player::leaveVehicle);
                    }
                    if (run.mode == RaceMode.ELYTRA) {
                        run.lastTrail = assets.cherryTrail(player, run.token, run.lastTrail);
                    }
                    if (run.boat != null && !run.boat.isValid()) {
                        run.boat = null;
                        assets.giveBoat(player, run.boatKind, run.token);
                    }
                    if (player.getLocation().getY() < player.getWorld().getMinHeight() - 4) {
                        if (run.mode == RaceMode.WATER) {
                            retryWater(player);
                        } else if (run.mode == RaceMode.PARKOUR) {
                            returnToCheckpoint(player, run);
                        } else {
                            rewind(player, run, now);
                        }
                    } else if (run.mode == RaceMode.PARKOUR) {
                        plate(player, player.getLocation());
                    } else if (run.mode != RaceMode.WATER) {
                        move(player, position(player, run), now);
                    }
                    if (run.phase == Phase.LIVE) {
                        if (run.mode == RaceMode.ELYTRA && FlightWatch.outOfFuel(player, run)) {
                            retire(player, run, now);
                        } else {
                            run.hud.show(player, run.clock.millis(now), neon(player, run));
                        }
                    }
                }
                case WATCHING -> { } // Resolve after all pilots have moved or retired.
                case REWIND -> {
                    if (returnToCheckpoint(player, run)) {
                        run.clock.resume(System.nanoTime());
                        run.phase = Phase.LIVE;
                    }
                }
                case FINISHING -> {
                    if (tick >= run.deadline) {
                        settle(player, run);
                    }
                }
                case RESULT -> {
                    if (tick >= run.deadline) {
                        returnFromResult(player, run.token.toString());
                    } else if ((run.deadline - tick) % RaceRules.TICKS == 0) {
                        player.sendActionBar(Component.text(RaceRules.seconds(run.deadline - tick) + " 秒后返回入口", NamedTextColor.YELLOW));
                    }
                }
                case QUEUED -> { }
            }
            if (run.phase == Phase.WATCHING) hasObservers = true;
        }
        if (hasObservers) {
            var active = activeFlights(sessions.values());
            for (var entry : current) {
                Session run = entry.getValue();
                if (run.phase != Phase.WATCHING || sessions.get(entry.getKey()) != run) continue;
                Player player = Bukkit.getPlayer(entry.getKey());
                if (player == null || !player.isOnline()) continue;
                if (active.contains(run.flightRound)) {
                    run.watch.tick(player, tick);
                } else {
                    message(player, "本局飞行大赛已结束，正在返回入口。");
                    removeSession(player, run, true);
                }
            }
        }
        guide.tick(tick, sessions);
        for (var entry : queues.entrySet()) {
            Queue queue = entry.getValue();
            if (queue.deadline >= 0 && tick >= queue.deadline && tick >= queue.retryAt) {
                launchQueue(entry.getKey(), queue);
            }
            if (tick % RaceRules.TICKS == 0) {
                showQueue(entry.getKey(), queue);
            }
        }
        if (tick % 100 == 0) {
            flush();
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (session(player) == null && recovery.pending(player) && !player.isDead()) {
                    restore(player);
                }
            }
        }
    }

    // FINISHING already crossed the line. Leaving or disconnecting removes the session,
    // so a finished player leaving the results screen cannot hold up the rest of the round.
    static Set<UUID> activeFlights(Collection<Session> runs) {
        var active = new HashSet<UUID>();
        for (Session run : runs) if (run.flyingInRace()) active.add(run.flightRound);
        return active;
    }

    static Component observerMessage(Session run) {
        return PREFIX.append(Component.text("已退赛。旁观时右键使用快捷栏，本局结束自动返回入口。 "))
                .append(exitControls(run));
    }

    private void retire(Player player, Session run, long now) {
        run.clock.pause(now);
        run.hud.hide(player);
        run.lastTrail = null;
        run.phase = Phase.WATCHING;
        run.watch = new FlightWatch(plugin, this, run.token);
        try {
            own(player, () -> run.watch.start(player));
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Cannot start flight viewing for " + player.getUniqueId(), e);
            removeSession(player, run, false);
            message(player, "旁观不可用，已退出本场飞行比赛。");
            return;
        }
        player.showTitle(Title.title(Component.text("剩余燃料无法完赛", NamedTextColor.RED),
                Component.text("已自动退赛", NamedTextColor.RED),
                Title.Times.times(Duration.ZERO, Duration.ofSeconds(3), Duration.ofMillis(400))));
        player.sendMessage(observerMessage(run));
    }

    boolean watching(Player p) {
        Session run = session(p);
        return run != null && run.phase == Phase.WATCHING;
    }

    void hideObserversFrom(Player joining) {
        sessions.forEach((id, run) -> {
            if (run.phase == Phase.WATCHING && !joining.getUniqueId().equals(id)) {
                Player viewer = Bukkit.getPlayer(id);
                if (viewer != null) joining.hidePlayer(plugin, viewer);
            }
        });
    }

    private List<Location> occupied(UUID except) {
        var reserved = new ArrayList<Location>();
        for (var entry : sessions.entrySet()) {
            if (!entry.getKey().equals(except)) {
                if (entry.getValue().phase == Phase.FROZEN) {
                    reserved.add(entry.getValue().spawn);
                } else if (entry.getValue().boat != null && entry.getValue().boat.isValid()) {
                    reserved.add(entry.getValue().boat.getLocation());
                }
            }
        }
        return reserved;
    }

    private void launchQueue(RaceMode mode, Queue queue) {
        queue.players.removeIf(id -> Bukkit.getPlayer(id) == null || Bukkit.getPlayer(id).isDead());
        updateQueue(queue);
        if (queue.players.size() < 2) {
            return;
        }
        List<Player> players = queue.players.stream().map(Bukkit::getPlayer).toList();
        Course course = configured(players.getFirst(), mode);
        if (course == null) {
            queue.retryAt = tick + 100;
            return;
        }
        List<Location> spots = course.spawns(players.size(), occupied(null));
        if (spots.isEmpty()) {
            if (!queue.waitingForSpace) {
                players.forEach(player -> message(player, "起点可用位置不足，已保留候场。"));
            }
            queue.waitingForSpace = true;
            queue.retryAt = tick + 40;
            return;
        }
        queue.players.clear();
        updateQueue(queue);
        startGroup(course, players, spots);
    }

    private void startGroup(Course course, List<Player> players, List<Location> spots) {
        long startAt = tick + RaceRules.FREEZE_TICKS;
        // Concurrent launches can share a course, world and start tick, but never a round.
        UUID flightRound = course.mode() == RaceMode.ELYTRA ? UUID.randomUUID() : null;
        try {
            for (int i = 0; i < players.size(); i++) {
                Player player = players.get(i);
                Session run = session(player);
                prepare(player, run, course, spots.get(i));
                run.flightRound = flightRound;
                run.phase = Phase.FROZEN;
                run.deadline = startAt;
                if (!warp(player, run.spawn)) {
                    throw new IllegalStateException("出生传送被取消");
                }
                if (run.mode == RaceMode.BOAT) {
                    run.boatKind = assets.chooseBoat();
                    board(player, run, run.spawn, true);
                }
            }
            for (Player player : players) {
                countdown(player, session(player));
                player.sendMessage(PREFIX.append(Component.text("已到达起点 ")).append(controls(session(player), false)));
            }
        } catch (IOException | RuntimeException error) {
            plugin.getLogger().log(Level.WARNING, "Could not start " + course.mode().id, error);
            for (Player player : players) {
                Session run = session(player);
                removeSession(player, run, run != null && run.racing());
                message(player, "本场未能开赛，请检查起点和传送设置后重新加入。");
            }
        }
    }

    private void prepare(Player player, Session run, Course course, Location spawn) throws IOException {
        if (!restore(player)) {
            throw new IOException("Previous run state has not been restored");
        }
        run.beforeKit = player.getLocation();
        run.course = course;
        run.spawn = spawn;
        run.checkpoint = spawn.clone();
        recovery.save(player);
        own(player, () -> {
            player.leaveVehicle();
            assets.kit(player, run.mode, run.token);
        });
        if (player.getGameMode() != GameMode.SURVIVAL) {
            throw new IllegalStateException("Survival mode was rejected");
        }
    }

    static Title countdownTitle(RaceMode mode, long seconds) {
        Component reminder = mode == RaceMode.ELYTRA && seconds > 5
                ? Component.text("请注意你的燃料！", NamedTextColor.RED) : Component.empty();
        return Title.title(Component.text(seconds + " 秒后开始", NamedTextColor.YELLOW), reminder, COUNTDOWN);
    }

    private void countdown(Player player, Session run) {
        player.showTitle(countdownTitle(run.mode, RaceRules.seconds(run.deadline - tick)));
    }

    private void hold(Player player, Session run) {
        if (run.mode == RaceMode.BOAT) {
            holdBoat(player, run);
        } else {
            Location live = player.getLocation();
            if (live.getWorld() != run.spawn.getWorld() || live.distanceSquared(run.spawn) > 1e-6) {
                warp(player, run.spawn.clone().setDirection(live.getDirection()));
            }
            player.setVelocity(new Vector());
        }
    }

    boolean frozenBoat(Boat boat) {
        if (boat.isEmpty() || !assets.tagged(boat)) return false;
        var passengers = boat.getPassengers();
        return !passengers.isEmpty() && passengers.getFirst() instanceof Interaction seat && assets.tagged(seat);
    }

    private boolean launchBoat(Player player, Session run) {
        if (!holdBoat(player, run)) return false;
        try {
            own(player, () -> {
                player.leaveVehicle();
                releaseBoatSteering(run);
                if (!run.boat.addPassenger(player) || player.getVehicle() != run.boat) {
                    throw new IllegalStateException("Could not take the driver's seat");
                }
                run.boat.setGravity(true);
            });
            return true;
        } catch (RuntimeException error) {
            plugin.getLogger().log(Level.WARNING, "Could not start the race boat", error);
            removeSession(player, run, true);
            message(player, "赛船未能正常出发，本场已退出。");
            return false;
        }
    }

    boolean holdBoat(Player player, Session run) {
        try {
            Boat boat = run.boat;
            if (boat == null || !boat.isValid() || run.boatStartLock == null || !run.boatStartLock.isValid()
                    || run.boatStartLock.getVehicle() != boat || player.getVehicle() != run.boatStartLock) {
                own(player, () -> removeBoat(run));
                board(player, run, run.spawn, true);
                boat = run.boat;
            }
            if (boat.hasGravity()) boat.setGravity(false);
            Location current = boat.getLocation();
            if (current.getWorld() != run.spawn.getWorld() || current.distanceSquared(run.spawn) > 1e-6) {
                Boat currentBoat = boat;
                own(player, () -> {
                    if (!currentBoat.teleport(run.spawn, PlayerTeleportEvent.TeleportCause.PLUGIN)) {
                        throw new IllegalStateException("Race boat could not return to its starting point");
                    }
                });
            } else if (Math.abs(Location.normalizeYaw(current.getYaw() - run.spawn.getYaw())) > 1e-3
                    || Math.abs(current.getPitch()) > 1e-3) {
                boat.setRotation(run.spawn.getYaw(), 0);
            }
            if (boat.getVelocity().lengthSquared() > 0) {
                boat.setVelocity(new Vector());
            }
            return true;
        } catch (IllegalStateException failure) {
            plugin.getLogger().log(Level.WARNING, "Could not hold the race boat at the start", failure);
            removeSession(player, run, true);
            message(player, "赛船未能留在起点，本场已退出。");
            return false;
        }
    }

    private void board(Player player, Session run, Location point, boolean frozen) {
        own(player, () -> {
            run.boat = assets.spawnBoat(point, run.boatKind, player.getUniqueId(), run.token);
            run.boat.setGravity(!frozen);
            if (frozen) {
                run.boat.setRotation(point.getYaw(), 0);
                run.boatStartLock = assets.lockBoatSteering(run.boat, player, run.token);
            } else if (!run.boat.addPassenger(player)) {
                throw new IllegalStateException("Could not ride the race boat");
            }
        });
    }

    private Location position(Player player, Session run) {
        return run.boat != null && player.getVehicle() == run.boat ? run.boat.getLocation() : player.getLocation();
    }

    void move(Player player, Location to, long now) {
        Session run = session(player);
        if (run == null || run.phase != Phase.LIVE || run.mode == RaceMode.PARKOUR || run.mode == RaceMode.WATER || internal(player)
                || to.getWorld() != run.course.world()) {
            return;
        }
        Location from = run.last;
        run.last = to.clone();
        if (from == null || from.getWorld() != to.getWorld() || from.distanceSquared(to) < 1e-12) {
            return;
        }
        for (Course.Crossing hit : run.course.crossings(from, to, run.next)) {
            if (hit.gate() != run.next) {
                run.skipped = true;
                rewind(player, run, now);
                return;
            }
            if (run.next == run.course.checks().size()) {
                finish(player, run, now);
                return;
            }
            var delta = to.toVector().subtract(from.toVector());
            double fraction = Math.min(1, hit.fraction() + .04 / delta.length());
            run.checkpoint = from.clone().add(delta.multiply(fraction));
            run.checkpoint.setYaw(to.getYaw());
            run.checkpoint.setPitch(to.getPitch());
            run.next++;
            progress(player, run);
        }
    }

    private void rewind(Player player, Session run, long now) {
        run.clock.pause(now);
        run.phase = Phase.REWIND;
        run.hud.show(player, run.clock.millis(now), neon(player, run));
        message(player, "通过顺序有误，返回上一个有效点。");
    }

    boolean returnToCheckpoint(Player player, Session run) {
        Location target = run.checkpoint.clone();
        if (run.mode == RaceMode.BOAT) {
            cleanup(player, run);
            for (int slot = 0; slot < player.getInventory().getStorageContents().length; slot++) {
                if (assets.usable(player.getInventory().getItem(slot), run.boatKind.item(), run.token)) {
                    player.getInventory().setItem(slot, null);
                }
            }
            if (assets.usable(player.getInventory().getItemInOffHand(), run.boatKind.item(), run.token)) {
                player.getInventory().setItemInOffHand(null);
            }
        }
        boolean moved = run.mode == RaceMode.WATER ? arrive(player, target) : warp(player, target);
        if (!moved) {
            message(player, "检查点传送被取消，本场已退出。");
            removeSession(player, run, true);
            return false;
        }
        try {
            player.setVelocity(new Vector());
            player.setFallDistance(0);
            if (run.mode == RaceMode.BOAT) {
                board(player, run, target, false);
            }
            run.last = position(player, run);
            run.lastTrail = null;
            return true;
        } catch (IllegalStateException error) {
            message(player, "未能恢复赛船，本场已退出。");
            removeSession(player, run, true);
            return false;
        }
    }

    void plate(Player player, Location feet) {
        if (internal(player) || player.isDead()) {
            return;
        }
        Session run = session(player);
        if (run != null && (run.mode != RaceMode.PARKOUR || run.phase != Phase.AT_PLATE && run.phase != Phase.LIVE)) {
            return;
        }
        Course course = run == null ? parkourCourse : run.course;
        if (run == null && leftOnStart.contains(player.getUniqueId())) {
            if (course != null && course.start().low().equals(Course.Point.at(feet))) return;
            leftOnStart.remove(player.getUniqueId());
        }
        if (course == null || feet.getWorld() != course.world() || feet.getY() - feet.getBlockY() > .22) {
            if (run != null) {
                run.lastPlate = null;
            }
            return;
        }
        Course.Point point = Course.Point.at(feet);
        if (run == null || run.phase == Phase.AT_PLATE) {
            if (course.start().low().equals(point) && Tag.PRESSURE_PLATES.isTagged(feet.getBlock().getType()) && canJoin(player)) {
                startParkour(player, run, course, point);
            }
            return;
        }
        if (point.equals(run.lastPlate)) {
            return;
        }
        run.lastPlate = point;
        if (run.next < course.checks().size() && course.checks().get(run.next).low().equals(point)
                && feet.getBlock().getType() == Material.LIGHT_WEIGHTED_PRESSURE_PLATE) {
            run.checkpoint = point.center(course.world()).setDirection(feet.getDirection());
            run.next++;
            progress(player, run);
            highlight(player, run);
        } else if (course.finish().low().equals(point) && Tag.PRESSURE_PLATES.isTagged(feet.getBlock().getType())
                && run.next == course.checks().size()) {
            finish(player, run, System.nanoTime());
        } else if (course.finish().low().equals(point)
                || course.checks().stream().skip(run.next + 1L).anyMatch(gate -> gate.low().equals(point))) {
            run.skipped = true;
            message(player, "请先踩发光的检查点 " + (run.next + 1) + "。");
            highlight(player, run);
        }
    }

    private void startParkour(Player player, Session previous, Course course, Course.Point plate) {
        Session run = previous == null ? newSession(player, RaceMode.PARKOUR, Phase.AT_PLATE) : previous;
        try {
            prepare(player, run, course, plate.center(course.world()));
            run.lastPlate = plate;
            run.phase = Phase.LIVE;
            run.clock.resume(System.nanoTime());
            run.hud.show(player, 0, neon(player, run));
            highlight(player, run);
            player.showTitle(Title.title(Component.text("欢迎来到跑酷王国", NamedTextColor.WHITE), Component.empty(), WELCOME));
            player.sendMessage(PREFIX.append(Component.text("已开始计时 ")).append(controls(run, false)));
        } catch (IOException | RuntimeException error) {
            plugin.getLogger().log(Level.WARNING, "Could not start parkour", error);
            removeSession(player, run, false);
            message(player, "跑酷未能开赛，请稍后重试。");
        }
    }

    private void highlight(Player player, Session run) {
        if (run.marker != null) {
            run.marker.remove();
        }
        Course.Gate next = run.next == run.course.checks().size() ? run.course.finish() : run.course.checks().get(run.next);
        Location center = next.low().center(run.course.world());
        run.marker = assets.marker(center.add(-.5, .015, -.5), player, run.token);
    }

    private void progress(Player player, Session run) {
        player.sendActionBar(Component.text("检查点 " + run.next + " / " + run.course.checks().size(), NamedTextColor.YELLOW));
    }

    private void finish(Player player, Session run, long now) {
        run.clock.pause(now);
        run.elapsed = run.clock.millis(now);
        run.phase = Phase.FINISHING;
        run.deadline = tick;
        run.hud.show(player, run.elapsed, neon(player, run));
        BestTimes.Entry best = run.skipped ? bestTimes.best(run.mode, player.getUniqueId())
                : bestTimes.record(run.mode, player.getUniqueId(), player.getName(), run.elapsed);
        flush();
        message(player, "本次用时 " + RaceRules.time(run.elapsed) + "  个人最好 " + (best == null ? "暂无" : RaceRules.time(best.bestTimeMs())));
        if (run.skipped) {
            message(player, "本局曾跳过检查点，成绩仅用于本次结算。");
        }
    }

    private void settle(Player player, Session run) {
        cleanup(player, run);
        if (!restore(player)) {
            run.deadline = tick + 40;
            return;
        }
        if (run.mode == RaceMode.WATER) {
            player.sendMessage(PREFIX.append(Component.text("心跳水立方已通关。 ")).append(controls(run, true)));
            removeSession(player, run, true);
            return;
        }
        run.phase = Phase.RESULT;
        run.deadline = tick + run.mode.returnSeconds * RaceRules.TICKS;
        player.sendMessage(PREFIX.append(Component.text(run.mode.label + " ")).append(controls(run, true)));
        player.sendActionBar(Component.text(run.mode.returnSeconds + " 秒后返回入口", NamedTextColor.YELLOW));
    }

    private void options(Player player, Session run) {
        player.sendMessage(PREFIX.append(Component.text(run.mode.label + " ")).append(button("单人模式", "solo", run))
                .append(Component.space()).append(button("多人模式", "multi", run)).append(Component.space()).append(controls(run, false)));
    }

    private static Component button(String label, String action, Session run) {
        return GameChat.link(label, "/raceclock " + action + " " + run.token);
    }

    static void message(Player player, String text) {
        player.sendMessage(PREFIX.append(Component.text(text)));
    }

    private boolean neon(Player player, Session run) {
        return !"text".equals(plugin.getConfig().getString("hud.players." + player.getUniqueId(), run.neon ? "neon" : "text"));
    }

    void updateHud(Player player) {
        Session run = session(player);
        if (run != null && (run.phase == Phase.LIVE || run.phase == Phase.REWIND
                || run.phase == Phase.FINISHING || run.phase == Phase.RESULT)) {
            long time = run.phase == Phase.RESULT || run.phase == Phase.FINISHING ? run.elapsed : run.clock.millis(System.nanoTime());
            run.hud.show(player, time, neon(player, run));
        }
    }

    private boolean arrive(Player player, Location destination) {
        Location target = Arrival.cardinal(destination);
        if (!warp(player, target)) return false;
        Arrival.align(player, target);
        return true;
    }

    boolean warp(Player player, Location target) {
        var outcome = new boolean[1];
        own(player, () -> {
            player.leaveVehicle();
            outcome[0] = player.teleport(target, PlayerTeleportEvent.TeleportCause.PLUGIN);
        });
        return outcome[0];
    }

    private void own(Player player, Runnable action) {
        UUID id = player.getUniqueId();
        boolean added = internal.add(id);
        try {
            action.run();
        } finally {
            if (added) {
                internal.remove(id);
            }
        }
    }

    boolean ownBoat(Player player, Boat boat) {
        Session run = session(player);
        return run != null && run.mode == RaceMode.BOAT && run.boat == boat && assets.owns(boat, player.getUniqueId(), run.token);
    }

    void breakBoat(Player player, Boat boat) {
        Session run = session(player);
        if (run != null && run.phase == Phase.LIVE && ownBoat(player, boat)) {
            cleanup(player, run);
            assets.giveBoat(player, run.boatKind, run.token);
        }
    }

    boolean placeBoat(Player player, Block block, ItemStack item, EquipmentSlot hand) {
        Session run = session(player);
        if (run == null || run.mode != RaceMode.BOAT || run.phase != Phase.LIVE || run.boatKind == null
                || !assets.usable(item, run.boatKind.item(), run.token) || run.boat != null && run.boat.isValid()) {
            return false;
        }
        Location point = block.getLocation().add(.5, 0, .5);
        point.setYaw(player.getYaw());
        if (!Course.safe(point, true) || !point.getWorld().getNearbyEntities(point.clone().add(0, .4, 0), .7, .5, .7,
                entity -> entity instanceof Boat).isEmpty()) {
            message(player, "这个位置放不下赛船，请选择另一块地面。");
            return false;
        }
        run.boat = assets.spawnBoat(point, run.boatKind, player.getUniqueId(), run.token);
        player.getInventory().setItem(hand, null);
        return true;
    }

    private void flush() {
        try {
            bestTimes.flush();
        } catch (IOException error) {
            plugin.getLogger().log(Level.SEVERE, "Best times are pending on disk; retrying", error);
        }
    }

    void close() {
        guide.close();
        for (Player player : Bukkit.getOnlinePlayers()) {
            removeSession(player, session(player), false);
        }
        flush();
    }
}
