package com.xauatcraft.raceclock;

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
    private final Races races;

    CitizensEntrances(JavaPlugin plugin, Races races) {
        this.plugin = plugin;
        this.races = races;
        indexLevels();
    }

    private NPC lookup(RaceMode mode) {
        return at(mode.path() + ".npc");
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
    public void place(Player player, RaceMode mode) {
        placeAt(player, mode.path()+".npc", mode==RaceMode.WATER?"开始游戏":"加入"+mode.label);
    }

    private void placeAt(Player player, String path, String label) {
        var registry = CitizensAPI.getNPCRegistry();
        NPC npc = at(path);
        boolean created = npc == null;
        if (created) {
            npc = registry.createNPC(EntityType.PLAYER, label);
        }
        npc.setProtected(true);
        npc.data().setPersistent(NPC.Metadata.ALWAYS_USE_NAME_HOLOGRAM, true);
        npc.data().setPersistent(NPC.Metadata.COLLIDABLE, false);
        Location spot = player.getLocation();
        if (npc.isSpawned()) {
            npc.teleport(spot, PlayerTeleportEvent.TeleportCause.PLUGIN);
        } else if (!npc.spawn(spot) && !npc.isSpawned()) {
            if (created) {
                npc.destroy();
            }
            throw new IllegalStateException("Citizens 未能在当前位置生成 NPC。");
        }
        plugin.getConfig().set(path + ".uuid", npc.getUniqueId().toString());
        plugin.getConfig().set(path + ".location", npc.getStoredLocation());
        plugin.saveConfig();
        registry.saveToStore();
    }

    @Override
    public void remove(RaceMode mode) {
        NPC npc = lookup(mode);
        if (npc != null) {
            npc.destroy();
            CitizensAPI.getNPCRegistry().saveToStore();
        }
        plugin.getConfig().set(mode.path() + ".npc", null);
        plugin.saveConfig();
    }

    @Override
    public boolean exists(RaceMode mode) {
        return lookup(mode) != null;
    }

    @Override
    public Location location(RaceMode mode) {
        NPC npc = lookup(mode);
        return npc == null ? plugin.getConfig().getLocation(mode.path() + ".npc.location") : npc.getStoredLocation();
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
        for(var mode:RaceMode.values())if(npc.equals(lookup(mode)))return true;
        return false;
    }

    static boolean safeJump(Location l){
        return l!=null && l.isWorldLoaded() && Course.safe(l,false)
            && l.clone().subtract(0,.05,0).getBlock().getType().isSolid() && !l.getBlock().isLiquid();
    }

    @Override public List<Level> waterLevels(){
        var start=lookup(RaceMode.WATER);
        if(start==null||start.getStoredLocation()==null||!start.getStoredLocation().isWorldLoaded())
            throw new IllegalArgumentException("请先设置有效的开始游戏 NPC。");
        var ids=numbers();
        if(ids.isEmpty())throw new IllegalArgumentException("缺少第 1 关。");
        var levels=new ArrayList<Level>();
        var used=new HashSet<UUID>();
        used.add(start.getUniqueId());
        for(int i:ids){
            if(i!=levels.size()+1)throw new IllegalArgumentException("缺少第 "+(levels.size()+1)+" 关，编号必须连续。");
            String path=ROOT+"."+i;
            Location jump=plugin.getConfig().getLocation(path+".jump");
            NPC next=at(path+".next");
            if(jump==null||!jump.isWorldLoaded())throw new IllegalArgumentException("第 "+i+" 关起跳点缺失或世界未加载。");
            if(next==null||!used.add(next.getUniqueId())||next.getStoredLocation()==null
                ||!next.getStoredLocation().isWorldLoaded()||next.getStoredLocation().getWorld()!=jump.getWorld())
                throw new IllegalArgumentException("第 "+i+" 关的下一关 NPC 缺失、重复或与本关起跳点不在同一世界。");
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
            sender.sendMessage("心跳水立方共 "+levels.size()+" 关，检查通过。最后一个下一关 NPC 为终点。");return;
        }
        if(op.equals("list")){
            sender.sendMessage("开始游戏 NPC "+describe(location(RaceMode.WATER)));
            for(int i:numbers()){
                String path=ROOT+"."+i;
                var npc=at(path+".next");
                sender.sendMessage("第 "+i+" 关 起跳点 "+describe(plugin.getConfig().getLocation(path+".jump"))+" 下一关 "+describe(npc==null?null:npc.getStoredLocation()));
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
                plugin.getConfig().set(path,l);
            }else placeAt(player,path,"下一关");
        }else{
            var npc=op.equals("next")?at(path):null;
            if(npc!=null){npc.destroy();CitizensAPI.getNPCRegistry().saveToStore();}
            plugin.getConfig().set(path,null);
            var section=plugin.getConfig().getConfigurationSection(root);
            if(section!=null&&section.getKeys(false).isEmpty())plugin.getConfig().set(root,null);
        }
        plugin.saveConfig();indexLevels();
        sender.sendMessage((set?"已保存":"已移除")+"第 "+args[3]+" 关"+(op.equals("jump")?"起跳点。":"下一关 NPC。"));
    }
}
