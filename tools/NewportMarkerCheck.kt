import arc.Events
import arc.util.io.Reads
import arc.util.io.Writes
import mapScript.NewportMission
import mapScript.StraitVision
import mindustry.Vars
import mindustry.core.NetClient
import mindustry.game.EventType
import mindustry.game.MapMarkers
import mindustry.game.MapObjectives.TextMarker
import mindustry.game.Team
import mindustry.gen.CreateMarkerCallPacket
import mindustry.gen.Groups
import mindustry.gen.Player
import mindustry.gen.RemoveMarkerCallPacket
import mindustry.gen.Unit as Ship
import mindustry.gen.UpdateMarkerCallPacket
import mindustry.gen.UpdateMarkerTextCallPacket
import mindustry.net.Net
import mindustry.net.NetConnection
import mindustry.net.NetworkIO
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import kotlin.check as verify
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.system.exitProcess

/** Run NewportMarkerCheckKt with the WOWS Newport map. Uses stock world and per-client packets. */
fun main(args: Array<String>) = NewportCheck.launch(args, MarkerTest())

private fun markerId(packet: Any) = when (packet) {
    is CreateMarkerCallPacket -> packet.id
    is RemoveMarkerCallPacket -> packet.id
    is UpdateMarkerCallPacket -> packet.id
    is UpdateMarkerTextCallPacket -> packet.id
    else -> -1
}

private class FlagViewer(id: String, side: Team) : NetConnection("in-memory") {
    val labels = MapMarkers()
    var count = 0
    init {
        uuid = id
        player = Player.create()
        player.con = this
        player.team(side)
    }

    override fun send(packet: Any, reliable: Boolean) {
        if (markerId(packet) !in 690..691) return
        verify(reliable)
        val copy = when (packet) {
            is CreateMarkerCallPacket -> CreateMarkerCallPacket()
            is RemoveMarkerCallPacket -> RemoveMarkerCallPacket()
            else -> error("Unexpected packet ${packet.javaClass}")
        }
        val bytes = ByteArrayOutputStream()
        packet.write(Writes(DataOutputStream(bytes)))
        copy.read(Reads(DataInputStream(bytes.toByteArray().inputStream())), bytes.size())
        copy.handled()
        val state = Vars.state
        val saved = state.markers
        try {
            state.markers = labels
            copy.handleClient()
            count++
        } finally {
            state.markers = saved
        }
    }

    fun expect(id: Int, ship: Ship?) {
        val m = labels.get(id) as? TextMarker
        if (ship == null) {
            verify(m == null) { "Stale private label $id for $uuid" }
            return
        }
        verify(m != null) { "Missing private label $id for $uuid" }
        verify(abs(m.pos.x - ship.x) < .01f && abs(m.pos.y - ship.y - (if (id == 690) 8 else 7) * Vars.tilesize) < .01f)
        verify(m.text.endsWith(ceil(ship.health).toInt().toString()))
    }
    override fun isConnected() = true
    override fun close() {}
}

private fun checkWorldLabels() {
    for (id in 690..691) {
        val m = Vars.state.markers.get(id) as TextMarker
        verify(m.text.isEmpty() && m.pos.x < 0f && m.pos.y < 0f) { "Public label leaked $id" }
    }
}

private class MarkerTest : NewportCheck() {
    override fun checkProfile(map: mindustry.maps.Map) {
        verify(Vars.state.rules.fog && Vars.state.rules.tags.get("tide-mode") == "newport-v1")
    }

    override fun prepareFleet() {
        val state = Vars.state
        val sessions = mutableMapOf<String, Player>()
        val vision = StraitVision(sessions)
        val mission = NewportMission(vision, sessions)
        var live = true
        Vars.net = object : Net(null) {
            override fun active() = true
            override fun server() = true
            override fun send(packet: Any, reliable: Boolean) {
                verify(markerId(packet) !in 690..691) { "Broadcast flagship" }
            }
        }
        Events.run(EventType.Trigger.update) { if (live) vision.update(state.tick) }
        Events.run(EventType.Trigger.afterGameUpdate) { if (live) mission.sync() }
        fun join(id: String, team: Team = blue) = FlagViewer(id, team).also {
            sessions[id] = it.player
            mission.refresh(it.player)
        }
        fun snapshot() = ByteArrayOutputStream().also {
            NetworkIO.writeWorld(Player.create().apply { name = "watch"; team(blue) }, it)
        }.toByteArray()
        fun scan(frames: Int = StraitVision.SCAN) {
            state.tick += frames.toDouble()
            vision.update(state.tick)
            mission.sync()
            checkWorldLabels()
        }

        val online = join("online")
        val opponent = join("red", red)
        tick(180)
        state.rules.tags.put("newport-fleet", "launched")
        state.rules.waveTimer = true
        for (wave in 1..10) {
            for (u in Groups.unit.copy()) if (u.team === red) u.remove()
            state.wavetime = 1f
            tick(60)
            verify(memVal(0) == wave)
            checkWorldLabels()
        }

        val romeo = checkNotNull(Groups.unit.find { it.flag == 701.0 })
        val boss = checkNotNull(Groups.unit.find { it.flag == 702.0 })
        scan()
        verify(!vision.spotted(boss))
        val hidden = snapshot()
        val late = join("visitor")
        for (peer in listOf(online, late)) {
            peer.expect(690, null)
            peer.expect(691, romeo)
        }
        println("PASS initial and late arrivals know Romeo only")

        val scout = Vars.content.unit("dp-wake").spawn(blue, boss.x - 32, boss.y)
        scan()
        verify(vision.spotted(boss))
        val spotted = snapshot()
        for (peer in listOf(online, late)) peer.expect(690, boss)
        opponent.expect(690, null)
        opponent.expect(691, null)
        val count = online.count
        repeat(5) { scan() }
        verify(online.count == count)
        boss.x += 3f
        romeo.y -= 4f
        boss.health -= 10f
        romeo.health -= 5f
        scan()
        for (peer in listOf(online, late)) {
            peer.expect(690, boss)
            peer.expect(691, romeo)
        }
        verify(online.count == count + 2)
        println("PASS reliable private labels follow health and position without repeats")

        sessions.remove(late.uuid)
        mission.leave(late.uuid)
        late.expect(690, null)
        late.expect(691, null)
        val returning = join("visitor")
        returning.expect(690, boss)
        returning.expect(691, romeo)
        returning.player.team(red)
        mission.sync()
        returning.expect(690, null)
        returning.expect(691, null)
        returning.player.team(blue)
        mission.sync()
        returning.expect(690, boss)
        returning.expect(691, romeo)
        scout.remove()
        scan(StraitVision.FADE)
        verify(!vision.spotted(boss))
        for (peer in listOf(online, returning)) peer.expect(690, null)
        Vars.content.unit("dp-wake").spawn(blue, boss.x - 32, boss.y)
        scan()
        online.expect(690, boss)
        romeo.kill()
        scan(1)
        for (peer in listOf(online, returning)) peer.expect(691, null)
        boss.kill()
        scan(1)
        for (peer in listOf(online, returning)) peer.expect(690, null)
        Vars.content.unit("dp-momentum").spawn(blue, 370 * 8f, 210 * 8f).flag = 701.0
        scan()
        verify(online.labels.has(691))
        mission.close()
        online.expect(691, null)
        returning.expect(691, null)
        println("PASS disconnect, reconnect, team change, lost contact, reacquisition, sinking and shutdown")

        live = false
        vision.close()
        Vars.net = Net(null)
        Vars.net.setClientConnected()
        Vars.netClient = NetClient()
        for (data in listOf(hidden, spotted)) {
            Vars.logic.reset()
            Vars.player = Player.create()
            NetworkIO.loadWorld(data.inputStream())
            checkWorldLabels()
        }
        println("PASS native world snapshots retain only empty placeholders even when spotted")
        exitProcess(0)
    }
}
