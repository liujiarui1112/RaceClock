package com.xauatcraft.minigame;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Supplier;
import java.util.logging.Level;
import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.api.trait.Trait;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** Only registered game NPCs participate. No network calls on the server thread. */
public final class EntranceStyle {
    private record Skin(String name,String signature,String value) {}
    private final List<Skin> pool=new ArrayList<>();
    private final Map<UUID,NPC> applied=new HashMap<>();
    private final Map<UUID,Integer> aligned=new HashMap<>();
    private final JavaPlugin plugin;
    private boolean warned,savePending;
    private static final String KEY="xauat-entrance-skin";

    public EntranceStyle(JavaPlugin plugin,Supplier<Set<UUID>> entries) {
        this.plugin=plugin;
        try(var in=new BufferedReader(new InputStreamReader(
                Objects.requireNonNull(plugin.getResource("entrance-skins.txt")),StandardCharsets.UTF_8))){
            for(String line;(line=in.readLine())!=null;){
                String[] fields=line.split(" ");
                if(fields.length==3)pool.add(new Skin(fields[0],fields[1],fields[2]));
            }
        }catch(IOException | RuntimeException ex){
            plugin.getLogger().log(Level.WARNING,"无法载入入口皮肤",ex);
        }
        plugin.getServer().getScheduler().runTaskTimer(plugin,()->{
            if(!CitizensAPI.hasImplementation())return;
            Set<UUID> ids=entries.get();
            applied.keySet().retainAll(ids);
            aligned.keySet().retainAll(ids);
            for(UUID id:ids){
                NPC npc=CitizensAPI.getNPCRegistry().getByUniqueId(id);
                if(npc==null){
                    applied.remove(id);
                    aligned.remove(id);
                    continue;
                }
                apply(npc);
                if(!npc.isSpawned() || !(npc.getEntity() instanceof Player actor)){
                    aligned.remove(id);
                    continue;
                }
                // Migrate old placements once per spawn, including late chunk loads
                // and Citizens skin respawns. Never pull an NPC back every tick.
                int entityId=actor.getEntityId();
                if(aligned.getOrDefault(id,-1)!=entityId){
                    var from=actor.getLocation();
                    var center=centered(from);
                    if(from.getX()!=center.getX() || from.getZ()!=center.getZ()){
                        npc.teleport(center,PlayerTeleportEvent.TeleportCause.PLUGIN);
                        saveSoon();
                    }
                    aligned.put(id,entityId);
                }
                look(actor,npc);
            }
        },10L,4L);
    }

    public static Location centered(Location from){
        Location result=from.clone();
        result.setX(from.getBlockX()+0.5);
        result.setZ(from.getBlockZ()+0.5);
        return result;
    }

    private void saveSoon(){
        if(savePending)return;
        savePending=true;
        plugin.getServer().getScheduler().runTaskLater(plugin,()->{
            savePending=false;
            if(CitizensAPI.hasImplementation())CitizensAPI.getNPCRegistry().saveToStore();
        },20L);
    }

    // Citizens API exposes Trait, while SkinTrait lives in the full Citizens plugin.
    public void apply(NPC npc){
        if(pool.isEmpty()||applied.get(npc.getUniqueId())==npc)return;
        try{
            var type=Class.forName("net.citizensnpcs.trait.SkinTrait",true,
                CitizensAPI.getPlugin().getClass().getClassLoader()).asSubclass(Trait.class);
            var skin=npc.getOrAddTrait(type);
            var get=type.getMethod("getTexture");
            String existing=(String)get.invoke(skin);
            String name=npc.data().get(KEY,"");
            Skin assigned=pool.stream().filter(s->s.name.equals(name)).findFirst().orElse(null);
            if(assigned==null||!assigned.value.equals(existing)||!assigned.signature.equals(type.getMethod("getSignature").invoke(skin))){
                Set<String> used=new HashSet<>();
                for(NPC other:CitizensAPI.getNPCRegistry()){
                    var trait=other.getTraitNullable(type);
                    if(trait!=null)used.add((String)get.invoke(trait));
                }
                Collections.shuffle(pool);
                Skin chosen=assigned!=null?assigned:pool.stream().filter(s->!used.contains(s.value)).findFirst().orElse(pool.getFirst());
                type.getMethod("setFetchDefaultSkin",boolean.class).invoke(skin,false);
                type.getMethod("setSkinPersistent",String.class,String.class,String.class)
                    .invoke(skin,chosen.name,chosen.signature,chosen.value);
                npc.data().setPersistent(KEY,chosen.name);
                saveSoon();
            }
            applied.put(npc.getUniqueId(),npc);
        }catch(ReflectiveOperationException|RuntimeException e){
            if(!warned)plugin.getLogger().log(Level.WARNING,"Citizens 入口皮肤设置失败",e);
            warned=true;
            applied.put(npc.getUniqueId(),npc);
        }
    }

    private void look(Player actor,NPC npc){
        var origin=actor.getLocation();
        double best=12*12;
        Player nearest=null;
        for(Player p:origin.getWorld().getNearbyPlayers(origin,12)){
            if(p==actor||!p.isOnline()||p.isDead()||p.hasMetadata("NPC")||p.isInvisible()
                ||p.getGameMode()==GameMode.SPECTATOR||!actor.canSee(p))continue;
            double distance=origin.distanceSquared(p.getLocation());
            if(distance<=best){best=distance;nearest=p;}
        }
        if(nearest==null)return;
        // Citizens 26.2 measures the target from the entity base. Shift both
        // eyes by the same height so the resulting direction is eye-to-eye.
        var target=nearest.getEyeLocation().subtract(0,actor.getEyeHeight(),0);
        double dx=target.getX()-origin.getX(), dz=target.getZ()-origin.getZ();
        if(dx*dx+dz*dz<0.0001){
            // At coincident horizontal positions yaw is undefined. Preserve it,
            // but reset a previous tilt if the player is now at eye level.
            double yaw=Math.toRadians(origin.getYaw());
            target.setX(origin.getX()-Math.sin(yaw)*.01);
            target.setZ(origin.getZ()+Math.cos(yaw)*.01);
            if(Math.abs(target.getY()-origin.getY())<.01)target.setY(origin.getY());
        }
        npc.faceLocation(target);
    }
}
