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

    fun offer(count: Int, title: String = ""): Int {
        val shown = checkNotNull(menu) { "No menu for $uuid" }
        verify(title in shown.title) { "Unexpected menu for $uuid: ${shown.title}" }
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

    fun refresh() {
        vision.update(Vars.state.tick)
        watch.update(Vars.state.tick)
    }

    fun step(seconds: Int = 1) {
        repeat(seconds * 60) {
            refresh()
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

    private fun seats() = (1..10).mapNotNull { seat ->
        Vars.state.rules.tags.get("newport-seat-$seat")?.let { seat to it }
    }.toMap()

    override fun prepareFleet() {
        Vars.net = object : Net(null) {
            override fun active() = true
            override fun server() = true
            override fun send(packet: Any, reliable: Boolean) {}
        }
        val roster = Roster()
        val watch = roster.watch
        val a = Captain("captain-a")
        roster.step()
        val extras = List(9) { Captain("extra-$it") }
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
        roster.step(StraitRound.PREP - 3)
        verify(fleet().isEmpty() && !watch.launched && !Vars.state.rules.waveTimer)
        roster.step()
        verify(watch.launched && Vars.state.rules.waveTimer && !Vars.state.rules.waveSending)
        verify(fleet().size == 10 && a.player.unit().type.name == "dp-wake")
        val initial = seats()
        val originalFlag = a.player.unit().flag
        verify(initial.keys == setOf(1))
        println("PASS timed lobby, free choice and nine AI reserves")

        val b = Captain("late")
        roster.step()
        val closed = b.offer(9, "中途加入")
        verify(b.player.dead() && seats() == initial)
        watch.choose(b.player, closed, -1)
        b.menu = null
        watch.choose(b.player, closed, 0)
        roster.step()
        verify(b.player.dead() && b.menu == null && seats() == initial)
        watch.menu(b.player)
        val offerB = b.offer(9, "中途加入")
        verify(offerB != closed && seats() == initial)
        println("PASS late join auto-offer, cancel, stale reply and map tap without reserving a seat")

        val romeo = Vars.content.unit("dp-momentum").spawn(blue, 398 * 8f, 232 * 8f)
        romeo.flag = 701.0
        a.player.unit().kill()
        roster.step()
        val first = fleet().single { it.type.name == "dp-frontier" }
        verify(fleet().size == 9 && !first.isPlayer && romeo.isValid)
        val offerA = a.offer(9, "战沉接管")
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
        verify(first.flag == originalFlag && seats() == initial)
        watch.choose(b.player, offerB, 0)
        val refreshed = b.offer(8, "中途加入")
        verify(b.player.dead() && refreshed != offerB && seats() == initial)
        watch.choose(b.player, offerB, 1)
        verify(b.player.dead() && seats() == initial)
        watch.choose(b.player, refreshed, 1)
        val second = b.player.unit()
        val paired = seats()
        verify(second.isValid && second !== first && second !== romeo && fleet().size == 9)
        verify(second.flag == originalFlag + 1 && paired.keys == setOf(1, 2) && paired[1] == initial[1])
        verify(paired[2] != paired[1])
        println("PASS sunk vs late claim, stale menu rejection, exact hull, position, HP, reload, fire and flood")

        roster.leave(b)
        roster.step()
        val back = Captain(b.uuid)
        roster.step()
        verify(back.player.unit() === second && back.menu == null && seats() == paired)
        roster.disqualify(a)
        roster.leave(a)
        val locked = Captain(a.uuid)
        roster.step()
        watch.menu(locked.player)
        verify(locked.player.dead() && locked.menu == null && fleet().size == 8)
        val saved = seats()
        verify(saved == paired + (1 to "!${paired.getValue(1)}"))
        println("PASS reconnect keeps the late captain's hull and the disqualified captain's lock")

        val seat = second.flag
        val hull = second.type.name
        val remaining = Vars.state.wavetime
        for (captain in listOf(back, locked)) roster.leave(captain)
        val save = Core.settings.dataDirectory.child("watch.msav")
        SaveIO.write(save)
        roster.close()
        SaveIO.load(save)
        Vars.state.set(GameState.State.playing)
        val restored = Roster()
        // Join before any returning players to check that both saved seats are protected.
        val newcomer = Captain("after-load")
        restored.step()
        verify(restored.watch.launched && fleet().size == 8 && Vars.state.wavetime in remaining-61f..remaining-59f)
        verify(seats() == saved)
        restored.watch.choose(newcomer.player, newcomer.offer(7, "中途加入"), 0)
        val joined = seats()
        verify(newcomer.player.unit().isValid && newcomer.player.unit().flag == originalFlag + 2)
        verify(joined.keys == setOf(1, 2, 3) && joined - 3 == saved)
        val survivor = Captain(b.uuid)
        val banned = Captain(a.uuid)
        restored.step()
        verify(survivor.player.unit().flag == seat && survivor.player.unit().type.name == hull && survivor.menu == null)
        restored.watch.menu(banned.player)
        verify(banned.player.dead() && banned.menu == null && seats() == joined)
        println("PASS save/load preserves the clock, offline hull, late seat and penalties before another join")

        // Reload the script in place. No disconnect, SaveIO or simulation tick in between.
        survivor.player.unit().kill()
        restored.step()
        survivor.offer(6, "战沉接管")
        survivor.menu = null
        val commanded = newcomer.player.unit()
        val activeFire = Vars.content.statusEffect("dp-naval-fire")
        val activeFlood = Vars.content.statusEffect("dp-flooding")
        commanded.mounts[0].reload = 137f
        commanded.apply(activeFire, 300f)
        commanded.apply(activeFlood, 180f)
        val clock = Vars.state.wavetime
        restored.close()
        val resumed = Roster()
        resumed.refresh()
        verify(resumed.watch.launched && Vars.state.wavetime == clock && seats() == joined)
        verify(newcomer.player.unit() === commanded && commanded.controller() === newcomer.player)
        verify(commanded.mounts[0].reload == 137f)
        verify(commanded.getDuration(activeFire) == 300f && commanded.getDuration(activeFlood) == 180f)
        resumed.watch.menu(banned.player)
        verify(banned.player.dead() && banned.menu == null && survivor.player.dead())
        survivor.offer(6, "战沉接管")
        NewportCheck.tick(1) // Complete the frame started by refresh() before stepping whole seconds.
        println("PASS live script reload retains the online helm, reload, status, clock, sunk menu and penalties")

        for (available in 6 downTo 1) {
            resumed.watch.choose(survivor.player, survivor.offer(available, "战沉接管"), 0)
            verify(survivor.player.unit().isValid && survivor.player.unit().flag == seat)
            verify(fleet().size == available + 1 && seats() == joined)
            survivor.menu = null
            survivor.player.unit().kill()
            resumed.step()
            verify(survivor.player.dead() && fleet().size == available)
        }
        val spectator = Captain("no-reserves")
        resumed.step()
        for (c in listOf(survivor, spectator)) {
            resumed.watch.menu(c.player)
            verify(c.menu == null && c.player.dead() && seats() == joined)
        }
        verify(fleet().single() === newcomer.player.unit())
        verify(Groups.unit.any { it.isValid && it.team === blue && it.flag == 701.0 && !it.isPlayer })
        println("PASS no reserves left, sunk and new arrivals spectate without taking a player ship or Romeo")
        resumed.close()
        exitProcess(0)
    }
}
