package com.xauatcraft.raceclock;

import com.xauatcraft.minigame.GameChat;

import org.bukkit.*;

import org.bukkit.entity.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.joml.Matrix4f;
import java.util.*;
import java.util.function.Consumer;

final class FlightGuide {
    private static final String ROOT="flight-guide.arrows";
    private final JavaPlugin plugin;
    private final Map<Integer,Arrow> arrows=new TreeMap<>();
    private final Map<UUID,Long> previews=new HashMap<>();
    private final Map<Visual,Group> groups=new HashMap<>();
    private long time;
    private record Arrow(int id,String world,double x,double y,double z,Heading heading){
        String info(){return String.format(Locale.ROOT,"#%d %s (%.1f, %.1f, %.1f) 水平 %.2f°，俯仰 %.2f°",id,world,x,y,z,heading.yaw,heading.pitch);}
    }
    record Heading(float yaw,float pitch){
        static Heading read(org.bukkit.configuration.ConfigurationSection s){
            float legacy=90f*Math.floorMod(s.getInt("face"),4);
            return new Heading((float)s.getDouble("yaw",legacy),(float)s.getDouble("pitch",0));
        }
        void write(org.bukkit.configuration.ConfigurationSection s){
            s.set("yaw",yaw);s.set("pitch",pitch);
        }
        Matrix4f orient(Matrix4f base){
            // The chevrons point along local -X. Tilt about local Z before rotating horizontally.
            double y=Math.toRadians(yaw),p=Math.toRadians(pitch);
            float sy=(float)Math.sin(y),cy=(float)Math.cos(y),sp=(float)Math.sin(p),cp=(float)Math.cos(p);
            return base.mul(new Matrix4f(
                sy*cp,sp,-cy*cp,0,
                -sy*sp,cp,cy*sp,0,
                cy,0,sy,0,
                0,0,0,1));
        }
    }
    private static final class Group {
        final List<BlockDisplay> parts=new ArrayList<>();
        final Set<UUID> viewers=new HashSet<>();
        int lit=-1; long retry;
        void remove(){parts.forEach(Entity::remove);}
    }

    FlightGuide(JavaPlugin plugin){
        this.plugin=plugin;
        var root=plugin.getConfig().getConfigurationSection(ROOT);
        if(root!=null)for(String key:root.getKeys(false)){
            var s=root.getConfigurationSection(key);
            if(s==null||!key.matches("[0-9]{1,9}"))continue;
            int id=Integer.parseInt(key);
            arrows.put(id,new Arrow(id,s.getString("world",""),s.getDouble("x"),s.getDouble("y"),s.getDouble("z"),Heading.read(s)));
        }
    }

    void command(Player p,String[] args){
        String op=args.length>3?args[3].toLowerCase(Locale.ROOT):"";
        int id=0;
        if(Set.of("set","remove").contains(op)){
            if(args.length!=5||!args[4].matches("[0-9]{1,9}")||!arrows.containsKey(id=Integer.parseInt(args[4])))
                throw new IllegalArgumentException("请用 list 查看有效的箭头编号。");
        }else if(args.length!=4)op="";
        var cfg=plugin.getConfig();
        switch(op){
            case "list" -> {
                GameChat.send(p, "已设置 "+arrows.size()+" 组飞行箭头。");
                arrows.values().forEach(a->GameChat.send(p, a.info()));
                return;
            }
            case "off" -> {previews.remove(p.getUniqueId());hide(p);GameChat.send(p, "已关闭本人预览。");return;}
            case "remove" -> {
                arrows.remove(id);cfg.set(ROOT+"."+id,null);plugin.saveConfig();
                GameChat.send(p, "已删除箭头 #"+id);return;
            }
            case "add","set" -> {
                if(op.equals("add")){
                    id=cfg.getInt("flight-guide.last-id",0)+1;
                    while(arrows.containsKey(id))id++;
                    cfg.set("flight-guide.last-id",id);
                }
                var l=p.getLocation();
                var heading=new Heading(Location.normalizeYaw(l.getYaw()),l.getPitch());
                var a=new Arrow(id,p.getWorld().getName(),l.getX(),l.getY(),l.getZ(),heading);
                arrows.put(id,a);
                var s=cfg.createSection(ROOT+"."+id);
                s.set("world",a.world);s.set("x",a.x);s.set("y",a.y);s.set("z",a.z);heading.write(s);
                plugin.saveConfig();GameChat.send(p, "已保存 "+a.info()+"，请从侧面查看。");
            }
            case "preview" -> {}
            default -> throw new IllegalArgumentException("/raceclock admin elytra arrow add | set 编号 | list | remove 编号 | preview | off");
        }
        previews.put(p.getUniqueId(),time+600);
        GameChat.send(p, "30 秒内仅向你预览附近箭头及检查点。");
    }

    private static boolean loaded(World w,int x,int z){return w.isChunkLoaded(x>>4,z>>4);}
    private void part(Group g,Location l,Consumer<BlockDisplay> setup){
        g.parts.add(l.getWorld().spawn(l,BlockDisplay.class,d->{
            d.setPersistent(false);d.setVisibleByDefault(false);d.setGlowing(true);
            d.setViewRange(32);setup.accept(d);
        }));
    }
    private void buildArrow(Group g,Arrow a,Location origin){
        for(int i=0;i<3;i++)for(int side:new int[]{-1,1}){
            float x=2-6.5f*i;
            float tilt=(float)Math.atan2(side*8,9);
            part(g,origin,d->{
                d.setBlock(Material.RED_STAINED_GLASS.createBlockData());
                d.setTransformationMatrix(a.heading.orient(offset(origin,a.x,a.y,a.z)).translate(x,0,0).rotateZ(tilt)
                    .translate(-.29f,-.395f,-.1f).scale(12.33f,.79f,.2f));
            });
        }
        light(g);
    }
    private void light(Group g){
        int now=(int)((time/8)%3);
        if(g.lit==now)return;
        for(int i=0;i<g.parts.size();i++){
            if(g.lit!=-1&&i/2!=now&&i/2!=g.lit)continue;
            boolean on=i/2==now;
            var d=g.parts.get(i);
            d.setGlowColorOverride(on?Color.fromRGB(255,62,20):Color.fromRGB(155,5,10));
            int v=on?15:6;
            d.setBrightness(new Display.Brightness(v,v));
        }
        g.lit=now;
    }

    private static Matrix4f offset(Location anchor,double x,double y,double z){
        return new Matrix4f().translation((float)(x-anchor.getX()),(float)(y-anchor.getY()),(float)(z-anchor.getZ()));
    }
    private void buildRing(Group g,Course.Ring ring,Location origin){
        int count=48;
        float width=(float)(2*Course.Ring.RADIUS*Math.tan(Math.PI/count));
        for(int i=0;i<count;i++){
            float angle=(float)(2*Math.PI*i/count);
            part(g,origin,d->{
                d.setBlock(Material.LIGHT_BLUE_STAINED_GLASS.createBlockData());
                d.setGlowColorOverride(Color.fromRGB(0,225,255));
                d.setBrightness(new Display.Brightness(15,15));
                d.setTransformationMatrix(offset(origin,ring.x(),ring.y(),ring.z())
                    .rotateY((float)-Math.toRadians(ring.yaw())).rotateZ(angle)
                    .translate((float)Course.Ring.INNER,-width/2,-.5f).scale(1,width,1));
            });
        }
    }

    // Share a nearby tracking anchor; the display transformation stays at the real target.
    private record Visual(Object target,Location anchor){}
    private boolean sent(Player p,int x,int z){
        return loaded(p.getWorld(),x,z)&&p.isChunkSent(Chunk.getChunkKey(x>>4,z>>4));
    }
    private void want(Map<Visual,Set<Player>> wanted,Player p,Object target,double x,double y,double z){
        if(!sent(p,(int)Math.floor(x),(int)Math.floor(z)))return;
        var l=p.getLocation();
        Location anchor=new Location(p.getWorld(),x,y,z);
        if(anchor.distanceSquared(l)>48*48){
            int ax=(l.getBlockX()>>5)*32+16,az=(l.getBlockZ()>>5)*32+16;
            if(!sent(p,ax,az)){ax=l.getBlockX()|7;az=l.getBlockZ()|7;}
            if(!sent(p,ax,az))return;
            anchor=new Location(p.getWorld(),ax,(l.getBlockY()>>5)*32+16,az);
        }
        wanted.computeIfAbsent(new Visual(target,anchor),k->new HashSet<>()).add(p);
    }
    private void gate(Map<Visual,Set<Player>> wanted,Player p,Course.Gate gate){
        if(!p.getWorld().getName().equals(gate.low().world()))return;
        var ring=gate.ring();
        want(wanted,p,gate,ring.x(),ring.y(),ring.z());
    }
    void tick(long tick,Map<UUID,Races.Session> sessions){
        time=tick;
        if(tick%8==0)groups.forEach((key,g)->{if(key.target instanceof Arrow)light(g);});

        previews.entrySet().removeIf(e->e.getValue()<=time||Bukkit.getPlayer(e.getKey())==null);
        var ids=new HashSet<>(previews.keySet());
        sessions.forEach((id,r)->{if(r.mode==RaceMode.ELYTRA&&r.racing()&&r.phase!=Races.Phase.FINISHING)ids.add(id);});
        if(ids.isEmpty()&&groups.isEmpty())return;
        var wanted=new HashMap<Visual,Set<Player>>();
        for(var id:ids){
            var p=Bukkit.getPlayer(id);if(p==null)continue;
            var r=sessions.get(id);
            Course.Ring current=null;
            if(r!=null&&r.mode==RaceMode.ELYTRA&&r.course!=null){
                if(!r.racing()||r.phase==Races.Phase.FINISHING||r.next>=r.course.checks().size())continue;
                var active=r.course.checks().get(r.next);
                gate(wanted,p,active);
                current=active.ring();
            }else if(previews.containsKey(id)){
                try{for(var g:Course.readChecks(plugin.getConfig(),RaceMode.ELYTRA))gate(wanted,p,g);}
                catch(IllegalArgumentException ignored){}
            }else continue;
            for(var a:arrows.values())if(a.world.equals(p.getWorld().getName())&&
                (current==null||current.near(a.x,a.y,a.z)))want(wanted,p,a,a.x,a.y,a.z);
        }
        groups.entrySet().removeIf(e->{
            var g=e.getValue();
            if((g.parts.isEmpty()&&tick>=g.retry)||!wanted.containsKey(e.getKey())||g.parts.stream().anyMatch(d->!d.isValid())){
                g.remove();return true;
            }
            return false;
        });
        for(var entry:wanted.entrySet()){
            var key=entry.getKey();var people=entry.getValue();
            World w=people.iterator().next().getWorld();
            Group g=groups.get(key);
            if(g==null){
                g=new Group();
                try{
                    if(key.target instanceof Arrow a)buildArrow(g,a,key.anchor);
                    else buildRing(g,((Course.Gate)key.target).ring(),key.anchor);
                }catch(RuntimeException error){
                    g.remove();g=new Group();plugin.getLogger().warning("指引生成失败 "+error.getMessage());
                }
                g.retry=tick+60;
                groups.put(key,g);
            }
            for(var id:List.copyOf(g.viewers)){
                var p=Bukkit.getPlayer(id);
                if(p==null||!people.contains(p)){
                    if(p!=null)for(var d:g.parts)p.hideEntity(plugin,d);
                    g.viewers.remove(id);
                }
            }
            for(var p:people)if(g.viewers.add(p.getUniqueId()))for(var d:g.parts)p.showEntity(plugin,d);
        }
    }
    void hide(Player p){
        for(var g:groups.values())if(g.viewers.remove(p.getUniqueId()))for(var d:g.parts)p.hideEntity(plugin,d);
    }
    void close(){groups.values().forEach(Group::remove);groups.clear();previews.clear();}
}
