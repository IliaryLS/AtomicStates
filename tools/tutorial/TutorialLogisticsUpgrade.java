import arc.files.Fi;
import arc.util.io.Writes;
import mindustry.content.Blocks;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.logic.LExecutor;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.MessageBlock.MessageBuild;

import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

import static mindustry.Vars.*;

/** One-time migration of the pristine v13 tutorial, before logic.play(). No map re-export. */
class TutorialLogisticsUpgrade extends District {
    static final String original = "a818d8e541698fecde7e2a6680f7b3ab4a8ef2c46f89c3aa35e60e072795a46c";
    static final int width = 512, height = 384;

    static void script(int x, int y, String code) {
        var wp = (LogicBuild)world.build(x, y);
        check(wp.team == Team.sharded && wp.block == Blocks.worldProcessor, "wrong processor " + wp);
        wp.updateCode(code, false, null);
    }

    static void install() {
        var old = (LogicBuild)world.build(303, 118);
        check(old.block == Blocks.worldProcessor && old.team == Team.sharded && old.links.size == 1
            && old.links.first().x == 304 && old.links.first().y == 118
            && world.tile(304, 118).block() == Blocks.worldCell && world.tile(304, 118).team() == old.team,
            "not the single-cell installation");
        for (int x = 305; x <= 306; x++) {
            var t = world.tile(x, 118);
            check(t.block() == Blocks.air && t.floor().placeableOn && t.overlay() == Blocks.air, "occupied " + t);
        }
        old.tile.remove();
        LogisticsDock.controllers();
        ((MessageBuild)world.build(320, 129)).message = new StringBuilder(LogisticsDock.orderPlaque);
        var table = Maintenance.collectTables(new StringJoiner("\n"))[Maintenance.room(311, 119)];
        var template = new Fi("scripts/tutorial-maintenance.mlog").readString("UTF-8").replace("\r", "");
        script(311, 119, template.replace("# GENERATED_TABLE", table));
        script(262, 89, new Fi("scripts/tutorial-story-wp.mlog").readString("UTF-8").replace("\r", ""));
        script(262, 87, TutorialStationCheck.tutorialMcv());
    }

    // Use the game's writer for code, named links, variables, wait PCs and messages.
    static void building(DataOutputStream out, int id, Building b) throws IOException {
        if (b instanceof LogicBuild wp) {
            var ops = wp.executor.instructions;
            check(wp.executor.initialized() && ops.length <= 1000, "compile " + wp);
            for (var op : ops) check(!(op instanceof LExecutor.NoopI), "invalid op " + wp);
            System.out.printf("WP %d,%d links=%d instructions=%d%n", b.tileX(), b.tileY(), wp.links.size, ops.length);
        }
        var bytes = new ByteArrayOutputStream();
        var data = new DataOutputStream(bytes);
        data.writeByte(b.version());
        b.writeAll(new Writes(data));
        out.writeShort(id);
        out.writeByte(1); // building
        out.writeBoolean(true); // center
        out.writeInt(bytes.size());
        bytes.writeTo(out);
    }

    static int pos(int x, int y) {
        return x + width * y;
    }

    static byte[] patchTiles(byte[] raw) throws IOException {
        var in = new DataInputStream(new ByteArrayInputStream(raw));
        check(in.readUnsignedShort() == width && in.readUnsignedShort() == height, "wrong dimensions");
        int floor = 0;
        while (floor < width * height) {
            in.skipNBytes(4);
            floor += 1 + in.readUnsignedByte();
        }
        check(floor == width * height, "floor run");
        var pending = new HashSet<>(List.of(pos(262, 87), pos(262, 89), pos(303, 118), pos(311, 119), pos(320, 129)));
        var bytes = new ByteArrayOutputStream();
        var out = new DataOutputStream(bytes);
        int cursor = 0, processor = -1, memory = -1, index = 0;
        boolean placed = false;
        while (index < width * height) {
            int start = raw.length - in.available();
            int block = in.readUnsignedShort(), flags = in.readUnsignedByte(), count = 1;
            if ((flags & 4) != 0) in.skipNBytes(7);
            boolean center = (flags & 1) != 0 && in.readBoolean();
            if (center) in.skipNBytes(in.readInt());
            if ((flags & 5) == 0) count += in.readUnsignedByte();
            if (index == pos(303, 118)) processor = block;
            if (index == pos(304, 118)) memory = block;
            if (pending.remove(index)) {
                check(flags == 1 && center, "unexpected building record");
                out.write(raw, cursor, start - cursor);
                building(out, block, world.build(index % width, index / width));
                cursor = raw.length - in.available();
            } else if (index == pos(305, 118)) {
                // The first two cells of one plain air run. Preserve its exact remainder.
                check(block == 0 && flags == 0 && count > 2 && processor > 0 && memory > 0, "changed air run");
                out.write(raw, cursor, start - cursor);
                building(out, memory, world.build(305, 118));
                building(out, processor, world.build(306, 118));
                out.writeShort(block);
                out.writeByte(flags);
                out.writeByte(count - 3);
                cursor = raw.length - in.available();
                placed = true;
            }
            index += count;
        }
        check(placed && pending.isEmpty() && index == width * height && in.available() == 0, "missing tiles");
        out.write(raw, cursor, raw.length - cursor);
        return bytes.toByteArray();
    }

    static void export(Path input, Path output) throws Exception {
        var compressed = Files.readAllBytes(input);
        var digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(compressed));
        check(digest.equals(original), "expected pristine tutorial from b93ff80, found " + digest);
        install();
        try (var in = new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(compressed)))) {
            check(in.readInt() == 0x4d534156 && in.readInt() == 13, "expected MSAV v13");
            var bytes = new ByteArrayOutputStream();
            try (var out = new DataOutputStream(new DeflaterOutputStream(bytes, new Deflater(9)))) {
                out.writeInt(0x4d534156);
                out.writeInt(13);
                for (int region = 0; region <= 3; region++) {
                    byte[] data = in.readNBytes(in.readInt());
                    if (region == 3) data = patchTiles(data);
                    out.writeInt(data.length);
                    out.write(data);
                }
                in.transferTo(out);
            }
            Files.write(output, bytes.toByteArray(), StandardOpenOption.CREATE_NEW);
            System.out.println("Tutorial upgrade " + output + " (" + bytes.size() + " bytes)");
        }
    }
}
