import arc.Core;
import arc.ApplicationListener;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.core.*;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.io.SaveIO;
import mindustry.type.Item;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import mindustry.world.blocks.storage.Unloader.UnloaderBuild;
import java.io.PrintWriter;
import java.nio.file.*;
import java.util.*;
import static mindustry.Vars.*;

/**
 * v160.8. Arguments: fixture.msav candidate.mlog results.csv quick|full|mixed|edge [strict] [--cell]
 * Runs only the target processor's native updateTile. Consumption and supply
 * are synthetic, simultaneous tick-boundary changes, not real conveyor rates.
 * Core replenishment and logical consumption occur before the processor update.
 * Each request opens at stock <100. max_wait_ticks includes pending requests.
 * first_all_tick=-1 if any load never receives copper. starved_vaults counts
 * vaults with at least one unfilled consumption, unserved counts no delivery.
 * missed_after_first counts unmet units after each vault's own first delivery.
 * full runs fixed and wildcard with only copper. mixed adds all other
 * enumerable and DP cargo as already-full stock in each wildcard vault.
 * edge measures mixed loads above the normal target, up to 96 vaults/team.
 * --cell adds a dedicated same-team world-cell linked as cell1 in RAM.
 * strict fails on any per-tick accounting difference (including split writes)
 * or unmet demand through 64 x 60/s with the dedicated cell.
 * Reported errors are actual debit minus net receipts. Inspect *.ledger.csv
 * when a transaction spans more than one tick before interpreting residuals.
 */
public class WpEntangleStress implements ApplicationListener {
    static final int[] teams = {1,2,3,5};
    static final int ticks = 3600, capacity = 200, initial = 99, reserve = 30;
    static String map, code, out, mode;
    static Item fuel;
    static boolean mixed, strict, withCell;
    static final List<Item> otherItems = new ArrayList<>();
    static final List<String> failures = new ArrayList<>();
    static int ledgerDifferences;
    static PrintWriter csv, ledger;
    static String[] ops;
    static int pcBefore, pcAfter;

    static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 4 || args.length > 6) throw new IllegalArgumentException("fixture.msav candidate.mlog results.csv quick|full|mixed|edge [strict] [--cell]");
        map=args[0]; out=args[2]; mode=args[3];
        mixed=mode.equals("mixed") || mode.equals("edge");
        for (int i=4;i<args.length;i++) {
            if (args[i].equals("strict")) strict=true;
            else if (args[i].equals("--cell")) withCell=true;
            else throw new IllegalArgumentException("unknown option "+args[i]);
        }
        check(mode.equals("full") || mode.equals("quick") || mixed,"quick|full|mixed|edge [strict] [--cell]");
        var lines = new ArrayList<String>();
        var labels = new HashMap<String,Integer>();
        for (String raw: Files.readAllLines(Path.of(args[1]))) {
            String l = raw.trim();
            if (l.isEmpty() || l.startsWith("#")) continue;
            if (l.endsWith(":")) {
                check(labels.put(l.substring(0,l.length()-1), lines.size())==null, l);
            } else lines.add(l);
        }
        lines.replaceAll(l -> {
            if(!l.startsWith("jump ")) return l;
            var p = l.split(" +",3);
            if (p[1].matches("[0-9]+")) return l;
            check(labels.containsKey(p[1]),l);
            return "jump " + labels.get(p[1]) + " " + p[2];
        });
        check(lines.size()<=1000,"instruction limit");
        code=String.join("\n",lines);
        ops=lines.toArray(String[]::new);
        platform=new Platform(){};
        net=new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new WpEntangleStress(), e -> {e.printStackTrace();System.exit(1);});
    }

    public void init() {
        Core.settings.setDataDirectory(new Fi(Path.of(out).toAbsolutePath().getParent().resolve("config-"+System.nanoTime()).toString()));
        loadLocales=false;
        headless=true;
        loadSettings();
        mindustry.Vars.init();
        UI.loadColors();
        mindustry.ui.Fonts.loadContentIconsHeadless();
        content.createBaseContent();
        content.createModContent();
        content.init();
        mods.loadModPatches();
        logic=new Logic();
        netServer=new NetServer();
        SaveIO.load(new Fi(map));
        fuel=content.item("dp-entangle-operator");
        check(fuel!=null && content.block("dp-entangle-vault").itemCapacity==capacity,"wrong DP");
        if (mixed) {
            for (Item item : content.items()) {
                if (item == Items.copper || item == fuel) continue;
                if (logicVars.lookupLogicId(item) >= 0 || item.name.startsWith("dp-"))
                    otherItems.add(item);
            }
            check(otherItems.size() >= 10 && otherItems.contains(Items.lead)
                  && otherItems.contains(content.item("dp-doralia")), "missing mixed cargo");
            System.out.println("Additional stocked items: " + otherItems);
        }
        // Replace any existing cores and entanglement buildings in RAM only.
        var old=new ArrayList<Building>();
        for (var b: mindustry.gen.Groups.build) {
            if (b.block instanceof mindustry.world.blocks.storage.CoreBlock ||
                    b.block.name.startsWith("dp-entangle-") || b.block.name.equals("dp-operator-synthesizer"))
                old.add(b);
        }
        for (var b: old) b.tile.setAir();
        state.rules.disableWorldProcessors=false;
        // The synthetic processor is never linked to an existing map cell.
        if(withCell) {
            for (var b:mindustry.gen.Groups.build) if (b instanceof LogicBuild existing) {
                for(var link:existing.links) {
                    check(link.x!=13 || link.y!=10,"fixture already links the test cell position");
                }
            }
            check(world.tile(13,10).build==null,"fixture occupies the test cell position");
        }
        try {
            csv=new PrintWriter(Files.newBufferedWriter(Path.of(out)));
            ledger=new PrintWriter(Files.newBufferedWriter(Path.of(out+".ledger.csv")));
        } catch(Exception e) {throw new RuntimeException(e);}
        ledger.println("mode,n,rate,fuel,team,tick,pc_before,pc_after,delivered,core_cargo,core_ops,vault_ops");
        csv.println("mode,n,rate,fuel,team,first_any_tick,first_all_tick,unserved,max_wait_ticks,stock_min,starved_vaults,demand,missed,delivered,core_ops,vault_ops,core_cargo_error,core_ops_error,vault_ops_error,deliveries,frames,ending_inventory,open_commit,missed_after_first");
        boolean edge=mode.equals("edge");
        int[] counts=edge ? new int[]{64,65,66,67,68,72,80,96} : new int[]{8,16,32,64};
        int[] rates={10,20,40,60};
        for (int i=0;i<counts.length;i++) {
            for (int j=0;j<rates.length;j++) {
                if (edge) {
                    if (rates[j]>=40) run(counts[i],rates[j],true,false);
                } else if (mixed) {
                    if (i>0 && j>0) run(counts[i],rates[j],true,false);
                } else if (mode.equals("full") || i==j || (strict && ((i==2 && j==3) || (i==3 && j==1)))) {
                    run(counts[i],rates[j],false,false);
                    run(counts[i],rates[j],true,false);
                }
            }
        }
        if (!mixed) {
            run(16,20,false,true);
            run(16,20,true,true);
        }
        check(!csv.checkError(),"CSV write failed");
        check(!ledger.checkError(),"ledger write failed");
        csv.close();
        ledger.close();
        System.out.println("Tick ledger differences: "+ledgerDifferences);
        if (strict) {
            check(ledgerDifferences==0 && failures.isEmpty(),"strict regression: ledger="+ledgerDifferences+", "+failures);
        }
        System.out.println(strict?"PASS strict":"COMPLETE (measurement only)");
        System.exit(0);
    }

    static final class Lane {
        final Team team;
        final Building core;
        final Building[] vault;
        final int[] since, first, before;
        final boolean[] starved;
        final int n, rate;
        final boolean wild, limited;
        int wait, min=initial, missed, missedAfterFirst, cargoUsed, coreUsed, vaultUsed, received, deliveries;
        int coreStock, coreOps;

        Lane(int id, int n, int rate, boolean wild, boolean limited) {
            this.n=n; this.rate=rate; this.wild=wild; this.limited=limited;
            team=Team.get(teams[id]);
            int baseY=30+70*id;
            world.tile(15,baseY).setBlock(Blocks.coreShard,team);
            core=world.tile(15,baseY).build;
            core.items.clear();
            core.items.set(fuel, reserve+50*n);
            for(Item item:otherItems) core.items.set(item,500);
            vault=new Building[n];
            since=new int[n]; first=new int[n]; before=new int[n]; starved=new boolean[n];
            for(int j=0;j<n;j++) {
                int x=30+(j%64)*4;
                int y=baseY+(j/64)*6;
                world.tile(x,y).setBlock(content.block("dp-entangle-vault"),team);
                world.tile(x,y+2).setBlock(Blocks.unloader,team);
                ((UnloaderBuild)world.tile(x,y+2).build).sortItem=wild ? null : Items.copper;
                var b=vault[j]=world.tile(x,y).build;
                b.items.clear();
                for(Item item:otherItems) b.items.set(item,capacity);
                b.items.set(Items.copper,initial);
                b.items.set(fuel,capacity);
            }
        }

        void begin(int tick) {
            int demand=(tick*rate/60)-((tick-1)*rate/60);
            // Only copper is consumed. All other item types in mixed trials stay full.
            core.items.set(Items.copper,coreStock=3000);
            if (!limited) core.items.set(fuel,3000);
            coreOps=core.items.get(fuel);
            for (int i=0;i<n;i++) {
                var inv=vault[i].items;
                int stock=inv.get(Items.copper);
                int take=Math.min(stock,demand);
                if (take<demand) {
                    starved[i]=true;
                    missed+=demand-take;
                    if (first[i]>0) missedAfterFirst+=demand-take;
                }
                if(take>0)inv.remove(Items.copper,take);
                before[i]=stock-take;
                min=Math.min(min,before[i]);
                if (before[i]<100 && since[i]<0) since[i]=tick-1;
                inv.set(fuel,capacity);
            }
        }

        void end(int tick) {
            int dCargo=coreStock-core.items.get(Items.copper);
            int dOps=coreOps-core.items.get(fuel);
            int dReceipt=0, dFuel=0;
            cargoUsed+=dCargo;
            coreUsed+=dOps;
            check(core.items.get(fuel)>=reserve,"core operator reserve violated");
            for (int i=0;i<n;i++) {
                var inv=vault[i].items;
                int amount=inv.get(Items.copper)-before[i];
                dFuel+=capacity-inv.get(fuel);
                dReceipt+=amount;
                if (since[i]>=0) wait=Math.max(wait,tick-since[i]);
                if(amount>0) {
                    deliveries++;
                    if(first[i]==0)first[i]=tick;
                    since[i]=inv.get(Items.copper)<100 ? tick : -1;
                }
            }
            vaultUsed+=dFuel;
            received+=dReceipt;
            if(dCargo!=dReceipt || dOps!=dReceipt || dFuel!=dReceipt) {
                ledgerDifferences++;
                ledger.println(identity()+","+tick+","+pcBefore+","+pcAfter+","+dReceipt+","+dCargo+","+dOps+","+dFuel);
            }
        }

        String identity() {
            return (mixed?"mixed":wild?"wild":"fixed")+","+n+","+rate+","+(limited?"finite":"infinite")+","+team.id;
        }

        void report(int frames) {
            int any=0, all=0, never=0, count=0;
            for(int i=0;i<n;i++) {
                if(first[i]==0)never++;
                else if(any==0 || first[i]<any)any=first[i];
                all=Math.max(all,first[i]);
                if(starved[i])count++;
            }
            for(Item item:otherItems) {
                check(core.items.get(item)==500,"unexpected core movement "+item);
                for(var b:vault) check(b.items.get(item)==capacity,"unexpected vault movement "+item);
            }
            if (!limited && withCell && n<=64 && (missed!=0 || never!=0)) {
                failures.add(identity()+" missed="+missed+" never="+never);
            }
            if (limited && (coreUsed!=50*n || received!=50*n)) failures.add(identity()+" limited supply mismatch");
            int remaining=Arrays.stream(vault).mapToInt(b->b.items.get(Items.copper)).sum();
            check(n*initial + received == remaining + n*rate*ticks/60 - missed,"vault ledger");
            // Split commits can produce transient per-tick differences. Keep them for diagnosis.
            boolean open=pcAfter>0 && pcAfter<ops.length && ops[pcAfter-1].startsWith("setprop ") && ops[pcAfter].startsWith("setprop ");
            csv.println(identity()+","+any+","+(never>0?-1:all)+","+never+","+wait+","+min+","+count+","+(n*rate*ticks/60)+","+missed+","+received+","+coreUsed+","+vaultUsed+","+(cargoUsed-received)+","+(coreUsed-received)+","+(vaultUsed-received)+","+deliveries+","+frames+","+remaining+","+open+","+missedAfterFirst);
        }
        void clear() {
            for (var b:vault) {
                world.tile(b.tile.x,b.tile.y+2).setAir();
                b.tile.setAir();
            }
            core.tile.setAir();
        }
    }

    static void run(int n,int rate,boolean wild,boolean limited) {
        var lanes=new Lane[teams.length];
        for(int i=0;i<lanes.length;i++) lanes[i]=new Lane(i,n,rate,wild,limited);
        var tile=world.tile(10,10);
        tile.setBlock(Blocks.worldProcessor,Team.sharded);
        var wp=(LogicBuild)tile.build;
        if(withCell) {
            world.tile(13,10).setBlock(Blocks.worldCell,wp.team);
            wp.links.add(new LogicLink(13,10,"cell1",true));
        }
        wp.updateCode(code);
        wp.enabled=true;
        wp.efficiency=1; // standalone updateTile bypasses building power and consumption updates.
        check(wp.executor.instructions.length==code.lines().count(),"compiled length");
        state.teams.updateTeamStats();
        for (var lane:lanes) {
            check(state.teams.cores(lane.team).size==1,"core count "+lane.team);
            check(lane.team.data().getBuildings(content.block("dp-entangle-vault")).size==n,"vault count");
        }
        for(int t=1;t<=ticks;t++) {
            Time.delta=1f;
            Time.time=t;
            state.tick=t;
            logicVars.update();
            for(var lane:lanes)lane.begin(t);
            pcBefore=(int)wp.executor.counter.num();
            wp.updateTile();
            if (withCell && t==1) check(wp.optionalLink("cell1")==world.tile(13,10).build,"cell1 not linked");
            pcAfter=(int)wp.executor.counter.num();
            for(var lane:lanes)lane.end(t);
        }
        check(wp.ipt==1000,"ipt="+wp.ipt);
        var frameVar=wp.executor.optionalVar("frameCnt");
        int frames=frameVar==null ? -1 : (int)frameVar.num();
        for(var lane:lanes)lane.report(frames);
        csv.flush();
        ledger.flush();
        System.out.println(n+" "+rate+" "+wild+" "+limited+" frameCnt="+frames);
        tile.setAir();
        if(withCell)world.tile(13,10).setAir();
        for(var lane:lanes)lane.clear();
    }
}
