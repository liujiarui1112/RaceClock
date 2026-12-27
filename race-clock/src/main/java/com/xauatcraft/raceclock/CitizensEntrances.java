package com.xauatcraft.raceclock;

import com.xauatcraft.minigame.Arrival;
import com.xauatcraft.minigame.EntranceStyle;
import com.xauatcraft.minigame.GameChat;

import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.event.NPCRightClickEvent;
import net.citizensnpcs.api.npc.NPC;
import org.bukkit.Location;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;
import org.bukkit.command.CommandSender;

final class CitizensEntrances implements Entrances, Listener {
    private final JavaPlugin plugin;
    private final EntranceStyle style;
    private final Races races;

    CitizensEntrances(JavaPlugin plugin, Races races) {
        this.plugin = plugin;
        style=new EntranceStyle(plugin,()->{
            Set<UUID> ids=new HashSet<>(stages.keySet());
            for(RaceMode mode:RaceMode.values()){
                NPC entry=lookup(mode);
                if(entry!=null)ids.add(entry.getUniqueId());
                NPC portal = portal(mode);
                if (portal != null) ids.add(portal.getUniqueId());
            }
            return ids;
        });
        this.races = races;
        indexLevels();
        plugin.getServer().getScheduler().runTaskLater(plugin, this::syncLabels, 10L);
    }

    private NPC lookup(RaceMode mode) {
        return at(mode.path() + ".npc");
    }

    private NPC portal(RaceMode mode) {
        return mode.supportsPortal() ? at(mode.path() + ".portal") : null;
    }

    private NPC at(String path) {
        String value = plugin.getConfig().getString(path + ".uuid");
        if (value == null || !CitizensAPI.hasImplementation()) {
            return null;
        }
        try {
            return CitizensAPI.getNPCRegistry().getByUniqueId(UUID.fromString(value));
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    @Override
    public void configureNpc(CommandSender sender, RaceMode mode, boolean portal, String action) {
        if (portal && !mode.supportsPortal()) throw new IllegalArgumentException("只有飞行大赛和冰船狂飙支持传送入口。");
        String path = mode.path() + (portal ? ".portal" : ".npc");
        String label = mode.label + (portal ? "传送 NPC" : "报名 NPC");
        switch (action.toLowerCase(Locale.ROOT)) {
            case "set" -> {
                if (!(sender instanceof Player player)) throw new IllegalArgumentException("请站在入口位置执行。");
                placeAt(player, path, mode.entranceLabel());
                GameChat.send(sender, "已设置" + label + "。");
            }
            case "remove" -> {
                removeAt(path);
                GameChat.send(sender, "已移除" + label + "。");
            }
            case "show" -> {
                NPC npc = at(path);
                GameChat.send(sender, label + " " + (npc == null ? "未设置" : describe(npc.getStoredLocation())));
                if (portal) GameChat.send(sender, "传送目标 " + describe(races.returnPoint(mode)));
            }
            default -> throw new IllegalArgumentException("请用 set、show 或 remove 管理" + label + "。");
        }
    }

    private void placeAt(Player player, String path, String label) {
        var registry = CitizensAPI.getNPCRegistry();
        NPC npc = at(path);
        boolean created = npc == null;
        if (created) {
            npc = registry.createNPC(EntityType.PLAYER, label);
        } else {
            rename(npc, label);
        }
        npc.setProtected(true);
        style.apply(npc);
        npc.data().setPersistent(NPC.Metadata.ALWAYS_USE_NAME_HOLOGRAM, true);
        npc.data().setPersistent(NPC.Metadata.COLLIDABLE, false);
        Location spot = EntranceStyle.centered(player.getLocation());
        if (npc.isSpawned()) {
            npc.teleport(spot, PlayerTeleportEvent.TeleportCause.PLUGIN);
        } else if (!npc.spawn(spot) && !npc.isSpawned()) {
            if (created) {
                npc.destroy();
            }
            throw new IllegalStateException("Citizens 未能在当前位置生成 NPC。");
        }
        plugin.getConfig().set(path + ".uuid", npc.getUniqueId().toString());
        if (path.endsWith(".npc") || path.endsWith(".portal")) Arrival.write(plugin.getConfig(), path + ".location", spot);
        else plugin.getConfig().set(path + ".location", spot);
        plugin.saveConfig();
        registry.saveToStore();
    }

    private void removeAt(String path) {
        NPC npc = at(path);
        if (npc != null) {
            npc.destroy();
            CitizensAPI.getNPCRegistry().saveToStore();
        }
        plugin.getConfig().set(path, null);
        plugin.saveConfig();
    }

    @Override
    public boolean exists(RaceMode mode) {
        return lookup(mode) != null;
    }

    @Override
    public Location location(RaceMode mode) {
        NPC npc = lookup(mode);
        // A tracking NPC turns while looking at players. Use the original placement bearing.
        Location placement = Arrival.read(plugin.getConfig(), mode.path() + ".npc.location");
        Location actual = npc == null ? null : npc.getStoredLocation();
        if (actual == null) return placement;
        return Arrival.nearest((placement == null ? actual : placement).getYaw()).at(actual);
    }

    @EventHandler(ignoreCancelled = true)
    public void click(NPCRightClickEvent event) {
        Integer stage = stages.get(event.getNPC().getUniqueId());
        if (stage != null) {
            event.setCancelled(true);
            races.waterNext(event.getClicker(), stage, event.getNPC().getUniqueId(), event.getNPC().getStoredLocation());
            return;
        }
        for (RaceMode mode : RaceMode.values()) {
            NPC npc = lookup(mode);
            if (npc != null && npc.getUniqueId().equals(event.getNPC().getUniqueId())) {
                event.setCancelled(true);
                races.join(event.getClicker(), mode);
                return;
            }
            NPC portal = portal(mode);
            if (portal != null && portal.getUniqueId().equals(event.getNPC().getUniqueId())) {
                event.setCancelled(true);
                races.returnToEntrance(event.getClicker(), mode);
                return;
            }
        }
    }

    private static final String ROOT="courses.watercube.levels";
    private final Map<UUID,Integer> stages=new HashMap<>();

    private SortedSet<Integer> numbers(){
        var keys=new TreeSet<Integer>();
        var root=plugin.getConfig().getConfigurationSection(ROOT);
        if(root!=null)for(String key:root.getKeys(false)){
            if(key.matches("[1-9][0-9]{0,5}"))keys.add(Integer.parseInt(key));
        }
        return keys;
    }

    private String stageLabel(int number) {
        var levels = numbers();
        return levels.isEmpty() || number >= levels.last() ? "结束游戏" : "下一关";
    }

    @EventHandler
    public void enabled(net.citizensnpcs.api.event.CitizensEnableEvent event) {
        plugin.getServer().getScheduler().runTask(plugin, this::syncLabels);
    }

    @EventHandler
    public void reloaded(net.citizensnpcs.api.event.CitizensReloadEvent event) {
        plugin.getServer().getScheduler().runTask(plugin, this::syncLabels);
    }

    private static boolean rename(NPC npc, String label) {
        if (npc == null || label.equals(npc.getName())) return false;
        npc.setName(label);
        return true;
    }

    private void syncLabels() {
        boolean changed = false;
        for (RaceMode mode : RaceMode.values()) {
            changed |= rename(lookup(mode), mode.entranceLabel());
            changed |= rename(portal(mode), mode.entranceLabel());
        }
        var levels = numbers();
        for (int n : levels) {
            NPC npc = at(ROOT + "." + n + ".next");
            changed |= rename(npc, n == levels.last() ? "结束游戏" : "下一关");
        }
        if (changed) CitizensAPI.getNPCRegistry().saveToStore();
    }

    private void indexLevels(){
        stages.clear();
        for(int n:numbers()){
            String id=plugin.getConfig().getString(ROOT+"."+n+".next.uuid");
            if(id!=null)try{stages.put(UUID.fromString(id),n);}catch(IllegalArgumentException ignored){}
        }
    }

    @Override public boolean managed(org.bukkit.entity.Entity entity){
        if(!CitizensAPI.hasImplementation())return false;
        var npc=CitizensAPI.getNPCRegistry().getNPC(entity);
        if(npc==null)return false;
        if(stages.containsKey(npc.getUniqueId()))return true;
        for (RaceMode mode : RaceMode.values()) if (npc.equals(lookup(mode)) || npc.equals(portal(mode))) return true;
        return false;
    }

    static boolean safeJump(Location l){
        return l!=null && l.isWorldLoaded() && Course.safe(l,false)
            && l.clone().subtract(0,.05,0).getBlock().getType().isSolid() && !l.getBlock().isLiquid();
    }

    @Override public List<Level> waterLevels(){
        var start=lookup(RaceMode.WATER);
        if(start==null||start.getStoredLocation()==null||!start.getStoredLocation().isWorldLoaded())
            throw new IllegalArgumentException("请先设置有效的「" + RaceMode.WATER.entranceLabel() + "」入口 NPC。");
        var ids=numbers();
        if(ids.isEmpty())throw new IllegalArgumentException("缺少第 1 关。");
        var levels=new ArrayList<Level>();
        var used=new HashSet<UUID>();
        used.add(start.getUniqueId());
        for(int i:ids){
            if(i!=levels.size()+1)throw new IllegalArgumentException("缺少第 "+(levels.size()+1)+" 关，编号必须连续。");
            String path=ROOT+"."+i;
            Location jump=Arrival.read(plugin.getConfig(), path+".jump");
            NPC next=at(path+".next");
            if(jump==null||!jump.isWorldLoaded())throw new IllegalArgumentException("第 "+i+" 关起跳点缺失或世界未加载。");
            if(next==null||!used.add(next.getUniqueId())||next.getStoredLocation()==null
                ||!next.getStoredLocation().isWorldLoaded()||next.getStoredLocation().getWorld()!=jump.getWorld())
                throw new IllegalArgumentException("第 "+i+" 关的「"+stageLabel(i)+"」NPC 缺失、重复或与本关起跳点不在同一世界。");
            levels.add(new Level(jump.clone(),next.getUniqueId()));
        }
        return List.copyOf(levels);
    }

    private String describe(Location l){
        if(l==null||!l.isWorldLoaded())return "未设置或世界未加载";
        return l.getWorld().getName()+" ("+l.getBlockX()+", "+l.getBlockY()+", "+l.getBlockZ()+")";
    }

    @Override public void waterCommand(CommandSender sender,String[] args){
        String op=args[2].toLowerCase(Locale.ROOT);
        if(op.equals("check")){
            var levels=waterLevels();
            for(int i=0;i<levels.size();i++)if(!safeJump(levels.get(i).jump()))
                throw new IllegalArgumentException("第 "+(i+1)+" 关起跳点受阻或缺少支撑。");
            GameChat.send(sender, "心跳水立方共 "+levels.size()+" 关，路线检查通过。最后一关点击「结束游戏」完赛并返回大厅。");
            try {
                RaceClockPlugin.DESTINATIONS.lobby(plugin);
            } catch (IllegalStateException missing) {
                GameChat.send(sender, "大厅不可用，请在目标位置执行 /raceclock admin lobby set。");
            }
            return;
        }
        if(op.equals("list")){
            GameChat.send(sender, RaceMode.WATER.entranceLabel()+" NPC "+describe(location(RaceMode.WATER)));
            for(int i:numbers()){
                String path=ROOT+"."+i;
                var npc=at(path+".next");
                GameChat.send(sender, "第 "+i+" 关 起跳点 "+describe(Arrival.read(plugin.getConfig(), path+".jump"))+" "+stageLabel(i)+" "+describe(npc==null?null:npc.getStoredLocation()));
            }
            return;
        }
        if(!(op.equals("jump")||op.equals("next"))||args.length!=5||!args[3].matches("[1-9][0-9]{0,5}")||
            !(args[4].equalsIgnoreCase("set")||args[4].equalsIgnoreCase("remove")))
            throw new IllegalArgumentException("用法 /raceclock admin watercube jump|next 关号 set|remove，或 list、check。");
        races.requireWaterIdle();
        String root=ROOT+"."+args[3],path=root+"."+op;
        boolean set=args[4].equalsIgnoreCase("set");
        if(set){
            if(!(sender instanceof Player player))throw new IllegalArgumentException("请站在目标位置执行。");
            if(op.equals("jump")){
                var l=player.getLocation();
                if(!safeJump(l))throw new IllegalArgumentException("请站在安全平台上设置起跳点，脚下需有支撑。");
                Arrival.write(plugin.getConfig(), path, l);
            }else placeAt(player,path,stageLabel(Integer.parseInt(args[3])));
        }else{
            var npc=op.equals("next")?at(path):null;
            if(npc!=null){npc.destroy();CitizensAPI.getNPCRegistry().saveToStore();}
            plugin.getConfig().set(path,null);
            var section=plugin.getConfig().getConfigurationSection(root);
            if(section!=null&&section.getKeys(false).isEmpty())plugin.getConfig().set(root,null);
        }
        plugin.saveConfig();indexLevels();syncLabels();
        GameChat.send(sender, (set?"已保存":"已移除")+"第 "+args[3]+" 关"+(op.equals("jump")?"起跳点。":(set ? stageLabel(Integer.parseInt(args[3])) : "")+" NPC。"));
    }
}
