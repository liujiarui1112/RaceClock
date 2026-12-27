package com.xauatcraft.raceclock;

import com.xauatcraft.minigame.GameChat;

import org.bukkit.*;

import org.bukkit.entity.*;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;
import org.joml.Matrix4f;
import java.util.*;
import java.util.function.Consumer;

final class FlightGuide {
    private static final String ROOT="flight-guide.arrows";
    private final JavaPlugin plugin;
    final FlightRecorder recorder;
    private List<Course.Gate> allChecks;
    private Course.FinishFrame finish;
    // Races keep a snapshot of geometry. Resolve live links by ring, never by a
    // potentially renumbered index from the current editor configuration.
    private final Map<Course.Ring, Course.Gate> gatesByRing = new HashMap<>();
    private final Map<Integer, Set<Integer>> checkpointsByArrow = new HashMap<>();
    private final Map<Integer,Arrow> arrows=new TreeMap<>();
    // Explicit selections last until switched off. Only the legacy full preview times out.
    private record Preview(long until, List<Integer> explicit, Map<Course.Ring, Boolean> rings, Set<Integer> visible) {
        boolean selected() { return !explicit.isEmpty() || !rings.isEmpty(); }
    }
    private final Map<UUID, Preview> previews = new HashMap<>();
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
        recorder = new FlightRecorder(plugin);
        try {
            updateFinish(Course.FinishFrame.read(plugin.getConfig()));
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning(e.getMessage());
        }
        var root=plugin.getConfig().getConfigurationSection(ROOT);
        if(root!=null)for(String key:root.getKeys(false)){
            var s=root.getConfigurationSection(key);
            if(s==null||!key.matches("[0-9]{1,9}"))continue;
            int id=Integer.parseInt(key);
            arrows.put(id,new Arrow(id,s.getString("world",""),s.getDouble("x"),s.getDouble("y"),s.getDouble("z"),Heading.read(s)));
        }
    }

    void updateFinish(Course.FinishFrame frame) {
        finish = frame;
    }

    // Update the live index on editor operations instead of reparsing YAML each tick.
    void updateCheckpoints(List<Course.Gate> points) {
        allChecks = List.copyOf(points);
        gatesByRing.clear();
        checkpointsByArrow.clear();
        for (int i = 0; i < points.size(); i++) {
            var point = points.get(i);
            gatesByRing.put(point.ring(), point);
            for (int arrow : point.arrows())
                checkpointsByArrow.computeIfAbsent(arrow, key -> new LinkedHashSet<>()).add(i + 1);
        }
        prunePreviews();
    }

    private List<Course.Gate> allCheckpoints() {
        if (allChecks == null) {
            try {
                updateCheckpoints(Course.readChecks(plugin.getConfig(), RaceMode.ELYTRA));
            } catch (IllegalArgumentException error) {
                plugin.getLogger().warning("无法读取飞行检查点，仍显示路线箭头。" + error.getMessage());
                allChecks = List.of();
            }
        }
        return allChecks;
    }

    List<String> suggestLinks(String[] args) {
        return FlightLinks.suggest(args, arrows.keySet(), allCheckpoints().size());
    }

    void links(CommandSender sender, String[] args) {
        if (args.length > 0 && (FlightLinks.previewKind(args[0]) ||
                args[0].equalsIgnoreCase("all") || args[0].equalsIgnoreCase("off"))) {
            if (!(sender instanceof Player player)) throw new IllegalArgumentException("请在游戏中预览。");
            preview(player, args);
            return;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("list")) {
            var points = allCheckpoints();
            if (args.length > 1) {
                var query = args.clone();
                query[0] = "checkpoint";
                for (int number : FlightLinks.Selection.parse(query, arrows.keySet(), points.size()).checkpoints())
                    describeCheckpoint(sender, number);
                return;
            }
            var unused = new TreeSet<>(arrows.keySet());
            GameChat.send(sender, "飞行大赛共 " + points.size() + " 个检查点，" + arrows.size() + " 组箭头。");
            for (int i = 0; i < points.size(); i++) {
                describeCheckpoint(sender, i + 1);
                unused.removeAll(points.get(i).arrows());
            }
            if (!unused.isEmpty()) GameChat.send(sender, "未绑定的箭头 " + unused + " 不向参赛者显示。");
            return;
        }
        var change = FlightLinks.parse(args);
        applyLinks(change);
        plugin.saveConfig();
        String message = change.checkpoint() == 0 ? " 已解除全部绑定。"
                : change.disconnect() ? " 已解除与检查点 " + change.checkpoint() + " 的绑定。"
                : " 已绑定检查点 " + change.checkpoint() + "，保留其他绑定。";
        GameChat.send(sender, "箭头 " + change.ids() + message);
    }

    private void applyLinks(FlightLinks change) {
        var config = plugin.getConfig();
        var points = Course.readChecks(config, RaceMode.ELYTRA);
        var updated = change.apply(points, id -> {
            var arrow = arrows.get(id);
            return arrow == null ? null : arrow.world;
        });
        String base = RaceMode.ELYTRA.path() + ".checkpoints.";
        for (int i = 0; i < points.size(); i++) {
            var ids = updated.get(i).arrows();
            if (!ids.equals(points.get(i).arrows()))
                config.set(base + (i + 1) + ".arrows", ids.isEmpty() ? null : ids);
        }
        updateCheckpoints(updated);
    }

    private void describeCheckpoint(CommandSender sender, int number) {
        GameChat.send(sender, "检查点 " + number + " " + FlightLinks.describe(allCheckpoints().get(number - 1)));
    }

    // Resolve the union only on edits or selection, not every tick. A shared arrow is rendered once.
    private Preview selectionView(List<Integer> explicit, Map<Course.Ring, Boolean> rings) {
        var selected = explicit.stream().filter(arrows::containsKey).toList();
        var visible = new LinkedHashSet<>(selected);
        var retained = new LinkedHashMap<Course.Ring, Boolean>();
        rings.forEach((ring, linked) -> {
            var point = gatesByRing.get(ring);
            if (point == null) return;
            retained.put(ring, linked);
            if (linked) visible.addAll(point.arrows());
        });
        return new Preview(Long.MAX_VALUE, selected, Map.copyOf(retained), Set.copyOf(visible));
    }

    private void prunePreviews() {
        // Retain physical rings across checkpoint renumbering.
        previews.replaceAll((id, view) -> view.selected() ? selectionView(view.explicit(), view.rings()) : view);
        previews.values().removeIf(view -> view.until() == Long.MAX_VALUE && !view.selected());
    }

    void preview(Player p, String... args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("off")) {
            previews.remove(p.getUniqueId());
            GameChat.send(p, "已关闭本人预览。");
            return;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("all")) {
            previews.put(p.getUniqueId(), new Preview(time + 600, List.of(), Map.of(), Set.of()));
            GameChat.send(p, "30 秒内仅向你预览附近的箭头、检查点和终点框。");
            return;
        }
        var points = allCheckpoints();
        var selection = FlightLinks.Selection.parse(args, arrows.keySet(), points.size());
        var rings = new LinkedHashMap<Course.Ring, Boolean>();
        for (int number : selection.checkpoints()) {
            rings.put(points.get(number - 1).ring(), selection.withArrows().contains(number));
            describeCheckpoint(p, number);
        }
        previews.put(p.getUniqueId(), selectionView(selection.arrows(), rings));
        String labels = (selection.arrows().isEmpty() ? "" : "箭头 " + FlightLinks.numbers(selection.arrows()) + " ")
                + (rings.isEmpty() ? "" : "圆环 " + FlightLinks.numbers(selection.checkpoints()));
        GameChat.send(p, "本人预览 " + labels.strip() + "。仅显示已加载区域，输入 /elytra off 关闭。");
    }

    void command(Player p,String[] args){
        String op=args.length>3?args[3].toLowerCase(Locale.ROOT):"";
        int id=0;
        if(Set.of("set","remove").contains(op)){
            if(args.length!=5||!args[4].matches("[0-9]{1,9}")||!arrows.containsKey(id=Integer.parseInt(args[4])))
                throw new IllegalArgumentException("请用 list 查看有效的箭头编号。");
        }else if(args.length!=4)op="";
        var cfg=plugin.getConfig();
        allCheckpoints();
        switch(op){
            case "list" -> {
                GameChat.send(p, "已设置 "+arrows.size()+" 组飞行箭头。");
                for (var a : arrows.values()) {
                    var points = checkpointsByArrow.getOrDefault(a.id, Set.of());
                    GameChat.send(p, a.info() + (points.isEmpty() ? "  未绑定" : "  检查点 " + points));
                }
                return;
            }
            case "off" -> { preview(p, "off"); return; }
            case "remove" -> {
                applyLinks(new FlightLinks(Set.of(id), 0, true));
                arrows.remove(id);prunePreviews();cfg.set(ROOT+"."+id,null);plugin.saveConfig();
                GameChat.send(p, "已删除箭头 #"+id);return;
            }
            case "add","set" -> {
                if(op.equals("add")){
                    id=cfg.getInt("flight-guide.last-id",0)+1;
                    while(arrows.containsKey(id))id++;
                    cfg.set("flight-guide.last-id",id);
                }
                if (op.equals("set") && checkpointsByArrow.containsKey(id) && !arrows.get(id).world.equals(p.getWorld().getName()))
                    throw new IllegalArgumentException("跨世界移动前请先执行 /elytra " + id + " disconnect。");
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
        if (op.equals("preview") || !previews.containsKey(p.getUniqueId()) || !previews.get(p.getUniqueId()).selected())
            preview(p, "all");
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

    private void buildFinish(Group group, Course.FinishFrame frame, Location origin) {
        float outer = (float) Course.FinishFrame.HALF, inner = (float) Course.FinishFrame.OPEN;
        float edge = (float) Course.FinishFrame.BORDER;
        var plane = offset(origin, frame.x(), frame.y(), frame.z())
                .rotateY((float) -Math.toRadians(frame.yaw()));
        // Four non-overlapping bars. The horizontal pair includes the corners.
        for (int i = 0; i < 4; i++) {
            boolean horizontal = i < 2;
            float side = (i % 2 == 0) ? -outer : inner;
            var transform = new Matrix4f(plane)
                    .translate(horizontal ? -outer : side, horizontal ? side : -inner, -.5f)
                    .scale(horizontal ? 2 * outer : edge, horizontal ? edge : 2 * inner, 1);
            part(group, origin, d -> {
                d.setBlock(Material.YELLOW_STAINED_GLASS.createBlockData());
                d.setGlowColorOverride(Color.fromRGB(255, 196, 12));
                d.setBrightness(new Display.Brightness(15, 15));
                d.setTransformationMatrix(transform);
            });
        }
    }

    private void showFinish(Map<Visual, Set<Player>> wanted, Player p, Location view, Course.FinishFrame frame) {
        if (frame != null && p.getWorld().getName().equals(frame.world()))
            want(wanted, p, view, frame, frame.x(), frame.y(), frame.z());
    }

    // Share a nearby tracking anchor; the display transformation stays at the real target.
    private record Visual(Object target,Location anchor){}
    private boolean sent(Player p,int x,int z){
        return loaded(p.getWorld(),x,z)&&p.isChunkSent(Chunk.getChunkKey(x>>4,z>>4));
    }
    private boolean want(Map<Visual,Set<Player>> wanted,Player p,Location view,Object target,double x,double y,double z){
        if(!sent(p,(int)Math.floor(x),(int)Math.floor(z)))return false;
        Location anchor=new Location(p.getWorld(),x,y,z);
        if(anchor.distanceSquared(view)>48*48){
            int ax=(view.getBlockX()>>5)*32+16,az=(view.getBlockZ()>>5)*32+16;
            if(!sent(p,ax,az)){ax=view.getBlockX()|7;az=view.getBlockZ()|7;}
            if(!sent(p,ax,az))return false;
            anchor=new Location(p.getWorld(),ax,(view.getBlockY()>>5)*32+16,az);
        }
        wanted.computeIfAbsent(new Visual(target,anchor),k->new HashSet<>()).add(p);
        return true;
    }
    private boolean gate(Map<Visual,Set<Player>> wanted,Player p,Location view,Course.Gate gate){
        if(!p.getWorld().getName().equals(gate.low().world()))return false;
        var ring=gate.ring();
        return want(wanted,p,view,gate,ring.x(),ring.y(),ring.z());
    }

    private void showArrow(Map<Visual, Set<Player>> wanted, Player p, Location view, Arrow arrow) {
        if (arrow != null && arrow.world.equals(p.getWorld().getName()))
            want(wanted, p, view, arrow, arrow.x, arrow.y, arrow.z);
    }

    void tick(long tick,Map<UUID,Races.Session> sessions){
        time=tick;
        if(tick%8==0)groups.forEach((key,g)->{if(key.target instanceof Arrow)light(g);});

        previews.entrySet().removeIf(e->e.getValue().until()<=time||Bukkit.getPlayer(e.getKey())==null);
        var ids=new HashSet<>(previews.keySet());
        UUID camera = recorder.id();
        if (camera != null && Bukkit.getPlayer(camera) != null) ids.add(camera);
        sessions.forEach((id, r) -> {
            if (r.mode == RaceMode.ELYTRA && (r.phase == Races.Phase.WATCHING
                    || (r.racing() && r.phase != Races.Phase.FINISHING))) ids.add(id);
        });
        if(ids.isEmpty()&&groups.isEmpty())return;
        if (!ids.isEmpty()) allCheckpoints();
        var wanted=new HashMap<Visual,Set<Player>>();
        for(var id:ids){
            var p=Bukkit.getPlayer(id);if(p==null)continue;
            var r=sessions.get(id);
            boolean spectating = r != null && r.mode == RaceMode.ELYTRA && r.phase == Races.Phase.WATCHING;
            // Follow the observer's own tracking position and sent chunks, even while attached.
            Location view = p.getLocation();
            boolean inFlight = r != null && r.mode == RaceMode.ELYTRA && r.course != null;
            var preview = previews.get(id);
            if (!inFlight && preview != null && preview.selected()) {
                for (var ring : preview.rings().keySet()) gate(wanted, p, view, gatesByRing.get(ring));
                for (int arrow : preview.visible()) showArrow(wanted, p, view, arrows.get(arrow));
            } else if (spectating || id.equals(camera) || (!inFlight && preview != null)) {
                for (var g : allCheckpoints()) gate(wanted, p, view, g);
                for (var a : arrows.values()) showArrow(wanted, p, view, a);
                showFinish(wanted, p, view, finish);
            } else if (inFlight && r.racing() && r.phase != Races.Phase.FINISHING) {
                if (r.next >= r.course.checks().size()) {
                    if (r.phase != Races.Phase.FROZEN) showFinish(wanted, p, view, r.course.finish().frame());
                    continue;
                }
                var active = r.course.checks().get(r.next);
                var ring = active.ring();
                if (!gate(wanted, p, view, active)) continue;
                var current = gatesByRing.get(ring);
                if (current == null) continue;
                for (int number : current.arrows())
                    showArrow(wanted, p, view, arrows.get(number));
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
            Group g=groups.get(key);
            if(g==null){
                g=new Group();
                try{
                    if(key.target instanceof Arrow a)buildArrow(g,a,key.anchor);
                    else if (key.target instanceof Course.FinishFrame frame) buildFinish(g, frame, key.anchor);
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
    void disconnected(Player player) {
        UUID id = player.getUniqueId();
        previews.remove(id);
        for (Group g : groups.values()) g.viewers.remove(id);
    }

    void hide(Player p){
        if (p.getUniqueId().equals(recorder.id())) return;
        for(var g:groups.values())if(g.viewers.remove(p.getUniqueId()))for(var d:g.parts)p.hideEntity(plugin,d);
    }
    void close(){groups.values().forEach(Group::remove);groups.clear();previews.clear();}
}
