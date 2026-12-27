import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.struct.StringMap;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.core.GameState;
import mindustry.ctype.ContentType;
import mindustry.entities.bullet.ArtilleryBulletType;
import mindustry.entities.bullet.EmptyBulletType;
import mindustry.game.Gamemode;
import mindustry.game.MapObjectives.ShapeMarker;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.Bullet;
import mindustry.gen.Groups;
import mindustry.io.JsonIO;
import mindustry.io.MapIO;
import mindustry.logic.LAssembler;
import mindustry.maps.Map;
import mindustry.world.Build;
import mindustry.world.blocks.defense.ForceProjector;
import mindustry.world.blocks.defense.ForceProjector.ForceBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.storage.CoreBlock;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.function.BooleanSupplier;

import static mindustry.Vars.*;
import static mindustry.content.Blocks.*;

/** Desktop 160.9. Stage with tide_duel.py --strait, then run TideStrait STRAIT_ASSETS OUT.msav SCRATCH. */
public class TideStrait extends PlantagoRender {
    static Fi output, scratch;
    static final int widthTiles = TideStraitTerrain.WIDTH, heightTiles = TideStraitTerrain.HEIGHT;
    static final int coreX = TideStraitTerrain.CORE, redX = widthTiles - 1 - coreX;
    static final String patch = "patch-strait-core.json";
    static final String shieldPatch = "patch-strait-ridges.json";
    static final String[] links = {"430185", "strait-v1"};
    static final LinkedHashMap<String,Integer> gunIds = new LinkedHashMap<>();
    static final String description =
        "[#ffd887]三汐海峡[]  ·  原子物态双队远海对决\n" +
        "[accent]需服务器加载配套海战脚本。[]请选择 PvP 模式，按服务器提示选舰。\n" +
        "[#71ceff]蓝队从西侧[]、[#ff8276]红队从东侧[]出航。每人每局仅一条命，战沉后观战。\n" +
        "争夺南部 A、中部 B 和北部 C 三片海域，进入圈内占点得分。两座核心只用于分队，禁止建造和拆除。\n" +
        "中央四座山脊设有中立护盾，可拦下双方炮弹。绕开护盾射击，或集火破盾。\n" +
        "舰队共享点亮，山脊阻挡海面视野，流云可越山侦察。主炮开火暴露 12 秒。\n" +
        "[scarlet]原地瞬转舰艏或瞬移属于作弊，检测到将强制脱控并转为观战，本局不可再上舰。[]";

    record View(String name, float x, float y, float zoom) {}
    final View[] views = {
        new View("overview",191.5f,143.5f,.5f),
        new View("middle",192,144,1.55f),
        new View("west",71,62,1.5f),
        new View("ridge",158,95,2.95f)
    };
    int frame;

    static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        try {
            start(args);
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }

    static void start(String[] args) throws Exception {
        if (args.length != 3) throw new IllegalArgumentException("TideStrait STRAIT_ASSETS OUT.msav SCRATCH");
        Path assets = Path.of(args[0]).toRealPath();
        output = new Fi(args[1]);
        scratch = new Fi(args[2]);
        scratch.mkdirs();
        // Keep the no-respawn patch local to this map. Copy into a new staging directory on each run.
        Path local = Files.createTempDirectory(scratch.file().toPath(), "strait-assets-");
        require(!local.startsWith(assets) && Files.isDirectory(assets.resolve("content")), "Invalid staging paths");
        try (var paths = Files.walk(assets)) {
            for (var it = paths.iterator(); it.hasNext();) {
                Path file = it.next(), target = local.resolve(assets.relativize(file));
                if (Files.isDirectory(file)) Files.createDirectories(target);
                else Files.copy(file, target);
            }
        }
        source = new Fi(local.toFile());
        source.child("patches").child(patch).writeString("""
            {"name":"三汐海峡 · 禁用核心机重生","block":{"core-nucleus":{"allowSpawn":false,"fogRadius":1}}}
            """,false,"UTF-8");
        source.child("patches").child(shieldPatch).writeString("""
            {"name":"三汐海峡 · 山脊护盾","block":{
              "force-projector":{"radius":%d,"shieldHealth":24000,"cooldownNormal":18,"cooldownBrokenBase":36,"targetable":false},
              "power-source":{"targetable":false}
            }}
            """.formatted(TideStraitTerrain.SHIELD_RADIUS*tilesize),false,"UTF-8");
        System.setProperty("mindustry.data.dir", scratch.child("client").absolutePath());
        var config = new SdlConfig();
        config.initialVisible = config.vSyncEnabled = false;
        config.disableAudio = true;
        config.width = 1536;
        config.height = 1152;
        new SdlApplication(new TideStrait(),config);
    }

    static Rules rules() {
        Rules r = Gamemode.pvp.apply(new Rules());
        r.pvp = r.possessionAllowed = true;
        r.waves = r.waveTimer = r.waveSending = r.canGameOver = r.pvpAutoPause = false;
        r.coreCapture = r.fire = r.lighting = r.randomWaveAI = false;
        r.fog = true;
        r.staticFog = false;
        r.dynamicColor = Color.clear.cpy();
        r.derelictRepair = false;
        r.spawns.clear();
        r.loadout.clear();
        r.blockWhitelist = r.hideBannedBlocks = true;
        r.bannedBlocks.clear();
        r.coreBuildAndConfig = r.allowEnvironmentDeconstruct = r.schematicsAllowed = false;
        r.logicUnitBuild = r.logicUnitDeconstruct = r.allowEditWorldProcessors = false;
        r.buildSpeedMultiplier = r.deconstructRefundMultiplier = 0;
        r.blockHealthMultiplier = 1000000;
        for (var team : new Team[]{Team.sharded,Team.crux}) {
            var t = r.teams.get(team);
            t.buildAi = t.rtsAi = t.aiCoreSpawn = t.prebuildAi = false;
            t.protectCores = true;
            // Applying the built-in PvP preset resets global build speed, so lock both teams as well.
            t.buildSpeedMultiplier = 0;
        }
        r.tags.put("@mapScript",links[0]);
        r.tags.put("tide-mode",links[1]);
        return r;
    }

    static void line(StringBuilder b, int id, int x, int y, int x2, int y2, String color, float stroke) {
        b.append("makemarker line "+id+" 0 0 true\nsetmarker posi "+id+" 0 "+x+" "+y+
            "\nsetmarker posi "+id+" 1 "+x2+" "+y2+"\nsetmarker color "+id+" %"+color+
            " 0 0\nsetmarker stroke "+id+" "+stroke+" 0 0\nsetmarker outline "+id+
            " 0 0 0\nsetmarker drawLayer "+id+" 26 0 0\n");
    }

    static void label(StringBuilder b, int id, int x, int y, float size, String caption) {
        b.append("makemarker text "+id+" "+x+" "+y+" true\nsetmarker drawLayer "+id+
            " 156 0 0\nsetmarker fontSize "+id+" "+size+" 0 0\nprint \""+caption+
            "\"\nsetmarker flushText "+id+" 0 0 0\n");
    }

    static void program(int x, Team team, StringBuilder b) {
        var code = b.append("stop\n").toString();
        var parsed = LAssembler.read(code,true);
        require(parsed.size == code.lines().filter(l -> !l.endsWith(":")).count(),"Truncated marker program");
        var tile = world.tile(x,8);
        tile.setBlock(worldProcessor,team);
        var proc = (LogicBuild)tile.build;
        proc.updateCode(LAssembler.write(parsed),false,null);
        require(proc.executor.instructions.length == parsed.size,"Missing marker instructions");
        for (var ins : proc.executor.instructions)
            require(!ins.getClass().getSimpleName().equals("NoopI"),"Invalid marker instruction");
    }

    static void markers() {
        var zones = new StringBuilder("setrate 800\n");
        int n = 4310;
        for (int i = 0; i < TideStraitTerrain.ZONES.length; i++) {
            int x = TideStraitTerrain.CENTER, y = TideStraitTerrain.ZONES[i], id = 4300+i;
            // Shape positions are in tiles but radius and stroke are in world units.
            zones.append("makemarker shape "+id+" "+x+" "+y+" true\nsetmarker shape "+id+
                " 96 0 0\nsetmarker outline "+id+" 0 0 0\nsetmarker color "+id+
                " %ffe2a3cf 0 0\nsetmarker radius "+id+" "+(TideStraitTerrain.RADIUS*tilesize)+
                " 0 0\nsetmarker stroke "+id+" 3.6 0 0\nsetmarker drawLayer "+id+
                " 26 0 0\nsetmarker minimap "+id+" 1 0 0\n");
            label(zones,4303+i,x,y+12,7f,"[#ffe2a3]"+(char)('A'+i));
            for(int sign : new int[]{-1,1}) {
                line(zones,n++,x+sign*18,y,x+sign*22,y,"ffe2a3ef",5);
                line(zones,n++,x,y+sign*18,x,y+sign*22,"ffe2a3ef",5);
            }
        }
        // Derelict buildings load disabled. Enable only the original neutral installations.
        zones.append("energize:\n");
        for (var ridge : TideStraitTerrain.SHIELDS) {
            for (int x : new int[]{ridge.powerX(),ridge.x()}) {
                zones.append("getblock building relay "+x+" "+ridge.y()+"\ncontrol enabled relay 1 0 0 0\n");
            }
        }
        zones.append("wait 1\njump energize always 0 0\n");
        program(coreX,Team.sharded,zones);

        var berths = new StringBuilder("setrate 800\n");
        for (int side : new int[]{1,-1}) {
            int x = side == 1 ? TideStraitTerrain.SPAWN : TideStraitTerrain.mirror(TideStraitTerrain.SPAWN);
            String color = side == 1 ? "71ceff" : "ff8276";
            label(berths,n++,x-3*side,144,5.25f,"[#"+color+"]"+(side==1 ? "蓝队" : "红队"));
            for (int y : TideStraitTerrain.ZONES) {
                for (int dy : new int[]{-4,4}) {
                    line(berths,n++,x+side*8,y+dy,x+side*12,y,color+"bf",4);
                    line(berths,n++,x+side*4,y+dy,x+side*8,y,color+"70",3);
                }
            }
        }
        program(redX,Team.crux,berths);
    }

    static void checkGuns(String phase) {
        // The server sends a bullet ID for each real shell. Both loaders must resolve the exact object.
        var found = new LinkedHashMap<String,Integer>();
        String[] classes = {"wake","flux","momentum","apex"};
        int[] expected = {1,2,8,9};
        int tubes = 0;
        for (int i=0; i<classes.length; i++) {
            var type = content.unit("dp-"+classes[i]);
            int count = 0;
            for (int mount=0; mount<type.weapons.size; mount++) {
                var proxy = type.weapons.get(mount).bullet;
                String key = type.name+"["+mount+"]";
                if (proxy.underwater) {
                    var flight = proxy.lightningType;
                    require(proxy instanceof EmptyBulletType && !proxy.collides && proxy.collidesGround &&
                        proxy.fragBullet != null && proxy.fragBullet.underwater && proxy.fragBullet.collides &&
                        flight != null && flight.underwater && !flight.collides && flight.damage == 0f,
                        "Missing network torpedo "+key);
                    for (var kind : java.util.List.of(flight, flight.fragBullet, flight.lightningType)) {
                        int id = kind.id;
                        require(id>=0 && !found.containsValue(id) && content.getByID(ContentType.bullet,id)==kind,
                            "Invalid torpedo ID "+id+" for "+key+" on "+phase);
                        found.put(key+(kind==flight ? "/torpedo" : kind==flight.fragBullet ? "/hit" : "/splash"),id);
                    }
                    tubes++;
                    continue;
                }
                require(!(proxy instanceof ArtilleryBulletType), "Unwrapped gun "+key+"; stage with --strait");
                if (!(proxy instanceof EmptyBulletType) || !(proxy.fragBullet instanceof ArtilleryBulletType real)) continue;
                require(proxy.fragBullets==0 && proxy.damage==0 && proxy.splashDamage==0 && !proxy.collides
                    && !proxy.absorbable && real.absorbable,
                    "Live proxy "+key);
                var flight = proxy.lightningType;
                require(flight instanceof ArtilleryBulletType && !flight.despawnHit && flight.hittable &&
                    flight.fragBullet instanceof EmptyBulletType && flight.fragBullets==0, "Missing flight or impact "+key);
                for (var kind : java.util.List.of(real,flight,flight.fragBullet)) {
                    int id = kind.id;
                    require(id>=0 && !found.containsValue(id) && content.getByID(ContentType.bullet,id)==kind,
                        "Invalid artillery ID "+id+" for "+key+" on "+phase);
                    found.put(key + (kind==real ? "/live" : kind==flight ? "/flight" : "/impact"),id);
                }
                count++;
            }
            require(count==expected[i],"Expected "+expected[i]+" proxy barrels on "+type+", got "+count);
        }
        require(tubes==2, "Expected two network torpedo launchers");
        if (gunIds.isEmpty()) gunIds.putAll(found);
        require(gunIds.equals(found),"Bullet IDs changed between loads: "+found);
        System.out.println(phase+" PROXY PASS "+found.size()+" unique weapon IDs "+found);
    }

    static void verifyMap() {
        require(world.width()==widthTiles && world.height()==heightTiles && !world.isInvalidMap(),"Bad dimensions");
        require(state.data.getMissingAssets().isEmpty(),"Missing embedded resources");
        require(state.data.getPatches().contains(p -> p.path.endsWith(patch)),"Missing no-spawn patch");
        require(state.data.getPatches().contains(p -> p.path.endsWith(shieldPatch)),"Missing ridge shield patch");
        for (var p : state.data.getPatches()) require(!p.error && p.warnings.isEmpty(),p.path+" "+p.warnings);
        for (var a : state.data.getContent()) require(!a.errored && !a.content.hasErrored(),a.path);
        require(!((CoreBlock)coreNucleus).allowSpawn, "Lobby cores still allow spawning");
        require(coreNucleus.fogRadius==1, "Missing permanent team fog refresh sources");
        for (var building : Groups.build) {
            if (building.block != coreNucleus)
                require(building.fogRadius()<=0, "Unexpected building vision from "+building.block);
        }
        for (String id : new String[]{"wake","flux","momentum","apex","frontier","cyanonorm",
                "wake-sinking","flux-sinking","momentum-sinking","apex-sinking",
                "frontier-saiun","frontier-equinox","frontier-wreck"})
            require(content.unit("dp-"+id).fogRadius==0, "Unexpected native scouting by "+id);
        var vision = content.unit("dp-strait-vision");
        require(vision!=null && vision.flying && vision.fogRadius==1 && !vision.physics &&
            !vision.playerControllable && !vision.logicControllable && !vision.useUnitCap &&
            !vision.killable && !vision.hittable && !vision.targetable && !vision.hoverable &&
            !vision.drawMinimap && !vision.drawBody && !vision.drawCell && vision.weapons.isEmpty() &&
            vision.abilities.isEmpty(), "Invalid scripted sight source");
        require(!forceProjector.targetable && !powerSource.targetable, "Ridge installations can be targeted");
        require(content.unit("dp-apex").range == 256*tilesize, "Expected long-range balance");
        require(Groups.unit.isEmpty(), "Unexpected preplaced units");
        for (int x=0; x<widthTiles; x++) for (int y=0; y<heightTiles; y++) {
            var t = world.tile(x,y);
            var other = world.tile(TideStraitTerrain.mirror(x),y);
            require(t.floor()==other.floor() && t.block()==other.block(),"Asymmetric tile "+x+","+y);
            if (TideStraitTerrain.spawnLane(minX(x),y))
                require(t.floor()==deepwater && t.block()==air, "Obstructed spawn");
            if (TideStraitTerrain.captureZone(x,y))
                require(t.floor().isLiquid && t.block()==air,"Obstructed capture zone");
        }
        for (var ridge : TideStraitTerrain.SHIELDS) {
            var shield = world.build(ridge.x(),ridge.y());
            var energy = world.build(ridge.powerX(),ridge.y());
            require(shield.block==forceProjector && energy.block==powerSource &&
                shield.team==Team.derelict && energy.team==Team.derelict,"Missing neutral projector "+ridge);
            for (int cy : TideStraitTerrain.ZONES)
                require(Math.hypot(ridge.x()-TideStraitTerrain.CENTER,ridge.y()-cy) >
                    TideStraitTerrain.RADIUS+TideStraitTerrain.SHIELD_RADIUS,"Shield intersects capture zone");
        }
    }

    static int minX(int x) {
        return Math.min(x,TideStraitTerrain.mirror(x));
    }

    static void checkLaunches() {
        // Exercise actual spawn and hull footprints only after writing and reloading the pristine map.
        var names = new String[]{"wake","flux","momentum","apex","frontier","cyanonorm"};
        for (var team : new Team[]{Team.sharded, Team.crux}) {
            int x = team==Team.sharded ? TideStraitTerrain.SPAWN : TideStraitTerrain.mirror(TideStraitTerrain.SPAWN);
            for (int i=0; i<names.length; i++) {
                int y = 54+i*36;
                var type = content.unit("dp-"+names[i]);
                require(type!=null, "Missing ship "+names[i]);
                var u = type.spawn(team,x*tilesize,y*tilesize);
                int margin = (int)Math.ceil(u.hitSize / (2*tilesize));
                require(u.isValid() && u.team==team && u.type==type, "Failed spawn "+names[i]);
                for(int dx=-margin; dx<=margin; dx++) for(int dy=-margin; dy<=margin; dy++)
                    require(world.tile(x+dx,y+dy).floor()==deepwater && u.canPass(x+dx,y+dy),"Blocked hull "+type);
                System.out.println("LAUNCH "+team+" "+type+" "+x+","+y+" hitSize="+u.hitSize);
                u.remove();
            }
        }
    }

    static void simulate(int ticks) {
        for (int i=0; i<ticks; i++) logic.update();
    }

    // FogControl throttles its worker using wall time. Wait for the published team
    // bitmap, not an arbitrary number of simulation ticks, and keep the ships still.
    static void awaitFog(BooleanSupplier ready, String reason) throws InterruptedException {
        long end = Time.millis()+3000;
        do {
            state.teams.updateTeamStats();
            fogControl.update();
            if (ready.getAsBoolean()) return;
            Thread.sleep(5);
        } while (Time.millis()<end);
        throw new AssertionError("Fog did not update: "+reason);
    }

    static void checkVision() throws InterruptedException {
        for (var team : new Team[]{Team.sharded,Team.crux}) {
            var enemy = team==Team.sharded ? Team.crux : Team.sharded;
            var core = team.core();
            awaitFog(() -> fogControl.isVisible(team,core.x,core.y),"home core "+team);
            var sight = content.unit("dp-strait-vision").spawn(team,core.x,core.y);
            sight.damage(1000000);
            require(sight.isValid() && sight.health==sight.maxHealth, "Damageable sight source");
            for (String id : new String[]{"wake","flux","momentum","apex","frontier"}) {
                var hull = content.unit("dp-"+id).spawn(enemy,192*tilesize,144*tilesize);
                require(!hull.inFogTo(enemy) && hull.inFogTo(team) && hull.isSyncHidden(team),
                    "Wrong initial visibility for "+id);
                sight.set(hull.x+(hull.hitSize<=16 ? 0 : hull.hitSize/2),hull.y);
                awaitFog(() -> !hull.inFogTo(team) && !hull.isSyncHidden(team),"spot "+id);
                require(!fogControl.isVisible(enemy,hull.x,hull.y), "Unwanted native vision from "+id);
                sight.set(core);
                awaitFog(() -> hull.inFogTo(team) && hull.isSyncHidden(team),"hide "+id);
                hull.remove();
            }
            sight.remove();
            System.out.println("FOG PASS "+team+" five hulls hidden -> spotted -> hidden, fixed core sight");
        }
    }

    static void checkRidges() {
        var projector = (ForceProjector)forceProjector;
        require(projector.shieldHealth==24000 && projector.cooldownNormal==18 &&
            projector.cooldownBrokenBase==36, "Incorrect shield endurance");
        var main = content.unit("dp-apex").weapons;
        for (var ridge : TideStraitTerrain.SHIELDS) {
            var shield = (ForceBuild)world.build(ridge.x(),ridge.y());
            int dir = ridge.x()<TideStraitTerrain.CENTER ? 1 : -1;
            var team = dir==1 ? Team.sharded : Team.crux;
            int x = (ridge.x()-dir*24)*tilesize, y = ridge.y()*tilesize, angle = dir==1 ? 0 : 180;
            var proxy = main.first().bullet;
            // Control shots: the visual proxy crosses the field, and a live shell crosses the B lane.
            Bullet sample = proxy.create(null,team,x,y,angle);
            Bullet clear = proxy.fragBullet.create(null,team,x,144*tilesize,angle);
            simulate(150);
            for (var b : new Bullet[]{sample,clear}) {
                require(b.isAdded() && !b.absorbed && (b.x-shield.x)*dir>projector.radius,
                    "Blocked control shot at "+ridge+" "+b.type);
                b.remove();
            }
            require(shield.buildup<=0, "Proxy depleted a shield");
            var salvo = new ArrayList<Bullet>();
            for (var w : main) {
                if (w.bullet.fragBullet instanceof ArtilleryBulletType real)
                    salvo.add(real.create(null,team,x,y,angle));
            }
            require(salvo.size()==9, "Expected nine Apex barrels");
            for (int i=0; i<90 && !salvo.isEmpty(); i++) {
                simulate(1);
                salvo.removeIf(b -> !b.isAdded() && b.absorbed);
            }
            require(salvo.isEmpty() && !shield.broken && shield.buildup>15000,
                "Failed to absorb a full broadside at "+ridge+" remaining="+salvo.size()+" load="+shield.buildup);
            float load = shield.buildup;
            simulate(30);
            require(shield.buildup<load, "No passive shield recharge");
            System.out.println("SHIELD PASS "+team+" "+ridge+" absorbed 9/9 load="+load+
                " after30="+shield.buildup+" proxy and clear lane passed");
        }
        var first = TideStraitTerrain.SHIELDS[0];
        var shield = (ForceBuild)world.build(first.x(),first.y());
        // Overload one shield and check it reforms without an external item or liquid supply.
        for (int i=0; i<16; i++)
            main.first().bullet.fragBullet.create(null,Team.crux,shield.x+24*tilesize,shield.y,180);
        simulate(40);
        require(shield.broken,"Concentrated fire did not break the shield");
        simulate(900);
        require(!shield.broken && shield.realRadius()>projector.radius-.1f,"Broken shield failed to recover");
        // Active teams include every team owning a building. Only teams with a core can join PvP.
        var neutral = Team.derelict.data();
        require(!neutral.isAlive() && neutral.cores.isEmpty() && neutral.players.isEmpty() && neutral.units.isEmpty()
            && neutral.buildings.size==2*TideStraitTerrain.SHIELDS.length, "Unexpected derelict assets");
        require(state.teams.getActive().count(t -> t.hasCore())==2 && Team.sharded.cores().size==1
            && Team.crux.cores().size==1 && Groups.unit.isEmpty(), "Unexpected combat teams or units");
        require(!state.gameOver && !state.rules.canGameOver && state.rules.pvp, "Neutral defenses changed PvP outcome");
        System.out.println("SHIELD PASS overload and recovery, two core teams, derelict has "+
            neutral.buildings.size+" buildings and zero cores, units or players, PvP still running");
    }

    static void verifyRules(Rules r) {
        require(r.fog && !r.staticFog && r.dynamicColor.a==0, "Expected fog with a clear sea chart");
        require(r.pvp && r.possessionAllowed && !r.waves && !r.waveTimer && !r.waveSending && !r.canGameOver,
            "Invalid PvP or wave rules");
        require(links[0].equals(r.tags.get("@mapScript")) && links[1].equals(r.tags.get("tide-mode")),"Missing server tags");
        require(r.blockWhitelist && r.isBanned(copperWall) && !r.allowEnvironmentDeconstruct, "Build rules changed");
        for (var team : new Team[]{Team.sharded,Team.crux}) {
            int x = team == Team.sharded ? coreX : redX;
            var t = r.teams.get(team);
            require(!t.aiCoreSpawn && !t.buildAi && !t.rtsAi && r.buildSpeed(team)==0, "Unexpected AI or build speed");
            require(team.cores().size==1 && team.core()==world.build(x,coreX),"Wrong lobby core "+team);
            require(!Build.validBreak(team,x,coreX) && !Build.validBreak(team,x,8),"Player can dismantle lobby");
            require(r.blockHealth(team)>=1000000, "Unprotected core");
        }
    }

    static void buildMap() throws Exception {
        logic.reset();
        loadAssets();
        state.rules = rules();
        world.beginMapLoad();
        world.resize(widthTiles,heightTiles).fill();
        TideStraitTerrain.build();
        world.endMapLoad();
        markers();
        var tags = new StringMap();
        tags.put("name","[#8abcd1]原子物态[] · [#ffe2a3]三汐海峡[] · 远海对决");
        tags.put("author","IliaryLS");
        tags.put("description",description);
        tags.put("genfilters","[]");
        tags.put("rules",JsonIO.write(state.rules));
        MapIO.writeMap(output,new Map(tags),true);
        System.out.println("WROTE "+output+" bytes="+output.length());
        logic.reset();
        var m = MapIO.createMap(output,true);
        MapIO.generatePreview(m).dispose();
        require(Gamemode.pvp.valid(m) && m.teams.size==2, "Expected only two native PvP teams: "+m.teams);
        var r = m.applyRules(Gamemode.pvp);
        world.loadMap(m,r);
        r.retainContentFields(state.rules);
        state.rules = r;
        verifyMap();
        checkGuns("PLAY");
        verifyRules(r);
        System.out.println("LOAD PASS assets="+state.data.getAllAssets().size+" patches="+state.data.getPatches().size);
        logic.play();
        state.set(GameState.State.playing);
        Time.setDeltaProvider(()->1);
        Core.settings.put("bloom",false);
        Core.settings.put("animatedwater",false);
        Core.settings.put("pauseonminimize",false);
        renderer.animateShields=false;
        simulate(240);
        for (var ridge : TideStraitTerrain.SHIELDS) {
            var shield = (ForceBuild)world.build(ridge.x(),ridge.y());
            System.out.println("WARM "+ridge+" power="+shield.power.status+" radius="+shield.realRadius());
            require(shield.enabled && shield.power.status>.99f &&
                Math.abs(shield.realRadius()-TideStraitTerrain.SHIELD_RADIUS*tilesize)<.1f, "Inactive "+ridge);
        }
    }

    @Override public void update() {
        if (!clientLoaded) { super.update(); return; }
        try {
            if (frame==0) buildMap();
            if (frame==views.length*12) {
                for (int i=0; i<3; i++) {
                    var ring = (ShapeMarker)state.markers.get(4300+i);
                    require(ring!=null && ring.radius==TideStraitTerrain.RADIUS*tilesize
                        && ring.pos.x==TideStraitTerrain.CENTER*tilesize
                        && ring.pos.y==TideStraitTerrain.ZONES[i]*tilesize, "Incorrect ring "+i);
                }
                require(Groups.unit.isEmpty() && !state.gameOver, "Unexpected units or auto-victory");
                System.out.println("PLAY PASS three 20-tile rings, zero units, two cores, no automatic result");
                checkRidges();
                checkLaunches();
                checkVision();
                logic.reset();
                editor.beginEdit(MapIO.createMap(output,true));
                verifyMap();
                checkGuns("EDITOR");
                System.out.println("EDITOR PASS units="+Groups.unit.size()+" content="+state.data.getContent().size);
                System.exit(0);
            }
            var v = views[frame/12];
            renderer.setScale(v.zoom);
            renderer.camerascale=v.zoom;
            Core.camera.position.set(v.x*tilesize,v.y*tilesize);
            Core.camera.resize(Core.graphics.getWidth()/v.zoom,Core.graphics.getHeight()/v.zoom);
            Core.camera.update();
            Time.delta=1;
            Core.assets.update();
            if (state.isPaused()) state.set(GameState.State.playing);
            logic.update();
            renderer.draw();
            Draw.flush();
            if (++frame%12==0) ScreenUtils.saveScreenshot(scratch.child(v.name+".png"));
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}
