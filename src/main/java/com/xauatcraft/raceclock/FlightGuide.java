package com.xauatcraft.raceclock;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.joml.Matrix4f;
import java.util.*;
import java.util.function.Consumer;

final class FlightGuide {
    private static final String ROOT="flight-guide.arrows";
    private static final String[] COMPASS={"南","西","北","东"};
    private final JavaPlugin plugin;
    private final Map<Integer,Arrow> arrows=new TreeMap<>();
    private final Map<UUID,Long> previews=new HashMap<>();
    private final Map<Object,Group> groups=new HashMap<>();
    private long time;
    private record Arrow(int id,String world,double x,double y,double z,int face){
        double distance(Location l){
            double a=x-l.getX(),b=y-l.getY(),c=z-l.getZ();
            return a*a+b*b+c*c;
        }
        String info(){return String.format(Locale.ROOT,"#%d %s (%.1f, %.1f, %.1f) 朝%s",id,world,x,y,z,COMPASS[face]);}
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
            arrows.put(id,new Arrow(id,s.getString("world",""),s.getDouble("x"),s.getDouble("y"),s.getDouble("z"),Math.floorMod(s.getInt("face"),4)));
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
                p.sendMessage("已设置 "+arrows.size()+" 组飞行箭头。");
                arrows.values().forEach(a->p.sendMessage(a.info()));
                return;
            }
            case "off" -> {previews.remove(p.getUniqueId());hide(p);p.sendMessage("已关闭本人预览。");return;}
            case "remove" -> {
                arrows.remove(id);cfg.set(ROOT+"."+id,null);plugin.saveConfig();
                p.sendMessage("已删除箭头 #"+id);return;
            }
            case "add","set" -> {
                if(op.equals("add")){
                    id=cfg.getInt("flight-guide.last-id",0)+1;
                    while(arrows.containsKey(id))id++;
                    cfg.set("flight-guide.last-id",id);
                }
                var l=p.getLocation();
                int face=Math.floorMod(Math.round(l.getYaw()/90f),4);
                var a=new Arrow(id,p.getWorld().getName(),l.getX(),l.getY(),l.getZ(),face);
                arrows.put(id,a);
                var s=cfg.createSection(ROOT+"."+id);
                s.set("world",a.world);s.set("x",a.x);s.set("y",a.y);s.set("z",a.z);s.set("face",face);
                plugin.saveConfig();p.sendMessage("已保存 "+a.info()+"，请从侧面查看。");
            }
            case "preview" -> {}
            default -> throw new IllegalArgumentException("/raceclock admin elytra arrow add | set 编号 | list | remove 编号 | preview | off");
        }
        previews.put(p.getUniqueId(),time+600);
        p.sendMessage("30 秒内仅向你预览附近箭头及检查点。");
    }

    private static boolean loaded(World w,int x,int z){return w.isChunkLoaded(x>>4,z>>4);}
    private void part(Group g,Location l,Consumer<BlockDisplay> setup){
        g.parts.add(l.getWorld().spawn(l,BlockDisplay.class,d->{
            d.setPersistent(false);d.setVisibleByDefault(false);d.setGlowing(true);
            d.setViewRange(2);setup.accept(d);
        }));
    }
    private void buildArrow(Group g,Arrow a,World w){
        float yaw=(float)Math.toRadians(90-90*a.face);
        for(int i=0;i<3;i++)for(int side:new int[]{-1,1}){
            float x=2-6.5f*i;
            var origin=new Location(w,a.x+x*Math.cos(yaw),a.y,a.z-x*Math.sin(yaw));
            float tilt=(float)Math.atan2(side*8,9);
            part(g,origin,d->{
                d.setBlock(Material.RED_STAINED_GLASS.createBlockData());
                d.setTransformationMatrix(new Matrix4f().rotateY(yaw).rotateZ(tilt)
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

    // Flood the opening on the central cross section. Only face-adjacent solids form its rim.
    static List<Block> rim(World w,Course.Gate gate){
        var lo=gate.low();var hi=gate.high();
        int[] base={lo.x(),lo.y(),lo.z()},span={hi.x()-lo.x(),hi.y()-lo.y(),hi.z()-lo.z()};
        int n=span[0]<span[2]?0:2;
        if(span[1]<span[n])n=1;
        int u=(n+1)%3,v=(n+2)%3;
        if(span[u]>95||span[v]>95)return List.of();
        base[n]+=span[n]/2;
        int width=span[u]+3,height=span[v]+3;
        Block[] grid=new Block[width*height];
        int[] pos=base.clone();
        for(int y=0;y<height;y++)for(int x=0;x<width;x++){
            pos[u]=base[u]+x-1;pos[v]=base[v]+y-1;
            if(pos[1]<w.getMinHeight()||pos[1]>=w.getMaxHeight()||!loaded(w,pos[0],pos[2]))return List.of();
            grid[y*width+x]=w.getBlockAt(pos[0],pos[1],pos[2]);
        }
        int seed=height/2*width+width/2;
        if(!grid[seed].isPassable())return List.of();
        boolean[] seen=new boolean[grid.length];
        var queue=new ArrayDeque<Integer>();queue.add(seed);seen[seed]=true;
        var edge=new ArrayList<Block>();
        int[] offsets={-1,1,-width,width};
        while(!queue.isEmpty()){
            int i=queue.remove();
            for(int delta:offsets){
                int j=i+delta;
                if(seen[j])continue;
                seen[j]=true;
                Block b=grid[j];
                if(!b.isPassable()){
                    if(edge.size()>=384)return List.of();
                    edge.add(b);
                }else if(j%width!=0&&j%width!=width-1&&j>=width&&j<grid.length-width)queue.add(j);
            }
        }
        return edge;
    }

    private void buildRim(Group g,Course.Gate gate,World w){
        for(Block b:rim(w,gate)){
            part(g,b.getLocation().add(-.005,-.005,-.005),d->{
                d.setBlock(b.getBlockData());d.setBrightness(new Display.Brightness(15,15));
                d.setGlowColorOverride(Color.AQUA);
                d.setTransformationMatrix(new Matrix4f().scaling(1.01f));
            });
        }
    }
    private void want(Map<Object,Set<Player>> wanted,Object key,Player p){
        wanted.computeIfAbsent(key,k->new HashSet<>()).add(p);
    }
    private void gate(Map<Object,Set<Player>> wanted,Player p,Course.Gate gate){
        var l=p.getLocation();
        if(!p.getWorld().getName().equals(gate.low().world()))return;
        var a=gate.low();var b=gate.high();
        if(l.distanceSquared(new Location(p.getWorld(),(a.x()+b.x()+1)*.5,(a.y()+b.y()+1)*.5,(a.z()+b.z()+1)*.5))<=4096)
            want(wanted,gate,p);
    }
    void tick(long tick,Map<UUID,Races.Session> sessions){
        time=tick;
        if(tick%8==0)groups.forEach((key,g)->{if(key instanceof Arrow)light(g);});
        if(tick%5!=0)return;
        previews.entrySet().removeIf(e->e.getValue()<=time||Bukkit.getPlayer(e.getKey())==null);
        var ids=new HashSet<>(previews.keySet());
        sessions.forEach((id,r)->{if(r.mode==RaceMode.ELYTRA&&r.racing()&&r.phase!=Races.Phase.FINISHING)ids.add(id);});
        if(ids.isEmpty()&&groups.isEmpty())return;
        var wanted=new HashMap<Object,Set<Player>>();
        for(var id:ids){
            var p=Bukkit.getPlayer(id);if(p==null)continue;
            var l=p.getLocation();
            arrows.values().stream().filter(a->a.world.equals(p.getWorld().getName())&&a.distance(l)<=4096)
                .sorted(Comparator.comparingDouble(a->a.distance(l))).limit(4).forEach(a->want(wanted,a,p));
            var r=sessions.get(id);
            if(r!=null&&r.mode==RaceMode.ELYTRA&&r.course!=null&&r.next<r.course.checks().size())
                gate(wanted,p,r.course.checks().get(r.next));
            if(previews.containsKey(id)){
                try{for(var g:Course.readChecks(plugin.getConfig(),RaceMode.ELYTRA))gate(wanted,p,g);}
                catch(IllegalArgumentException ignored){}
            }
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
                    if(key instanceof Arrow a){
                        if(!loaded(w,(int)Math.floor(a.x+10),(int)Math.floor(a.z-10))
                            ||!loaded(w,(int)Math.floor(a.x-10),(int)Math.floor(a.z+10))
                            ||!loaded(w,(int)Math.floor(a.x-10),(int)Math.floor(a.z-10))
                            ||!loaded(w,(int)Math.floor(a.x+10),(int)Math.floor(a.z+10)))continue;
                        buildArrow(g,a,w);
                    }else buildRim(g,(Course.Gate)key,w);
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
