import arc.Core
import mapScript.NewportWatch
import mapScript.StraitMotion
import mapScript.StraitRound
import mapScript.StraitVision
import mindustry.Vars
import mindustry.ai.types.NoAI
import mindustry.core.GameState
import mindustry.game.Team
import mindustry.gen.Groups
import mindustry.gen.MenuCallPacket
import mindustry.gen.Player
import mindustry.gen.Unit as Ship
import mindustry.io.SaveIO
import mindustry.net.Net
import mindustry.net.NetConnection
import kotlin.check as verify
import kotlin.system.exitProcess

/** Compile with NewportCheck.java and 430185.{newport,escort,rules,motion,vision}.kt.
 * Run NewportWatchCheckKt with the WOWS Newport .msav. No script host or sockets are needed. */
fun main(args: Array<String>) = NewportCheck.launch(args, WatchTest())

private class Captain(id: String) : NetConnection("in-memory") {
    var menu: MenuCallPacket? = null

    init {
        uuid = id
        player = Player.create()
        player.con = this
        player.name = id
        player.team(Team.sharded)
        player.add()
    }

    override fun send(packet: Any, reliable: Boolean) {
        if (packet is MenuCallPacket) menu = packet
    }
    override fun isConnected() = true
    override fun close() {}

    fun offer(count: Int): Int {
        val shown = checkNotNull(menu) { "No menu for $uuid" }
        verify(shown.options.sumOf { it.size } == count) { "Expected $count options for $uuid" }
        return shown.menuId
    }
}

// A fresh session on load ensures nothing from the previous in-memory roster can leak through.
private class Roster {
    private val sessions = mutableMapOf<String, Player>()
    private val ships = mutableMapOf<String, Ship>()
    private val motion = mutableMapOf<String, StraitMotion>()
    private val vision = StraitVision(sessions)
    val watch = NewportWatch(vision, sessions, ships, motion, StraitRound.hulls, "test") { p, team, ship ->
        if (p.unit() !== ship) p.clearUnit()
        p.team(team)
        if (ship != null && p.unit() !== ship) {
            p.unit(ship)
            p.set(ship)
        }
    }

    fun leave(c: Captain) {
        verify(sessions.remove(c.uuid) === c.player)
        motion.remove(c.uuid)
        watch.leave(c.uuid)
        ships[c.uuid]?.takeIf { it.isValid }?.controller(NoAI())
        c.player.remove()
    }

    fun disqualify(c: Captain) {
        // The production listener relinquishes the ship after Watch records the penalty.
        verify(watch.disqualify(c.uuid) && !watch.disqualify(c.uuid))
        motion.remove(c.uuid)
        c.player.clearUnit()
        ships.remove(c.uuid)!!.kill()
    }

    fun step(seconds: Int = 1) {
        repeat(seconds * 60) {
            vision.update(Vars.state.tick)
            watch.update(Vars.state.tick)
            NewportCheck.tick(1)
        }
    }

    fun close() {
        watch.close()
        vision.close()
    }
}

private class WatchTest : NewportCheck() {
    override fun checkProfile(map: mindustry.maps.Map) {
        verify(Vars.state.rules.tags.get("tide-mode") == "newport-v1" && !Vars.state.rules.waveTimer)
    }

    private fun fleet() = Groups.unit.filter {
        it.isValid && it.team === blue && it.type.name.removePrefix("dp-") in StraitRound.hulls && it.flag != 701.0
    }

    override fun prepareFleet() {
        Vars.net = object : Net(null) {
            override fun active() = true
            override fun server() = true
            override fun send(packet: Any, reliable: Boolean) {}
        }
        val roster = Roster()
        val watch = roster.watch
        val a = Captain("captain-a")
        val b = Captain("captain-b")
        roster.step()
        val extras = List(8) { Captain("extra-$it") }
        roster.step()
        val waiting = Captain("waiting")
        roster.step()
        verify(waiting.menu == null)
        roster.leave(extras.first())
        waiting.offer(5)
        roster.leave(waiting)
        extras.drop(1).forEach { roster.leave(it) }
        println("PASS waiting captain gets a vacant seat before launch")
        watch.choose(a.player, a.offer(5), StraitRound.hulls.indexOf("wake"))
        watch.choose(b.player, b.offer(5), StraitRound.hulls.indexOf("apex"))
        roster.step(StraitRound.PREP - 3)
        verify(fleet().isEmpty() && !watch.launched && !Vars.state.rules.waveTimer)
        roster.step()
        verify(watch.launched && Vars.state.rules.waveTimer && !Vars.state.rules.waveSending)
        verify(fleet().size == 10 && a.player.unit().type.name == "dp-wake" && b.player.unit().type.name == "dp-apex")
        val late = Captain("late")
        roster.step()
        watch.menu(late.player)
        verify(late.player.dead() && late.menu == null)
        println("PASS timed lobby, free choices, AI fills ten seats and late arrivals spectate")

        val romeo = Vars.content.unit("dp-momentum").spawn(blue, 398 * 8f, 232 * 8f)
        romeo.flag = 701.0
        a.player.unit().kill()
        b.player.unit().kill()
        roster.step()
        val first = fleet().single { it.type.name == "dp-frontier" }
        verify(fleet().size == 8 && !first.isPlayer && romeo.isValid)
        val offerA = a.offer(8)
        val offerB = b.offer(8)
        val fire = Vars.content.statusEffect("dp-naval-fire")
        val flood = Vars.content.statusEffect("dp-flooding")
        first.health = first.maxHealth * .37f
        first.mounts[0].reload = 129f
        first.apply(fire, 300f)
        first.apply(flood, 180f)
        val x = first.x
        val y = first.y
        val hp = first.health
        watch.choose(a.player, offerA, 0)
        verify(a.player.unit() === first && first.x == x && first.y == y && first.health == hp)
        verify(first.mounts[0].reload == 129f && first.getDuration(fire) == 300f && first.getDuration(flood) == 180f)
        watch.choose(b.player, offerB, 0)
        verify(b.player.dead() && b.offer(7) != offerB)
        watch.choose(b.player, offerB, 1)
        verify(b.player.dead())
        watch.choose(b.player, b.offer(7), 1)
        val second = b.player.unit()
        verify(second.isValid && second !== first && second !== romeo && fleet().size == 8)
        println("PASS conflicting claims, stale menu rejection, exact hull, position, HP, reload, fire and flood")

        roster.leave(a)
        roster.step()
        val back = Captain(a.uuid)
        roster.step()
        verify(back.player.unit() === first && b.player.unit() === second)
        roster.disqualify(back)
        roster.leave(back)
        val locked = Captain(a.uuid)
        roster.step()
        watch.menu(locked.player)
        verify(locked.player.dead() && locked.menu == null && fleet().size == 7)
        println("PASS reconnect keeps reassigned hull and disqualification survives reconnect")

        val seat = second.flag
        val hull = second.type.name
        val remaining = Vars.state.wavetime
        for (captain in listOf(b, late, locked)) roster.leave(captain)
        val save = Core.settings.dataDirectory.child("watch.msav")
        SaveIO.write(save)
        roster.close()
        SaveIO.load(save)
        Vars.state.set(GameState.State.playing)
        val restored = Roster()
        val survivor = Captain(b.uuid)
        val banned = Captain(a.uuid)
        val spectator = Captain(late.uuid)
        restored.step()
        verify(restored.watch.launched && fleet().size == 7 && Vars.state.wavetime in remaining-61f..remaining-59f)
        verify(survivor.player.unit().flag == seat && survivor.player.unit().type.name == hull)
        for (c in listOf(banned, spectator)) {
            restored.watch.menu(c.player)
            verify(c.player.dead() && c.menu == null)
        }
        println("PASS clean save/load restores the reassigned seat, clock, penalties and spectator lock")

        for (available in 6 downTo 0) {
            survivor.menu = null
            survivor.player.unit().kill()
            restored.step()
            verify(survivor.player.dead() && fleet().size == available)
            if (available > 0) {
                restored.watch.choose(survivor.player, survivor.offer(available), 0)
                verify(survivor.player.unit().isValid && survivor.player.unit().flag == seat)
                verify(fleet().size == available)
            }
        }
        restored.watch.menu(survivor.player)
        verify(survivor.menu == null && survivor.player.dead() && fleet().isEmpty())
        verify(Groups.unit.any { it.isValid && it.team === blue && it.flag == 701.0 && !it.isPlayer })
        println("PASS all six reserves exhausted without extra spawns or taking Romeo")
        restored.close()
        exitProcess(0)
    }
}
