import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.UnitTypes;
import mindustry.core.GameState;
import mindustry.game.Team;
import mindustry.io.SaveIO;
import static mindustry.Vars.*;

/** Run on a cold copy with DistrictCheck. No fixture flags or detached world processors. */
class FlightCheck extends District {
    static void bounds(int x, int y, int width, int height) {
        var r = state.rules;
        check(r.limitMapArea && r.limitX == x && r.limitY == y &&
            r.limitWidth == width && r.limitHeight == height, "flight limits " + r.limitX + "," + r.limitY
            + " " + r.limitWidth + "x" + r.limitHeight);
    }

    static void resume() throws Exception {
        var slot = arc.Core.settings.getDataDirectory().child("flight.msav");
        SaveIO.write(slot);
        SaveIO.load(slot);
        state.set(GameState.State.playing);
        ticks(25);
        check(!state.rules.infiniteResources && state.rules.deconstructRefundMultiplier == 0, "saved rules");
    }

    static void verify() throws Exception {
        ticks(60);
        bounds(208,52,80,140);
        check(!world.build(319,131).allowUpdate() && !world.build(190,244).allowUpdate(), "isolated at spawn");
        var unit = UnitTypes.alpha.spawn(Team.sharded, 248*8, 164*8);
        var client = logicVars.get("@clientUnit", true);
        client.setconst(unit);
        // A near miss covers the centre tile too. Only a centred dock opens both wings.
        world.tile(248,92).setAir();
        world.tile(248,161).setBlock(Blocks.coreShard, Team.sharded);
        ticks(40);
        bounds(208,52,80,140);
        world.tile(248,161).setAir();
        world.tile(248,162).setBlock(Blocks.coreShard, Team.sharded);
        ticks(35);
        bounds(166,48,164,178);
        check(state.markers.has(12500003) && state.markers.has(12500001), "dock signal");
        check(world.build(191,204).allowUpdate() && world.build(306,204).allowUpdate()
            && !world.build(190,244).allowUpdate(), "two wings only");
        ticks(160);
        check(!state.markers.has(12500003), "signal leaked");
        client.setconst(null);
        unit.remove();
        world.tile(248,162).setAir();
        resume();
        bounds(166,48,164,178);
        world.build(248,174).items.set(Items.thorium,23);
        ticks(120);
        bounds(166,48,164,178);
        world.build(248,174).items.add(Items.thorium,1);
        ticks(240);
        check(!state.rules.limitMapArea && world.build(190,244).allowUpdate(), "island opens");
        world.build(248,174).items.clear();
        resume();
        check(!state.rules.limitMapArea && state.rules.objectiveFlags.contains("as-tide-powered"), "relocked on reload");
        check(!state.markers.has(12500001) && !state.markers.has(12500002) && !state.markers.has(12500003),
            "stale arrival on reload");
        System.out.println("PASS off-centre dock, wings, 23/24, area signal cleanup, storage and two reloads");
    }
}
