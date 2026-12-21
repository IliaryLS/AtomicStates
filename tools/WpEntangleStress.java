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
import mindustry.world.blocks.storage.StorageBlock;
import mindustry.world.blocks.storage.StorageBlock.StorageBuild;
import mindustry.world.blocks.storage.Unloader.UnloaderBuild;
import java.io.PrintWriter;
import java.nio.file.*;
import java.util.*;
import static mindustry.Vars.*;

/**
 * v160.8. Arguments: fixture.msav candidate.mlog results.csv quick|full|mixed|edge|ceiling|idle [strict] [--cell] [--shared] [--scaled]
 * Runs one native LogicBuild.updateTile per team (1, 2, 3 and 5) per tick. Consumption and supply
 * are synthetic, simultaneous tick-boundary changes, not real conveyor rates.
 * Core replenishment and logical consumption occur before the processor update.
 * Each request opens at stock <100. max_wait_ticks includes pending requests.
 * first_all_tick=-1 if any load never receives copper. starved_vaults counts
 * vaults with at least one unfilled consumption, unserved counts no delivery.
 * missed_after_first counts unmet units after each vault's own first delivery.
 * full runs fixed and wildcard with only copper. mixed adds all other
 * enumerable and DP cargo as already-full stock in each wildcard vault.
 * edge measures mixed loads through the 96-vault per-team target.
 * ceiling probes 97..160, 192 and 256 mixed vaults/team at 60/s each.
 * idle counts actual instructions in ticks 121..3600 with a core but no vaults.
 * --cell adds a dedicated same-team cell1, plus cell2 for scripts using it.
 * Wildcard trials with cell2 consume genuine 1-item samples, then reset
 * opening balances to 99 for the same 3600-tick test as earlier versions.
 * v0.15 supply uses a real merged sender with no filter beside each core.
 * --shared tests v0.10 with just one WP for all teams. --scaled tests the
 * per-team script at 250 IPT each by changing its setrate in RAM only.
 * strict fails on any per-tick accounting difference (including split writes)
 * or unmet demand through 96 x 60/s with --cell (64 for --shared).
 * Reported errors are actual debit minus net receipts. Inspect *.ledger.csv
 * when a transaction spans more than one tick before interpreting residuals.
 */
public class WpEntangleStress implements ApplicationListener {
    static final int[] teams = {1,2,3,5};
    static final int ticks = 3600, capacity = 200, initial = 99, reserve = 30;
    static String map, code, out, mode;
    static Item fuel;
    static boolean mixed, strict, withCell, withSamples, withPorts, shared, scaled, idle;
    static final List<Item> otherItems = new ArrayList<>();
    static final List<String> failures = new ArrayList<>();
    static int ledgerDifferences;
    static PrintWriter csv, ledger;
    static String[] ops;
    static int ipt;

    static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 4 || args.length > 8) throw new IllegalArgumentException("fixture.msav candidate.mlog results.csv quick|full|mixed|edge|ceiling|idle [strict] [--cell] [--shared] [--scaled]");
        map=args[0]; out=args[2]; mode=args[3];
        idle=mode.equals("idle");
        mixed=mode.equals("mixed") || mode.equals("edge") || mode.equals("ceiling");
        for (int i=4;i<args.length;i++) {
            if (args[i].equals("strict")) strict=true;
            else if (args[i].equals("--cell")) withCell=true;
            else if (args[i].equals("--shared")) shared=true;
            else if (args[i].equals("--scaled")) scaled=true;
            else throw new IllegalArgumentException("unknown option "+args[i]);
        }
        check(!shared || !scaled,"--scaled requires one processor per team");
        check(mode.equals("full") || mode.equals("quick") || mixed || idle,"quick|full|mixed|edge|ceiling|idle [strict] [--cell] [--shared] [--scaled]");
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
        if(scaled) lines.replaceAll(l -> l.equals("setrate 1000") ? "setrate 250" : l);
        var limits=lines.stream().filter(l -> l.startsWith("setrate ")).toList();
        check(limits.size()==1,"expected one setrate");
        ipt=Integer.parseInt(limits.get(0).split(" +")[1]);
        check(!scaled || ipt==250,"expected setrate 250");
        check(lines.size()<=1000,"instruction limit");
        code=String.join("\n",lines);
        withSamples=withCell && code.contains("cell2");
        withPorts=labels.containsKey("dispatch_done") || code.contains("portItem");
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
        if (withPorts) for (String name : List.of("dp-entangle-anchor","dp-entangle-vault"))
            check(content.block(name) instanceof StorageBlock storage && storage.coreMerge,
                "missing coreMerge for "+name);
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
        // Do not reuse any map processor or another system's cell, even in RAM.
        for (int i=0;i<(shared?1:teams.length);i++) {
            int x=10+6*i;
            check(world.tile(x,10).build==null,"occupied test processor position "+x);
            for (int j=1; j<=cellCount(); j++) {
                int cx=x+2+j;
                check(world.tile(cx,10).build==null,"occupied test cell position "+cx);
                for (var b:mindustry.gen.Groups.build) if (b instanceof LogicBuild existing) {
                    for(var link:existing.links)
                        check(link.x!=cx || link.y!=10,"fixture already links the test cell position");
                }
            }
        }
        System.out.println("Processors="+(shared?1:teams.length)+" IPT="+ipt+" cells="+cellCount()+" ports="+withPorts);
        try {
            csv=new PrintWriter(Files.newBufferedWriter(Path.of(out)));
            ledger=new PrintWriter(Files.newBufferedWriter(Path.of(out+".ledger.csv")));
        } catch(Exception e) {throw new RuntimeException(e);}
        ledger.println("mode,n,rate,fuel,team,tick,pc_before,pc_after,delivered,core_cargo,core_ops,vault_ops");
        csv.println("mode,n,rate,fuel,team,first_any_tick,first_all_tick,unserved,max_wait_ticks,stock_min,starved_vaults,demand,missed,delivered,core_ops,vault_ops,core_cargo_error,core_ops_error,vault_ops_error,deliveries,frames,ending_inventory,open_commit,missed_after_first");
        boolean edge=mode.equals("edge");
        int[] counts=edge ? new int[]{64,65,66,67,68,72,80,96} : new int[]{8,16,32,64};
        int[] rates={10,20,40,60};
        if (idle) run(0,0,false,false);
        else if(mode.equals("ceiling")) {
            // Sweep the transition in steps of one without assuming monotone timing.
            for(int n=97;n<=160;n++) run(n,60,true,false);
            run(192,60,true,false);
            run(256,60,true,false);
        } else for (int i=0;i<counts.length;i++) {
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
        if (!mixed && !idle) {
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

    static int cellCount() {
        return withSamples ? 2 : withCell ? 1 : 0;
    }

    static final class Lane {
        final Team team;
        final Building core, sender;
        final Building[] vault;
        final int[] since, first, before, afterOps;
        final boolean[] starved;
        final int n, rate;
        final boolean wild, limited;
        int wait, min=initial, missed, missedAfterFirst, cargoUsed, coreUsed, vaultUsed, received, deliveries;
        int coreStock, coreOps, pcBefore, pcAfter;

        Lane(int id, int n, int rate, boolean wild, boolean limited) {
            this.n=n; this.rate=rate; this.wild=wild; this.limited=limited;
            team=Team.get(teams[id]);
            int baseY=30+70*id;
            world.tile(15,baseY).setBlock(Blocks.coreShard,team);
            core=world.tile(15,baseY).build;
            // The idle trial still contains only a core. Older candidate
            // scripts supply directly and must not see a shared inventory.
            if (withPorts && !idle) {
                var tile=world.tile(17,baseY);
                check(tile.build==null,"occupied core output site "+tile);
                for (int d=0;d<4;d++) check(tile.nearby(d).block()!=Blocks.unloader,"filtered core output "+tile);
                tile.setBlock(content.block("dp-entangle-anchor"),team);
                core.onProximityUpdate();
                sender=tile.build;
                checkSender();
            } else sender=null;
            core.items.clear();
            core.items.set(fuel, reserve+50*n);
            for(Item item:otherItems) core.items.set(item,500);
            vault=new Building[n];
            since=new int[n]; first=new int[n]; before=new int[n]; afterOps=new int[n]; starved=new boolean[n];
            for(int j=0;j<n;j++) {
                int x=30+(j%64)*4;
                int y=baseY+(j/64)*6;
                world.tile(x,y).setBlock(content.block("dp-entangle-vault"),team);
                world.tile(x,y+2).setBlock(Blocks.unloader,team);
                ((UnloaderBuild)world.tile(x,y+2).build).sortItem=wild ? null : Items.copper;
                var b=vault[j]=world.tile(x,y).build;
                check(b.items!=core.items,"demand vault merged into core "+b);
                b.items.clear();
                for(Item item:otherItems) b.items.set(item,capacity);
                b.items.set(Items.copper,initial);
                b.items.set(fuel,capacity);
            }
        }

        void checkSender() {
            check(sender instanceof StorageBuild storage && storage.linkedCore==core
                && sender.items==core.items && sender.team==team && sender.enabled && sender.isValid(),
                "unmerged or disabled core output "+sender);
        }

        // Only the warmup is new. Keep every inactive item full. Require the
        // actual script to sample once, then mirror after the sample is taken.
        void activate(LogicBuild wp) {
            var frame=wp.executor.optionalVar("frameCnt");
            for (int target : new int[]{1,capacity}) {
                for (var b:vault) {
                    b.items.set(Items.copper,0);
                    b.items.set(fuel,capacity);
                }
                int last=0, ready=0, previousReady=-1;
                for (int t=1; t<=3000; t++) {
                    Time.delta=1;
                    Time.time=t;
                    state.tick=t;
                    logicVars.update();
                    core.items.set(Items.copper,3000);
                    core.items.set(fuel,3000);
                    int start=frame.numi();
                    wp.updateTile();
                    int total=0;
                    ready=0;
                    for (var b:vault) {
                        int amount=b.items.get(Items.copper);
                        if (amount<0 || amount>target) throw new AssertionError("wrong wildcard sample "+identity());
                        if (amount==target) ready++;
                        total+=amount;
                        if (strict && amount!=capacity-b.items.get(fuel))
                            throw new AssertionError("warmup vault ledger "+identity());
                    }
                    if (strict) check(total-last==3000-core.items.get(Items.copper)
                        && total-last==3000-core.items.get(fuel),"warmup core ledger "+identity());
                    last=total;
                    if (frame.numi()!=start) {
                        if (ready==n || (n>96 && ready==previousReady)) break;
                        previousReady=ready;
                    }
                }
                // Ceiling measurements include vaults beyond cell2 capacity.
                // Record their real behaviour without granting them active slots.
                if (n<=96) check(ready==n,"incomplete wildcard warmup "+identity()+" target="+target+" got="+ready);
                else if (ready<n) System.out.println("warmup "+identity()+" target="+target+" ready="+ready);
            }
            core.items.set(fuel,reserve+50*n);
            for (var b:vault) {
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
                inv.set(fuel,afterOps[i]=capacity);
            }
        }

        void end(int tick) {
            int dCargo=coreStock-core.items.get(Items.copper);
            int dOps=coreOps-core.items.get(fuel);
            coreStock-=dCargo;
            coreOps-=dOps;
            int dReceipt=0, dFuel=0;
            cargoUsed+=dCargo;
            coreUsed+=dOps;
            check(core.items.get(fuel)>=reserve,"core operator reserve violated");
            for (int i=0;i<n;i++) {
                var inv=vault[i].items;
                int amount=inv.get(Items.copper)-before[i];
                before[i]+=amount;
                afterOps[i]=inv.get(fuel);
                dFuel+=capacity-afterOps[i];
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

        // Snapshot is the tick's opening balance until our own processor runs,
        // then its closing balance. Every other processor must leave both unchanged.
        void assertIsolated(Team writer,int tick) {
            if (core.items.get(Items.copper)!=coreStock || core.items.get(fuel)!=coreOps)
                throw new AssertionError(identity()+" core changed by team "+writer.id+" tick "+tick);
            for(int i=0;i<n;i++) {
                var inv=vault[i].items;
                if(inv.get(Items.copper)!=before[i] || inv.get(fuel)!=afterOps[i])
                    throw new AssertionError(identity()+" vault "+i+" changed by team "+writer.id+" tick "+tick);
            }
        }

        String identity() {
            return (idle?"idle":mixed?"mixed":wild?"wild":"fixed")+","+n+","+rate+","+(limited?"finite":"infinite")+","+team.id;
        }

        void report(int frames) {
            if (sender!=null) checkSender();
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
            if (!limited && withCell && n<=(shared?64:96) && (missed!=0 || never!=0)) {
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
            if (sender!=null) sender.tile.setAir();
            core.tile.setAir();
        }
    }

    static void run(int n,int rate,boolean wild,boolean limited) {
        var lanes=new Lane[teams.length];
        for(int i=0;i<lanes.length;i++) lanes[i]=new Lane(i,n,rate,wild,limited);
        var processors=new LogicBuild[shared?1:lanes.length];
        for(int i=0;i<processors.length;i++) {
            int x=10+6*i;
            var tile=world.tile(x,10);
            tile.setBlock(Blocks.worldProcessor,lanes[i].team);
            var wp=processors[i]=(LogicBuild)tile.build;
            for(int j=1;j<=cellCount();j++) {
                world.tile(x+2+j,10).setBlock(Blocks.worldCell,wp.team);
                wp.links.add(new LogicLink(x+2+j,10,"cell"+j,true));
            }
            wp.updateCode(code);
            wp.enabled=true;
            wp.efficiency=1; // standalone updateTile bypasses power and consumption updates.
            check(wp.executor.instructions.length==ops.length,"compiled length");
        }
        state.teams.updateTeamStats();
        for (var lane:lanes) {
            check(state.teams.cores(lane.team).size==1,"core count "+lane.team);
            check(n==0 || lane.team.data().getBuildings(content.block("dp-entangle-vault")).size==n,"vault count");
        }
        if (wild && withSamples) {
            check(!shared, "sample state requires one processor per team");
            for (int i=0;i<lanes.length;i++) lanes[i].activate(processors[i]);
        }
        int[] openingFrames=new int[processors.length];
        for (int i=0;i<processors.length;i++) {
            var frame=processors[i].executor.optionalVar("frameCnt");
            if (frame!=null) openingFrames[i]=frame.numi();
        }
        final int warmup=120;
        int[] steps={0};
        int total=0, peak=0;
        for(int t=1;t<=ticks;t++) {
            Time.delta=1f;
            Time.time=t;
            state.tick=t;
            logicVars.update();
            for(var lane:lanes)lane.begin(t);
            steps[0]=0;
            for(int i=0;i<processors.length;i++) {
                var wp=processors[i];
                if(idle && t==warmup+1) {
                    var instructions=wp.executor.instructions;
                    for(int j=0;j<instructions.length;j++) {
                        var inner=instructions[j];
                        instructions[j]=executor -> { steps[0]++; inner.run(executor); };
                    }
                }
                int before=(int)wp.executor.counter.num();
                wp.updateTile();
                int after=(int)wp.executor.counter.num();
                if(t==1) for(int j=1;j<=cellCount();j++) {
                    var cell=world.tile(wp.tile.x+2+j,10).build;
                    check(cell.team==wp.team && wp.optionalLink("cell"+j)==cell,"cell"+j+" not linked to owner");
                }
                for(var lane:lanes) {
                    if (shared || lane.team==wp.team) {
                        lane.pcBefore=before;
                        lane.pcAfter=after;
                        lane.end(t);
                    } else lane.assertIsolated(wp.team,t);
                }
            }
            total+=steps[0];
            peak=Math.max(peak,steps[0]);
        }
        if(idle) {
            check(total>0,"idle instrumentation lost");
            System.out.printf(Locale.ROOT,"Idle instructions/tick (including wait) mean=%.2f peak=%d per-WP mean=%.2f%n",
                    (double)total/(ticks-warmup),peak,(double)total/(ticks-warmup)/processors.length);
        }
        for(int i=0;i<lanes.length;i++) {
            var wp=processors[shared?0:i];
            check(wp.ipt==ipt,"ipt="+wp.ipt);
            var frameVar=wp.executor.optionalVar("frameCnt");
            int frames=frameVar==null ? -1 : frameVar.numi()-openingFrames[shared?0:i];
            lanes[i].report(frames);
        }
        csv.flush();
        ledger.flush();
        System.out.println(n+" "+rate+" "+wild+" "+limited);
        for(var wp:processors) {
            for(int j=1;j<=cellCount();j++)world.tile(wp.tile.x+2+j,10).setAir();
            wp.tile.setAir();
        }
        for(var lane:lanes)lane.clear();
    }
}
