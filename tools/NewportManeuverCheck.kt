import arc.math.Angles
import arc.math.geom.Vec2
import mapScript.NewportEscort
import mapScript.StraitSalvo
import mapScript.StraitVision
import mindustry.Vars
import mindustry.game.Team
import mindustry.gen.Groups
import mindustry.gen.Player
import kotlin.math.abs
import kotlin.system.exitProcess

/** Compile with NewportCheck.java and the vision, salvo and escort scripts. Run with one Newport WOWS .msav. */
fun main(args: Array<String>) = NewportCheck.launch(args, ManeuverCheck())

private class ManeuverCheck : NewportCheck() {
    override fun checkProfile(map: mindustry.maps.Map) {
        kotlin.check(Vars.state.rules.tags.get("tide-mode") == "newport-v1")
    }

    override fun prepareFleet() {
        attacker("flux", 210)
        attacker("momentum", 245)
        attacker("frontier", 1200)
        // Present the target on the opposite side of the inbound course during the broadside.
        attacker("apex", 305, distance = -52, facing = 160f, y = 315)
        battleship()
        destroyer()
        cruiser()
        carrier()
        torpedo(0f, allied = true)
        torpedo(14f)
        torpedo(0f)
        incomingShell(Team.sharded, "wake", 0f)
        incomingShell(Team.crux, "apex", 90f)
        exitProcess(0)
    }
}

private const val tile = 8f

private fun report(passed: Boolean, message: String) {
    check(passed) { message }
    println("PASS " + message)
}

// Use the long northern channel, well outside repair and shore fire. Keep the target
// under an actual registered Player so its AI cannot chase or shoot back with its main guns.
private class Duel(
    hull: String, target: String, distance: Int, facing: Float, y: Int = 384, team: Team = Team.sharded
) : AutoCloseable {
    val vision = StraitVision(emptyMap())
    private val escort = NewportEscort(vision)
    private val salvo = StraitSalvo(listOf("wake", "flux", "momentum", "apex", "frontier"))
    val ship = Vars.content.unit("dp-" + hull).spawn(team, 210 * tile, y * tile)
    private val opponent = if (team === Team.crux) Team.sharded else Team.crux
    val enemy = Vars.content.unit("dp-" + target).spawn(opponent, 210 * tile, (y - distance) * tile)
    private val player = Player.create()
    private val bow = Vec2()
    var forward = 0f
    var main = 0
    val angle get() = Angles.angleDist(ship.rotation, ship.angleTo(enemy))
    val aspect get() = minOf(angle, 180f - angle)
    val range get() = ship.dst(enemy) / tile

    init {
        check(ship.floorOn().isLiquid && enemy.floorOn().isLiquid && !StraitVision.blocked(ship, enemy))
        ship.rotation = facing
        if (team === Team.sharded) {
            ship.flag = 430185.0
            escort.guard(ship)
        }
        player.team(opponent)
        player.add()
        player.unit(enemy)
        salvo.onMainShot = {
            if (it === ship) main++
            vision.fired(it, Vars.state.tick)
        }
    }

    fun step() {
        val x = ship.x
        val y = ship.y
        val old = ship.rotation
        val previous = ship.speedMultiplier
        vision.update(Vars.state.tick)
        escort.update(Vars.state.tick)
        NewportCheck.tick(1)
        salvo.update()
        check(enemy.controller() === player && enemy.isValid) { "Lost the stationary target" }
        check(ship.isValid) { "$ship sank during trial" }
        // Movement integrates the previous velocity before the controller turns and applies thrust.
        // Test both projections in open water, allowing stops, pivots and coordinate rounding.
        val speed = bow.trns(ship.rotation, 1f).dot(ship.vel)
        val travel = bow.trns(old, 1f).dot(ship.x - x, ship.y - y)
        check(speed >= -.001f && travel >= -.001f) {
            "${ship.team} ${ship.type.name} reversed at tick ${Vars.state.tick}: speed=$speed, travel=$travel"
        }
        forward += travel / tile
        val allowed = ship.type.rotateSpeed * maxOf(previous, ship.speedMultiplier)
        val turn = Angles.angleDist(ship.rotation, old)
        check(turn <= allowed + .005f) { "Excess turn $turn > $allowed on $ship" }
    }

    override fun close() {
        escort.close()
        vision.close()
        player.clearUnit()
        player.remove()
        // Isolate trials from surviving aircraft and shots, including lingering torpedoes.
        for (u in Groups.unit.toList()) u.remove()
        for (b in Groups.bullet.toList()) b.remove()
        NewportCheck.tick(5)
    }
}

private fun battleship() = Duel("apex", "apex", 86, 0f).use { d ->
    val cycle = d.ship.mounts.first().weapon.reload.toInt()
    var first = -1
    var closed = 0f
    var samples = 0
    var reopened = 0f
    var firstRounds = 0
    var nextRounds = 0
    repeat(cycle * 7 / 4) { t ->
        val before = d.main
        d.step()
        if (d.main > before && first < 0) first = t
        if (first >= 0) {
            val dt = t - first
            // Average the middle of the reload so a momentary helm correction does not pass.
            if (dt in cycle / 4..cycle * 2 / 3) {
                closed += d.aspect
                samples++
            }
            if (dt < cycle / 2) firstRounds = d.main
            else if (d.main > before) {
                reopened = maxOf(reopened, d.aspect)
                nextRounds += d.main - before
            }
        }
    }
    check(samples > 0) { "No initial salvo" }
    closed /= samples
    report(firstRounds == 9 && nextRounds == 9 && closed < 50f && reopened > 60f && reopened - closed > 20f,
        "BB rounds $firstRounds -> $nextRounds, reload angle $closed, next salvo angle $reopened")
}

private fun destroyer() = Duel("flux", "frontier", 48, 270f).use { d ->
    val tubes = d.ship.mounts.filter { it.weapon.bullet.underwater }
    // Aim with loaded guns and temporarily empty tubes. Withdrawal should follow an actual spread.
    for (m in tubes) m.reload = 75f
    val torpedoes = mutableSetOf<Int>()
    var launch = -1
    var launchRange = 0f
    var retreat = 0f
    var turn = 0f
    repeat(300) { t ->
        d.step()
        for (b in Groups.bullet) if (b.owner === d.ship && b.type.underwater) torpedoes.add(b.id)
        if (t < 55) check(d.angle < 25f && torpedoes.isEmpty()) { "Withdrew before torpedoes were ready" }
        if (torpedoes.isNotEmpty() && launch < 0) {
            launch = t
            launchRange = d.range
        }
        if (launch >= 0 && t - launch in 1..200) {
            retreat = maxOf(retreat, d.range - launchRange)
            turn = maxOf(turn, d.angle)
        }
    }
    report(torpedoes.size == 6 && retreat > 8f && turn > 110f,
        "DD torpedoes ${torpedoes.size}, range gained $retreat, angle $turn")
}

private fun cruiser() = Duel("momentum", "frontier", 55, 270f).use { d ->
    var kiting = false
    var flank = 0f
    repeat(290) {
        val before = d.main
        d.step()
        if (d.main > before && d.angle in 110f..160f) kiting = true
        flank = maxOf(flank, abs(d.ship.x / tile - 210))
    }
    report(kiting && flank > 4f && d.range > 63f,
        "CA lateral $flank, range ${d.range}, firing while kiting $kiting, rounds ${d.main}")
}

private fun carrier() = Duel("frontier", "apex", 52, 270f).use { d ->
    var turn = 0f
    var launch = false
    repeat(1200) {
        d.step()
        turn = maxOf(turn, d.angle)
        if (Groups.unit.any { u -> u.team === Team.sharded && u.type.name == "dp-frontier-saiun" }) launch = true
    }
    report(turn > 140f && d.range > 57f && launch,
        "CV angle $turn, range ${d.range}, aircraft launched $launch")
}

private fun torpedo(offset: Float, allied: Boolean = false) = Duel("wake", "flux", -78, 90f, 334).use { d ->
    repeat(10) { d.step() }
    check(!d.vision.spotted(d.enemy))
    val x = d.ship.x
    val source = d.enemy.mounts.first().weapon.bullet
    val team = if (allied) Team.sharded else Team.crux
    source.create(if (allied) d.ship else d.enemy, team, x + offset * tile, d.ship.y + 40 * tile, 270f)
    var lateral = 0f
    // The torpedo is still beyond local detection range after these frames.
    repeat(25) { d.step() }
    check(d.ship.within(x, 334 * tile, tile))
    repeat(150) {
        d.step()
        lateral = maxOf(lateral, abs(d.ship.x - x) / tile)
    }
    val threat = !allied && offset == 0f
    check(!d.vision.spotted(d.enemy)) { "The torpedo revealed its launcher" }
    report(d.ship.healthf() == 1f && (if (threat) lateral > 2f else lateral < 1f),
        "Torpedo $team offset $offset, lateral $lateral, hp ${d.ship.healthf()}")
}

private fun incomingShell(team: Team, hull: String, facing: Float) {
    // Red keeps navigating toward port while blue holds station. Record each AI's
    // normal course, then aim one real shell at its expected position at impact.
    val frames = 80
    val course = ArrayList<Vec2>()
    val headings = FloatArray(frames)
    fun duel() = Duel(hull, "apex", -112, facing, 310, team)
    duel().use { d ->
        repeat(10) { d.step() }
        repeat(frames) { i ->
            d.step()
            course.add(Vec2(d.ship.x, d.ship.y))
            headings[i] = d.ship.rotation
        }
    }
    for (overshoot in listOf(16f, 0f)) duel().use { d ->
        repeat(10) { d.step() }
        check(!d.vision.spotted(d.enemy))
        val shell = d.enemy.mounts.first().weapon.bullet.fragBullet
        val aim = course.last()
        val lifetime = frames + overshoot * tile / shell.speed
        shell.create(d.enemy, d.enemy.team, aim.x, aim.y + frames * shell.speed, 270f,
            -1f, 1f, lifetime / shell.lifetime, null)
        repeat(frames - 1) { i ->
            d.step()
            check(d.ship.within(course[i], .01f) && Angles.angleDist(d.ship.rotation, headings[i]) < .01f) {
                "$team $hull changed course for a shell before impact at frame $i"
            }
        }
        repeat(lifetime.toInt() - frames + 10) { d.step() }
        report((d.ship.healthf() < 1f) == (overshoot == 0f),
            "$team $hull kept course, shell overshoot $overshoot, hp ${d.ship.healthf()}")
    }
}

private fun attacker(hull: String, frames: Int, distance: Int = 52, facing: Float = 270f, y: Int = 350) =
    Duel(hull, "frontier", distance, facing, y, Team.crux).use { d ->
        var launched = false
        var turn = 0f
        repeat(frames) {
            d.step()
            turn = maxOf(turn, Angles.angleDist(facing, d.ship.rotation))
            if (!launched) launched = when (hull) {
                "flux" -> Groups.bullet.any { b -> b.owner === d.ship && b.type.underwater }
                "frontier" -> Groups.unit.any { a -> a.team === Team.crux && a.type.name == "dp-frontier-saiun" }
                else -> d.main > 0
            }
        }
        report(launched && turn > 60f && d.forward > 1f,
            "Red $hull advanced ${d.forward} tiles, turned $turn degrees, fired $launched")
    }
