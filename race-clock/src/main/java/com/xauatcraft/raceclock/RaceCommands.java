package com.xauatcraft.raceclock;

import com.xauatcraft.minigame.GameChat;
import com.xauatcraft.minigame.ReturnPoint;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HashMap;
import java.util.UUID;

final class RaceCommands implements TabExecutor, Listener {
    private record PendingDelete(String target, String scope, long when, List<BestTimes.Entry> rows) {}
    private final Map<String,PendingDelete> deletes = new HashMap<>();
    private record Selector(UUID player, RaceMode mode) {}
    private record Selection(Course.Point first, Course.Point second) {}
    private static final List<String> MODES = List.of("elytra", "iceboat", "parkour", "watercube");
    private final JavaPlugin plugin;
    private final Races races;
    private final Entrances entrances;
    private final NamespacedKey wandKey;
    private final Map<Selector, Selection> selections = new HashMap<>();
    private final Map<UUID, Course.Point> selectedPlates = new HashMap<>();

    RaceCommands(JavaPlugin plugin, Races races, Entrances entrances) {
        this.plugin = plugin;
        this.races = races;
        this.entrances = entrances;
        this.wandKey = new NamespacedKey(plugin, "selection_wand");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        try {
            if (command.getName().equalsIgnoreCase("elytra")) {
                require(sender.hasPermission("raceclock.admin"), "需要 raceclock.admin 权限。");
                races.guide.links(sender, args);
            } else {
                run(sender, args);
            }
        } catch (IllegalArgumentException | IllegalStateException error) {
            GameChat.send(sender, Component.text(error.getMessage()));
        }
        return true;
    }

    private void run(CommandSender sender, String[] args) {
        if (args.length == 0) {
            GameChat.send(sender, Component.text("/raceclock join <elytra|iceboat|parkour|watercube> 加入，leave 原地退出，return <玩法> 退出或赛后返回入口，lobby 返回大厅，hud <auto|text|neon> 切换显示。"));
            if (sender.hasPermission("raceclock.admin")) {
                GameChat.send(sender, "/raceclock admin lobby set|show|remove 设置、查看或移除竞速计时共用的大厅。");
                GameChat.send(sender, Component.text("/raceclock admin <elytra|iceboat|parkour|watercube> returnpoint set|show|remove 管理入口返回点。心跳水立方正常通关仍回大厅。"));
                GameChat.send(sender, Component.text("/raceclock admin delete <玩家名或UUID> <玩法或all> 预览待删除成绩。"));
                GameChat.send(sender, Component.text("/raceclock admin <玩法> wand、pos1、pos2、start、finish、checkpoint、npc、check。"));
                GameChat.send(sender, Component.text("/raceclock admin watercube npc set|remove、jump 编号 set|remove、next 编号 set|remove、list、check。"));
                GameChat.send(sender, "/raceclock admin <elytra|iceboat> portal set|show|remove 管理传送 NPC，npc 管理同名的报名 NPC。");
                GameChat.send(sender, "/raceclock admin elytra recorder set <玩家名或UUID>、show 或 remove 管理录制账号。");
                GameChat.send(sender, Component.text("/raceclock admin elytra arrow add|set|list|remove|preview|off 设置飞行指引。"));
                GameChat.send(sender, "/raceclock admin elytra finish center 在所选中心或脚下设置发光终点框。");
                GameChat.send(sender, "/elytra 1 2 connect 3 追加绑定。/elytra 2 disconnect 3 只解绑第 3 环。用 /elytra list 查看绑定。");
                GameChat.send(sender, "/elytra checkpoint 3 4 预览圆环及绑定箭头。/elytra ring 3 4 只看圆环，/elytra arrow 1 2 只看箭头。/elytra off 关闭。");
                GameChat.send(sender, Component.text("/raceclock admin iceboat facing [show|reset|角度] 设置冰船起点朝向。"));
            }
            return;
        }
        String token = args.length == 2 ? args[1] : null;
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "join" -> {
                require(args.length == 2, "用法 /raceclock join <elytra|iceboat|parkour|watercube>。");
                races.join(player(sender), RaceMode.parse(args[1]));
            }
            case "solo", "multi" -> {
                require(args.length <= 2, "用法 /raceclock solo 或 /raceclock multi。");
                races.select(player(sender), args[0].equalsIgnoreCase("solo"), token);
            }
            case "lobby" -> {
                require(args.length <= 2, "用法 /raceclock lobby。");
                races.goLobby(player(sender), token);
            }
            case "leave", "return" -> {
                require(args.length <= 2, "用法 /raceclock leave 或 /raceclock return。");
                if (args[0].equalsIgnoreCase("leave")) {
                    races.leave(player(sender), token);
                } else {
                    if (token != null && MODES.contains(token.toLowerCase(Locale.ROOT))) {
                        races.returnToEntrance(player(sender), RaceMode.parse(token));
                    } else races.returnFromResult(player(sender), token);
                }
            }
            case "hud" -> {
                require(args.length == 2 && List.of("auto", "text", "neon").contains(args[1].toLowerCase(Locale.ROOT)),
                        "用法 /raceclock hud <auto|text|neon>。");
                Player player = player(sender);
                String mode = args[1].toLowerCase(Locale.ROOT);
                plugin.getConfig().set("hud.players." + player.getUniqueId(), mode);
                plugin.saveConfig();
                races.updateHud(player);
                Races.message(player, mode.equals("text") ? "已开启原版文字计时器。" : "已自动适配，未启用合并包时显示原版文字。");
            }
            case "retry" -> races.retryWater(player(sender));
            case "admin" -> admin(sender, args);
            default -> throw new IllegalArgumentException("用 /raceclock 查看命令。");
        }
    }

    private void deleteRecords(CommandSender sender, String[] args) {
        require(args.length == 4 || args.length == 5 && args[4].equalsIgnoreCase("confirm"),
            "用法 /raceclock admin delete <玩家名或UUID> <elytra|iceboat|parkour|watercube|all> [confirm]");
        String owner = sender instanceof Player p ? "p:" + p.getUniqueId() : "s:" + sender.getName();
        String target = args[2];
        String scope = args[3].toLowerCase(Locale.ROOT);
        RaceMode mode = scope.equals("all") ? null : RaceMode.parse(scope);
        long now = System.nanoTime();
        deletes.values().removeIf(d -> now - d.when > 60_000_000_000L);
        var selected = races.bestTimes.matching(target,mode);
        require(!selected.isEmpty(), "没有找到该玩家的对应成绩。可用成绩文件中的 UUID 查询。");
        if (args.length == 4) {
            deletes.put(owner, new PendingDelete(target,scope,now,selected));
            GameChat.send(sender, "待删除的玩家 UUID 为 " + selected.getFirst().playerUuid());
            for (var row : selected)
                GameChat.send(sender, row.playerName() + "  " + RaceMode.parse(row.gameId()).label + "  " + RaceRules.time(row.bestTimeMs()));
            String cmd = "/raceclock admin delete " + target + " " + scope + " confirm";
            GameChat.send(sender, Component.text("共 " + selected.size() + " 条。60 秒内点击确认删除，或输入 " + cmd)
                .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand(cmd)));
            return;
        }
        var d = deletes.remove(owner);
        require(d != null && d.target.equalsIgnoreCase(target) && d.scope.equals(scope) && d.rows.equals(selected),
                "确认已过期、目标不符或成绩已改变。请去掉 confirm 重新查询。");
        try {
            races.bestTimes.delete(selected);
        } catch (java.io.IOException failure) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE,"成绩删除写入失败",failure);
            throw new IllegalStateException("写入失败，保留原成绩。");
        }
        plugin.getLogger().info(sender.getName()+" 删除成绩 "+selected.getFirst().playerUuid()+" "+scope+" "+selected.size()+" 条");
        GameChat.send(sender, "已删除 " + target + " 的 " + selected.size() + " 条成绩。");
        ((RaceClockPlugin)plugin).refreshRankings();
    }

    private void admin(CommandSender sender, String[] args) {
        require(sender.hasPermission("raceclock.admin"), "需要 raceclock.admin 权限。");
        if (args.length > 1 && args[1].equalsIgnoreCase("lobby")) {
            RaceClockPlugin.DESTINATIONS.lobbyCommand(plugin, sender, args.length == 3 ? args[2] : "");
            return;
        }
        if (args.length > 1 && args[1].equalsIgnoreCase("delete")) { deleteRecords(sender,args); return; }
        require(args.length >= 3, "用法 /raceclock admin <elytra|iceboat|parkour|watercube> <操作>。");
        RaceMode mode = RaceMode.parse(args[1]);
        String action = args[2].toLowerCase(Locale.ROOT);
        if (action.equals("returnpoint")) {
            ReturnPoint.command(plugin, sender, mode.id, mode.label, args.length == 4 ? args[3] : "");
            return;
        }
        if (action.equals("portal")) require(mode.supportsPortal(), "只有飞行大赛和冰船狂飙支持传送入口。");
        if (mode == RaceMode.WATER) {
            require(entrances != null, "心跳水立方需要 Citizens。");
            if (!action.equals("npc")) { entrances.waterCommand(sender, args); return; }
            races.requireWaterIdle();
        }
        if (mode == RaceMode.ELYTRA && FlightLinks.previewKind(action) && args.length >= 4
                && args[3].equalsIgnoreCase("preview") && (args.length > 4 || action.equals("checkpoint"))) {
            var selection = java.util.Arrays.copyOfRange(args, 3, args.length);
            selection[0] = action;
            races.guide.preview(player(sender), selection);
            return;
        }
        switch (action) {
            case "recorder" -> {
                require(mode == RaceMode.ELYTRA, "只有飞行大赛支持录制账号。");
                races.guide.recorder.command(sender, args);
            }
            case "arrow" -> {
                require(mode == RaceMode.ELYTRA, "只有飞行大赛支持路线箭头。");
                races.guide.command(player(sender), args);
            }
            case "wand" -> giveWand(player(sender), mode);
            case "pos1", "pos2" -> {
                require(mode != RaceMode.PARKOUR, "跑酷可用选点斧点选压力板，或用准星对准要保存的板。");
                Player player = player(sender);
                mark(player, mode, action.equals("pos1"), Course.Point.at(player.getLocation()));
            }
            case "start", "finish" -> {
                boolean settingFrame = mode == RaceMode.ELYTRA && action.equals("finish");
                var gate = settingFrame ? flightFinish(player(sender), args) : selection(player(sender), mode);
                gate.write(plugin.getConfig(), mode.path() + "." + action);
                if (settingFrame) races.guide.updateFinish(gate.frame());
                save();
                clearPlate(sender, mode);
                GameChat.send(sender, Component.text("已保存" + mode.label + (action.equals("start") ? "起点。" : "终点。") + gate.describe()));
            }
            case "checkpoint" -> checkpoints(sender, mode, args);
            case "facing" -> facing(sender, mode, args);
            case "npc", "portal" -> {
                require(entrances != null, "Citizens 尚未启用。");
                entrances.configureNpc(sender, mode, action.equals("portal"), args.length == 4 ? args[3] : "");
            }
            case "check" -> check(sender, mode);
            default -> throw new IllegalArgumentException("管理操作使用 wand、pos1、pos2、start、finish、checkpoint、npc、check 或 iceboat facing。");
        }
    }

    private void facing(CommandSender sender, RaceMode mode, String[] args) {
        require(mode == RaceMode.BOAT, "只有冰船狂飙可以设置统一出发朝向。");
        require(args.length <= 4, "用法 /raceclock admin iceboat facing [show|reset|角度]。");
        String action = args.length == 4 ? args[3].toLowerCase(Locale.ROOT) : "";
        var config = plugin.getConfig();
        switch (action) {
            case "show" -> GameChat.send(sender, Component.text(describeFacing(Course.boatStartYaw(config))));
            case "reset" -> {
                config.set(Course.BOAT_START_YAW, null);
                save();
                GameChat.send(sender, Component.text(describeFacing(null)));
            }
            default -> {
                float yaw;
                try {
                    yaw = action.isEmpty() ? player(sender).getLocation().getYaw() : Float.parseFloat(action);
                } catch (NumberFormatException invalid) {
                    throw new IllegalArgumentException("请输入角度，或在游戏内面对出发方向执行 facing。");
                }
                require(Float.isFinite(yaw), "冰船起点朝向必须是有效的角度。");
                float normalized = org.bukkit.Location.normalizeYaw(yaw);
                config.set(Course.BOAT_START_YAW, (double) normalized);
                save();
                GameChat.send(sender, Component.text(describeFacing(normalized)));
            }
        }
    }

    private static String describeFacing(Float yaw) {
        return yaw == null ? "冰船起点朝向为自动，面向第一个检查点，没有检查点时面向终点。"
                : "冰船起点的统一朝向为 " + yaw + "°，下次开赛生效。";
    }

    private void giveWand(Player player, RaceMode mode) {
        var inventory = player.getInventory();
        for (ItemStack item : inventory.getContents()) {
            if (wandMode(item) == mode) {
                Races.message(player, "你的背包里已有" + mode.label + "选点斧。请拿在主手使用。");
                return;
            }
        }
        int slot = inventory.firstEmpty();
        require(slot >= 0, "请先空出一格背包，再领取选点斧。");
        var wand = new ItemStack(Material.NETHERITE_AXE);
        wand.editMeta(meta -> {
            meta.displayName(Component.text(mode.label + "选点斧"));
            meta.lore(List.of(Component.text(mode == RaceMode.PARKOUR ? "左键或右键点选压力板" : "左键第一角，右键第二角")));
            meta.getPersistentDataContainer().set(wandKey, PersistentDataType.STRING, mode.id);
        });
        inventory.setItem(slot, wand);
        Races.message(player, "已领取" + mode.label + "选点斧。请拿在主手使用。");
    }

    private RaceMode wandMode(ItemStack item) {
        if (item == null || item.getType() != Material.NETHERITE_AXE) {
            return null;
        }
        return switch (item.getPersistentDataContainer().get(wandKey, PersistentDataType.STRING)) {
            case "elytra" -> RaceMode.ELYTRA;
            case "iceboat" -> RaceMode.BOAT;
            case "parkour" -> RaceMode.PARKOUR;
            case null, default -> null;
        };
    }

    @EventHandler(priority = EventPriority.LOWEST)
    void selectWithWand(PlayerInteractEvent event) {
        var block = event.getClickedBlock();
        Action action = event.getAction();
        if (block == null || action != Action.LEFT_CLICK_BLOCK && action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Player player = event.getPlayer();
        RaceMode mode = wandMode(player.getInventory().getItemInMainHand());
        if (mode == null) {
            if (wandMode(event.getItem()) != null) {
                event.setCancelled(true);
            }
            return;
        }
        event.setCancelled(true);
        if (event.getHand() != EquipmentSlot.HAND || !player.hasPermission("raceclock.admin")) {
            return;
        }
        if (mode == RaceMode.PARKOUR) {
            if (!Tag.PRESSURE_PLATES.isTagged(block.getType())) {
                selectedPlates.remove(player.getUniqueId());
                Races.message(player, "请点选压力板。跑酷检查点使用金质压力板。");
                return;
            }
            Course.Point point = Course.Point.at(block.getLocation());
            selectedPlates.put(player.getUniqueId(), point);
            Races.message(player, "已选择压力板 " + coordinates(point) + "。执行起点、终点或检查点的保存命令。");
        } else {
            var target = player.isSneaking() ? block.getRelative(event.getBlockFace()) : block;
            mark(player, mode, action == Action.LEFT_CLICK_BLOCK, Course.Point.at(target.getLocation()));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    void protectWandClick(BlockBreakEvent event) {
        if (wandMode(event.getPlayer().getInventory().getItemInMainHand()) != null) {
            event.setCancelled(true);
        }
    }

    private void mark(Player player, RaceMode mode, boolean first, Course.Point point) {
        var key = new Selector(player.getUniqueId(), mode);
        Selection old = selections.getOrDefault(key, new Selection(null, null));
        selections.put(key, first ? new Selection(point, old.second) : new Selection(old.first, point));
        Races.message(player, mode.label + "已标记角点 " + (first ? "1" : "2") + "，坐标 " + coordinates(point) + "。");
    }

    private static String coordinates(Course.Point point) {
        return point.x() + " " + point.y() + " " + point.z();
    }

    private Course.Gate selection(Player player, RaceMode mode) {
        if (mode == RaceMode.PARKOUR) {
            Course.Point picked = selectedPlates.get(player.getUniqueId());
            if (picked != null) {
                var world = Bukkit.getWorld(picked.world());
                require(world != null && Tag.PRESSURE_PLATES.isTagged(world.getBlockAt(picked.x(), picked.y(), picked.z()).getType()),
                        "选定的压力板现已不可用，请重新点选。");
                return Course.Gate.bounds(picked, picked);
            }
            var block = player.getTargetBlockExact(10);
            require(block != null && Tag.PRESSURE_PLATES.isTagged(block.getType()), "请用准星对准压力板。");
            Course.Point point = Course.Point.at(block.getLocation());
            return Course.Gate.bounds(point, point);
        }
        Selection selection = selections.get(new Selector(player.getUniqueId(), mode));
        require(selection != null && selection.first != null && selection.second != null, "请先用选点斧选两个角，或执行 pos1 和 pos2。");
        return Course.Gate.bounds(selection.first, selection.second);
    }

    private Location flightCenter(Player player) {
        var location = player.getLocation();
        var selection = selections.get(new Selector(player.getUniqueId(), RaceMode.ELYTRA));
        if (selection != null && selection.first != null) {
            var p = selection.first;
            require(p.world().equals(player.getWorld().getName()), "请在选点所在世界设置中心。");
            location.set(p.x() + .5, p.y() + .5, p.z() + .5);
        }
        return location;
    }

    private Course.Gate flightFinish(Player player, String[] args) {
        require(args.length == 3 || (args.length == 4 && args[3].equalsIgnoreCase("center")),
                "用法 /raceclock admin elytra finish center");
        var pick = selections.get(new Selector(player.getUniqueId(), RaceMode.ELYTRA));
        // Keep the old two-corner workflow when both corners were selected.
        if (args.length == 3 && pick != null && pick.first != null && pick.second != null)
            return selection(player, RaceMode.ELYTRA);
        Location center = flightCenter(player);
        return new Course.FinishFrame(player.getWorld().getName(), center.getX(), center.getY(),
                center.getZ(), Location.normalizeYaw(center.getYaw())).gate();
    }

    private Course.Gate checkpoint(Player player,RaceMode mode){
        if (mode != RaceMode.ELYTRA) return selection(player,mode);
        var l = flightCenter(player);
        return Course.Gate.circular(player.getWorld().getName(),
                new Course.Ring(l.getX(), l.getY(), l.getZ(), l.getYaw()));
    }

    private void clearPlate(CommandSender sender, RaceMode mode) {
        if(mode==RaceMode.ELYTRA && sender instanceof Player player)
            selections.remove(new Selector(player.getUniqueId(),mode));
        if (mode == RaceMode.PARKOUR && sender instanceof Player player) {
            selectedPlates.remove(player.getUniqueId());
        }
    }

    private void checkpoints(CommandSender sender, RaceMode mode, String[] args) {
        require(args.length >= 4, "检查点操作使用 add、set <编号>、move <原编号> <新编号>、remove <编号> 或 list。");
        if(mode==RaceMode.ELYTRA)GameChat.send(sender, "飞行环外半径 10 格，环宽 1 格。add/set 使用角点 1 或当前脚下，面向飞行方向执行。");
        var points = Course.readChecks(plugin.getConfig(), mode);
        switch (args[3].toLowerCase(Locale.ROOT)) {
            case "list" -> {
                showCheckpoints(sender, points);
                return;
            }
            case "add" -> points.add(checkpoint(player(sender), mode));
            case "set" -> {
                require(args.length == 5, "用法 checkpoint set <编号>。");
                int pos = index(args[4], points.size());
                var replacement = checkpoint(player(sender), mode);
                var original = points.get(pos);
                if (!original.arrows().isEmpty()) {
                    require(original.low().world().equals(replacement.low().world()), "移动到其他世界前请先解除该检查点的箭头绑定。");
                    replacement = replacement.withArrows(original.arrows());
                }
                points.set(pos, replacement);
            }
            case "move" -> {
                require(args.length == 6, "用法 checkpoint move <原编号> <新编号>。");
                int old = index(args[4], points.size());
                int destination = index(args[5], points.size());
                points.add(destination, points.remove(old));
            }
            case "remove" -> {
                require(args.length == 5, "用法 checkpoint remove <编号>。");
                points.remove(index(args[4], points.size()));
            }
            default -> throw new IllegalArgumentException("检查点操作使用 add、set、move、remove 或 list。");
        }
        String path = mode.path() + ".checkpoints";
        plugin.getConfig().set(path, null);
        for (int i = 0; i < points.size(); i++) {
            points.get(i).write(plugin.getConfig(), path + "." + (i + 1));
        }
        save();
        if (mode == RaceMode.ELYTRA) races.guide.updateCheckpoints(points);
        if (args[3].equalsIgnoreCase("add") || args[3].equalsIgnoreCase("set")) {
            clearPlate(sender, mode);
        }
        showCheckpoints(sender, points);
    }

    private static void showCheckpoints(CommandSender sender, List<Course.Gate> points) {
        GameChat.send(sender, Component.text("共 " + points.size() + " 个检查点。"));
        for (int i = 0; i < points.size(); i++) {
            var point = points.get(i);
            String links = point.ring() == null ? "" : "  " + FlightLinks.describe(point);
            GameChat.send(sender, Component.text("检查点 " + (i + 1) + "  " + point.describe() + links));
        }
    }

    private void check(CommandSender sender, RaceMode mode) {
        Course course = Course.read(plugin.getConfig(), mode);
        if (mode == RaceMode.PARKOUR) {
            require(course.parkourArrival() != null, "起点压力板上方受阻或缺少支撑。");
        } else {
            require(!course.spawns(1, List.of()).isEmpty(), "起点区域没有安全的出生点。");
        }
        GameChat.send(sender, Component.text(mode.label + "赛道配置有效。起点 " + course.start().describe() + "。"));
        if (mode == RaceMode.BOAT) {
            GameChat.send(sender, Component.text(describeFacing(course.startYaw())));
        }
        showCheckpoints(sender, course.checks());
        GameChat.send(sender, Component.text("终点 " + course.finish().describe() + "。"));
        if (mode == RaceMode.ELYTRA) {
            if (course.finish().frame() == null)
                GameChat.send(sender, "当前使用旧版区域终点。执行 /raceclock admin elytra finish center 可启用 5×5 发光终点框。");
            if (course.checks().stream().anyMatch(g -> g.arrows().isEmpty()))
                GameChat.send(sender, "未绑定箭头的检查点只显示圆环。用 /elytra list 查看绑定。");
        }
        if (entrances == null || !entrances.exists(mode)) {
            GameChat.send(sender, Component.text("入口 NPC 尚未设置，可用 npc set 建立入口。"));
        }
    }

    private void save() {
        plugin.saveConfig();
        races.refreshParkour();
    }

    private static int index(String text, int size) {
        try {
            int value = Integer.parseInt(text);
            require(value > 0 && value <= size, "检查点编号超出范围。");
            return value - 1;
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException("检查点编号必须是整数。");
        }
    }

    private static Player player(CommandSender sender) {
        if (sender instanceof Player player) {
            return player;
        }
        throw new IllegalArgumentException("请在游戏内执行此命令。");
    }

    private static void require(boolean condition, String text) {
        if (!condition) {
            throw new IllegalArgumentException(text);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 0) {
            return List.of();
        }
        if (command.getName().equalsIgnoreCase("elytra")) {
            return sender.hasPermission("raceclock.admin") ? races.guide.suggestLinks(args) : List.of();
        }
        var values = new ArrayList<String>();
        if (args.length == 1) {
            values.addAll(List.of("join", "leave", "return", "lobby", "solo", "multi", "hud", "retry"));
            if (sender.hasPermission("raceclock.admin")) { values.add("admin"); }
        } else if (args.length == 2 && (args[0].equalsIgnoreCase("join") || args[0].equalsIgnoreCase("return"))) {
            values.addAll(MODES);
        } else if (args.length == 2 && args[0].equalsIgnoreCase("hud")) {
            values.addAll(List.of("auto", "text", "neon"));
        } else if (args[0].equalsIgnoreCase("admin") && sender.hasPermission("raceclock.admin")) {
            if (args.length == 2) {
                values.addAll(MODES);
                values.add("delete");
                values.add("lobby");
            } else if (args[1].equalsIgnoreCase("lobby")) {
                if (args.length == 3) values.addAll(List.of("set","show","remove"));
            } else if (args[1].equalsIgnoreCase("delete")) {
                if (args.length == 3) org.bukkit.Bukkit.getOnlinePlayers().forEach(p -> values.add(p.getName()));
                if (args.length == 4) {values.addAll(MODES);values.add("all");}
                if (args.length == 5) values.add("confirm");
            } else if (args[1].equalsIgnoreCase("watercube") && args.length==3) {
                values.addAll(List.of("npc","returnpoint","jump","next","check","list"));
            } else if (args[1].equalsIgnoreCase("watercube") && args.length==5) {
                values.addAll(List.of("set","remove"));
            } else if (args.length == 3) {
                values.addAll(List.of("wand", "pos1", "pos2", "start", "finish", "checkpoint", "npc", "returnpoint", "check"));
                if (args[1].equalsIgnoreCase("elytra") || args[1].equalsIgnoreCase("iceboat")) values.add("portal");
                if (args[1].equalsIgnoreCase("iceboat")) { values.add("facing"); }
                if (args[1].equalsIgnoreCase("elytra")) values.addAll(List.of("arrow", "recorder"));
            } else if (args[1].equalsIgnoreCase("elytra") && args[2].equalsIgnoreCase("recorder")) {
                if (args.length == 4) values.addAll(List.of("set", "show", "remove"));
                if (args.length == 5 && args[3].equalsIgnoreCase("set")) {
                    Bukkit.getOnlinePlayers().stream().filter(p -> !(sender instanceof Player s) || s.canSee(p))
                            .map(Player::getName).forEach(values::add);
                }
            } else if (args.length == 4 && args[2].equalsIgnoreCase("returnpoint")) {
                values.addAll(List.of("set","show","remove"));
            } else if (args.length == 4 && args[1].equalsIgnoreCase("elytra") && args[2].equalsIgnoreCase("finish")) {
                values.add("center");
            } else if (args.length == 4 && args[2].equalsIgnoreCase("arrow")) {
                values.addAll(List.of("add","set","list","remove","preview","off"));
            } else if (args.length == 4 && args[1].equalsIgnoreCase("iceboat") && args[2].equalsIgnoreCase("facing")) {
                values.addAll(List.of("show", "reset", "0", "90", "180", "-90"));
            } else if (args.length == 4 && (args[2].equalsIgnoreCase("npc") || args[2].equalsIgnoreCase("portal"))) {
                values.addAll(List.of("set", "show", "remove"));
            } else if (args.length == 4 && args[2].equalsIgnoreCase("checkpoint")) {
                values.addAll(List.of("add", "set", "move", "remove", "list"));
                if (args[1].equalsIgnoreCase("elytra")) values.add("preview");
            } else if (args.length >= 5 && args[1].equalsIgnoreCase("elytra") && FlightLinks.previewKind(args[2])
                    && args[3].equalsIgnoreCase("preview")) {
                var selection = java.util.Arrays.copyOfRange(args, 3, args.length);
                selection[0] = args[2];
                return races.guide.suggestLinks(selection);
            }
        }
        String input = args[args.length - 1].toLowerCase(Locale.ROOT);
        return values.stream().filter(value -> value.toLowerCase(Locale.ROOT).startsWith(input)).toList();
    }
}
