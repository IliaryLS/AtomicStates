import arc.Events
import arc.util.io.Reads
import arc.util.io.Writes
import mapScript.NewportMission
import mindustry.Vars
import mindustry.game.EventType
import mindustry.game.MapMarkers
import mindustry.game.MapObjectives.TextMarker
import mindustry.game.Rules
import mindustry.gen.Groups
import mindustry.gen.Player
import mindustry.gen.SetRuleCallPacket
import mindustry.gen.UpdateMarkerTextCallPacket
import mindustry.net.Net
import mindustry.net.NetConnection
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import kotlin.check as verify
import kotlin.system.exitProcess

/** Compile with NewportCheck.java and the same script sources as NewportWatchCheck.kt.
 * Run NewportMissionCheckKt MAP.msav [--loss]. No sockets, script host or live server required. */
fun main(args: Array<String>) {
    val loss = args.lastOrNull() == "--loss"
    NewportCheck.launch(if (loss) args.dropLast(1).toTypedArray() else args, MissionTest(loss))
}

// A different Rules instance is essential. The server's world processor writes mission locally.
private class MissionClient(id: String) : NetConnection("in-memory") {
    val rules = Rules().apply {
        waveTimer = Vars.state.rules.waveTimer
        waveSending = Vars.state.rules.waveSending
        waves = Vars.state.rules.waves
        attackMode = Vars.state.rules.attackMode
    }
    val text: String get() = rules.mission.orEmpty()
    val labels = MapMarkers().apply { for (id in 611..615) add(id, TextMarker()) }
    var received = 0
        private set

    init {
        uuid = id
        player = Player.create()
        player.con = this
    }

    override fun send(packet: Any, reliable: Boolean) {
        verify(reliable) { "Unreliable mission update" }
        val bytes = ByteArrayOutputStream()
        if (packet is UpdateMarkerTextCallPacket) {
            verify(packet.id in 611..615)
            packet.write(Writes(DataOutputStream(bytes)))
            val copy = UpdateMarkerTextCallPacket()
            copy.read(Reads(DataInputStream(bytes.toByteArray().inputStream())), bytes.size())
            copy.handled()
            val markers = Vars.state.markers
            try {
                Vars.state.markers = labels
                copy.handleClient()
            } finally {
                Vars.state.markers = markers
            }
            verify((labels.get(packet.id) as TextMarker).text == (markers.get(packet.id) as TextMarker).text)
            return
        }
        if (packet !is SetRuleCallPacket) return
        packet.write(Writes(DataOutputStream(bytes)))
        val copy = SetRuleCallPacket()
        copy.read(Reads(DataInputStream(bytes.toByteArray().inputStream())), bytes.size())
        copy.handled()
        val server = Vars.state.rules
        try {
            Vars.state.rules = rules
            copy.handleClient()
        } finally {
            Vars.state.rules = server
        }
        when (packet.rule) {
            "mission" -> {
                verify(text == server.mission.orEmpty()) { "Client decoded a different mission: $text" }
                received++
            }
            "waveTimer" -> verify(rules.waveTimer == server.waveTimer)
            "waveSending" -> verify(rules.waveSending == server.waveSending)
            "waves" -> verify(rules.waves == server.waves)
            "attackMode" -> verify(rules.attackMode == server.attackMode)
        }
    }

    override fun isConnected() = true
    override fun close() {}
}

private class MissionTest(private val loss: Boolean) : NewportCheck() {
    override fun checkProfile(map: mindustry.maps.Map) {
        val r = Vars.state.rules
        verify(r.tags.get("tide-mode") == "newport-v1" && r.waves && !r.waveTimer)
    }

    override fun prepareFleet() {
        val state = Vars.state
        val client = MissionClient("online")
        val peers = mutableListOf(client)
        var broadcasts = 0
        val last = mutableMapOf<String, String>()
        Vars.net = object : Net(null) {
            override fun active() = true
            override fun server() = true
            override fun send(packet: Any, reliable: Boolean) {
                if (packet is UpdateMarkerTextCallPacket) {
                    for (peer in peers) peer.send(packet, reliable)
                    return
                }
                if (packet !is SetRuleCallPacket) return
                verify(last.put(packet.rule, packet.jsonData) != packet.jsonData) { "Repeated ${packet.rule}" }
                if (packet.rule == "mission") broadcasts++
                for (peer in peers) peer.send(packet, reliable)
            }
        }
        val mission = NewportMission()
        Events.run(EventType.Trigger.afterGameUpdate) { mission.sync() }

        tick(120)
        verify(!state.rules.waveTimer && state.wave == 1 && "等待开波" in client.text)
        val idle = broadcasts
        tick(120)
        verify(broadcasts == idle) { "Repeated idle HUD" }
        println("PASS waiting shown once while the embedded processor keeps refreshing")

        // Same timer release as NewportWatch.launch, with no fresh full rules snapshot.
        state.rules.tags.put("newport-fleet", "launched")
        state.wavetime = state.rules.waveSpacing
        state.rules.waveTimer = true
        tick(30)
        verify(client.rules.waveTimer && client.rules.waves && !client.rules.waveSending && !client.rules.attackMode)
        verify("下一波 1/10  [accent]01:30[]" in client.text && "等待开波" !in client.text)
        tick(60)
        verify("01:29[]" in client.text && broadcasts == idle + 2)
        val reconnect = MissionClient("returning")
        val before = broadcasts
        mission.refresh(reconnect.player)
        verify(reconnect.received == 1 && reconnect.text == client.text && broadcasts == before)
        peers.add(reconnect)
        tick(60)
        verify("01:28[]" in client.text && reconnect.text == client.text && broadcasts == before + 1)
        println("PASS countdown ticks, reconnect receives one private correction and follows broadcasts")

        if (loss) {
            Vars.world.tile(276,294).setAir()
            Vars.world.tile(370,122).setAir()
            tick(90)
            for (peer in peers) {
                verify("失守" in (peer.labels.get(611) as TextMarker).text)
                verify("损毁" in (peer.labels.get(614) as TextMarker).text)
                verify("(2/3)" in peer.text && "(1/2)" in peer.text)
            }
            println("PASS lost radar and supply station on both clients, including objective counts")
            exitProcess(0)
        }

        for (stage in 1..10) {
            for (u in Groups.unit.copy()) if (u.team === red) u.remove()
            state.wavetime = 1f
            tick(60)
            val enemies = Groups.unit.count { isCombat(it, red) }
            verify(state.wave == stage + 1 && memVal(0) == stage && enemies > 0)
            verify(client.text == reconnect.text && client.text == state.rules.mission)
            verify("第 $stage/10 波  [salmon]敌舰 $enemies\n" in client.text) { client.text }
            if (stage < 10) verify("下一波 ${stage + 1}/10" in client.text)
            else verify("下一波" !in client.text && peers.all { !it.rules.waveTimer && it.rules.waves })
        }
        println("PASS ten native wave transitions, client ship counts and final timer stop")

        val lastShip = checkNotNull(Groups.unit.find { it.team === red && it.type.name == "dp-flux" })
        for (u in Groups.unit.copy()) if (isCombat(u, red) && u !== lastShip) u.kill()
        tick(60)
        verify(!state.gameOver && "敌舰 1\n" in client.text)
        lastShip.kill()
        tick(45)
        verify(state.gameOver && "5 / 5" in client.text && "下一波" !in client.text)
        verify(client.text == reconnect.text && client.text == state.rules.mission)
        verify(peers.all { !it.rules.waves && !it.rules.waveTimer && it.rules.attackMode })
        val total = broadcasts
        mission.sync()
        verify(broadcasts == total && client.received == total)
        println("PASS last enemy, five-star result and $total reliable broadcasts without duplicates")
        exitProcess(0)
    }
}
