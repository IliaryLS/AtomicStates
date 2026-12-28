import arc.ApplicationListener
import arc.Core
import arc.backend.headless.HeadlessApplication
import arc.math.Angles
import arc.util.Time
import mapScript.StraitMotion
import mindustry.Vars
import mindustry.content.Blocks
import mindustry.core.NetServer
import mindustry.core.Platform
import mindustry.core.UI
import mindustry.game.Team
import mindustry.gen.ClientSnapshotCallPacket
import mindustry.gen.Player
import mindustry.gen.SetPositionCallPacket
import mindustry.net.Net
import mindustry.net.NetConnection
import mindustry.ui.Fonts
import kotlin.math.abs
import kotlin.system.exitProcess

/** Compile with GlintGameplay.java and 430185.motion.kt. Run beside the --strait assets directory. */
fun main() {
    Vars.platform = object : Platform {}
    Vars.net = object : Net(Vars.platform.getNet()) {
        override fun server() = true // capture correction RPCs on an in-memory connection
    }
    HeadlessApplication(object : ApplicationListener {
        override fun init() {
            Core.settings.setDataDirectory(Core.files.local("dist/vision-motion/run-" + System.nanoTime()))
            Vars.loadLocales = false
            Vars.headless = true
            Vars.loadSettings()
            Vars.init()
            UI.loadColors()
            Fonts.loadContentIconsHeadless()
            Vars.content.createBaseContent()
            Vars.content.createModContent()
            Vars.content.init()
            Vars.mods.loadModPatches()
            Vars.logic = GlintGameplay()
            Vars.netServer = NetServer()
            GlintGameplay.loadDefinitions()
            GlintGameplay.arena()
            for (tile in Vars.world.tiles) tile.setFloor(Blocks.deepwater.asFloor())
            checks()
            exitProcess(0)
        }
    }) { it.printStackTrace(); exitProcess(1) }
}

private class Pilot(hull: String, facing: Float = 0f) {
    val ship = GlintGameplay.type(hull).spawn(Team.sharded, 320f, 640f)
    val corrections = mutableListOf<SetPositionCallPacket>()
    val connection = object : NetConnection("local") {
        override fun send(value: Any?, reliable: Boolean) {
            if (value is SetPositionCallPacket) corrections.add(value)
        }
        override fun close() {}
    }
    val motion: StraitMotion
    var t = 0.0
    private var next = 1

    init {
        val p = Player.create()
        p.team(ship.team)
        p.con = connection
        connection.player = p
        p.add()
        p.unit(ship)
        ship.rotation = facing
        check(ship.isRemote)
        motion = StraitMotion(ship, t)
    }

    fun report(px: Float = ship.x, py: Float = ship.y, heading: Float = ship.rotation,
               vx: Float = 0f, vy: Float = 0f, fire: Boolean = false): String? {
        val packet = ClientSnapshotCallPacket().apply {
            snapshotID = next++
            unitID = ship.id
            x = px
            y = py
            rotation = heading
            xVelocity = vx
            yVelocity = vy
            pointerX = 98f
            pointerY = 630f
            shooting = fire
        }
        val violation = motion.filter(packet, t)
        if (violation != null) return violation
        check(packet.x == ship.x && packet.y == ship.y && packet.rotation == ship.rotation)
        check(packet.shooting == fire && packet.pointerX == 98f && packet.pointerY == 630f)
        packet.handleServer(connection)
        check(connection.lastReceivedClientSnapshot == packet.snapshotID)
        check(ship.vel.len() <= ship.speed() + .001f)
        return null
    }

    fun frame(dt: Float = 1f) {
        val oldX = ship.x
        val oldY = ship.y
        val oldAngle = ship.rotation
        val speed = ship.speed()
        val turn = ship.type.rotateSpeed * ship.speedMultiplier
        t += dt
        motion.update(t)
        val x = ship.x
        val y = ship.y
        val angle = ship.rotation
        check(ship.dst(oldX, oldY) <= speed * dt + .001f)
        check(Angles.angleDist(oldAngle, angle) <= turn * dt + .001f)
        // Remote unit update includes the engine's velocity, collision and interpolation steps.
        Time.delta = dt
        ship.update()
        check(ship.x == x && ship.y == y && Angles.angleDist(angle, ship.rotation) < .001f)
        Time.delta = 1f
    }
}

private fun checks() {
    for (id in listOf("wake", "flux", "momentum", "apex", "frontier")) {
        val pilot = Pilot(id, 359f)
        val s = pilot.ship
        val speed = s.speed()
        check(abs(speed - s.type.speed * 1.3f) < .0001f)
        for (tick in 0 until 180) {
            if (tick % 4 == 0) {
                val heading = (359f + s.type.rotateSpeed * tick) % 360
                check(pilot.report(320f + speed * tick, heading = heading, vx = speed) == null)
            }
            pilot.frame()
        }
        check(abs(s.x - (320f + speed * 176)) < .02f) { "$id speed=$speed x=${s.x}" }
        check(Angles.angleDist(s.rotation, (359f + s.type.rotateSpeed * 176) % 360) < .03f)
        println("PASS $id deepwater speed $speed, full turn through zero, remote snapshot and interpolation")
    }

    val pivot = Pilot("apex", 2f)
    repeat(120) {
        check(pivot.report(heading = 2f - it * .2f, fire = it % 2 == 0) == null)
        pivot.frame(.5f)
    }
    check(pivot.ship.x == 320f && Angles.angleDist(pivot.ship.rotation, 338.2f) < .01f)
    check(pivot.report(heading = 115f) == "舰艏瞬转")
    println("PASS stationary fractional turns, independent gun aim, rejected instantaneous heading")

    val entry = Pilot("flux")
    check(entry.report(1200f, 300f, 180f) == null)
    entry.frame()
    check(entry.ship.x == 320f && entry.ship.rotation == 0f)
    check(entry.report() == null)
    check(entry.report(900f) == "瞬移")
    check(entry.ship.x == 320f)
    check(entry.report(Float.NaN, Float.POSITIVE_INFINITY, vx = Float.NaN) == null)
    entry.frame()
    check(entry.ship.x == 320f && entry.ship.vel.isZero)
    println("PASS ignored stale first pose, rejected teleport before vanilla handler, finite state")

    val rejoin = Pilot("flux", 180f)
    check(rejoin.report(1200f, 0f, 0f) == null)
    rejoin.frame()
    check(rejoin.report(1200f, 0f, 0f) == "瞬移")
    check(rejoin.ship.x == 320f && rejoin.ship.rotation == 180f)

    val corrected = Pilot("flux")
    repeat(80) { i ->
        check(corrected.report(320f + 3f * i) == null)
        corrected.frame()
    }
    val first = corrected.corrections.first()
    check(corrected.corrections.size in 2..3 && corrected.ship.x - first.x > 48f)
    check(corrected.report(first.x, first.y) == null)
    check(corrected.report(1200f) == "瞬移")
    println("PASS repeated stale pose rejected, delayed correction allowed only near a server-sent position")

    val delayed = Pilot("flux")
    check(delayed.report() == null)
    repeat(120) { delayed.frame() }
    check(delayed.report(470f, heading = 170f) == null)
    repeat(90) { delayed.frame() }
    check(delayed.ship.x <= 320f + 12 * delayed.ship.speed() + .001f)
    println("PASS delayed packet, idle time did not become a jump allowance")

    val steps = Pilot("apex")
    val s = steps.ship
    check(steps.report() == null)
    repeat(80) { i ->
        repeat(4) {
            check(steps.report(321f + i * 2f, heading = 3f * i, vx = 50f, vy = 50f) == null)
        }
        steps.frame()
    }
    check(s.x <= 320f + 80 * s.speed() + .01f)
    check(Angles.angleDist(s.rotation, 0f) <= 80 * s.type.rotateSpeed + .01f)
    println("PASS repeated sub-threshold steps and same-tick bursts obey cumulative limits")

    val shore = Pilot("flux")
    for (y in 50..110) Vars.world.tile(44, y).setFloor(Blocks.stone.asFloor())
    repeat(80) { tick ->
        shore.ship.speedMultiplier = .5f
        check(shore.report(320f + tick, heading = tick * 2f) == null)
        shore.frame()
    }
    check(shore.ship.x in 325f..348f && shore.ship.rotation <= 90.01f)
    println("PASS movement and turn slowdown, dry shoreline blocked at x=${shore.ship.x}")
}
