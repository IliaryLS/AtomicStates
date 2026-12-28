package mapScript

import mindustry.Vars
import mindustry.ai.types.NoAI
import mindustry.content.Blocks
import mindustry.content.StatusEffects
import mindustry.core.World
import mindustry.game.MapObjectives.TextMarker
import mindustry.game.Team
import mindustry.gen.Call
import mindustry.gen.Building
import mindustry.gen.CreateMarkerCallPacket
import mindustry.gen.Groups
import mindustry.gen.Player
import mindustry.gen.RemoveMarkerCallPacket
import mindustry.gen.Unit as Ship
import mindustry.net.NetConnection
import mindustry.world.blocks.environment.StaticWall

/** The server decides contacts. Small allied vision sources let stock clients draw them. */
class StraitVision(private val sessions: Map<String, Player>) {
    private data class Profile(val sea: Int, val air: Int, val guns: Int)
    private val profiles = mapOf(
        "dp-wake" to Profile(38, 22, 112),
        "dp-flux" to Profile(46, 26, 144),
        "dp-momentum" to Profile(72, 42, 192),
        "dp-apex" to Profile(108, 68, 256),
        "dp-frontier" to Profile(92, 58, 0)
    )
    private val sight = requireNotNull(Vars.content.unit("dp-strait-vision"))
    private val fire = requireNotNull(Vars.content.statusEffect("dp-naval-fire"))
    private val aircraft = requireNotNull(Vars.content.unit("dp-frontier-saiun"))
    private val scouts = ArrayList<Ship>()
    private val operation = Vars.state.rules.tags.get("tide-mode") == "newport-v1"
    private val stations = ArrayList<Building>(3)
    private val contacts = mutableMapOf<Ship, Contact>()
    // A team's last eye must survive the snapshot and the asynchronous fog update.
    // Reuse it on the next contact instead of accumulating one per sunken hull.
    private val parked = mutableMapOf<Team, ArrayList<Ship>>()
    private var nextMarker = 4301850
    private var nextScan = 0.0

    companion object {
        const val FLASH = 12 * 60
        const val FADE = 60
        const val MEMORY = 15 * 60
        const val PROXIMITY = 8
        const val SCAN = 6

        @JvmStatic fun blocked(a: Ship, b: Ship): Boolean {
            // Use the rock floors too. Decorative walls alone leave holes through the ridges.
            return World.raycast(a.tileX(), a.tileY(), b.tileX(), b.tileY()) { x, y ->
                val tile = Vars.world.tile(x,y)
                tile != null && (tile.block() is StaticWall || tile.floor() === Blocks.stone ||
                    tile.floor() === Blocks.dacite)
            }
        }
    }

    private inner class Contact(val target: Ship) {
        val profile = profiles.getValue(target.type.name)
        val enemy = if (target.team == Team.sharded) Team.crux else Team.sharded
        val markerId = nextMarker++
        val viewers = mutableSetOf<NetConnection>()
        var beacon: Ship? = null
        var cause = ""
        var bloomUntil = 0.0
        var lastSeen = Double.NEGATIVE_INFINITY
        var x = 0f
        var y = 0f
        var historyUntil = 0.0
        var burning = false

        fun sea(now: Double) = maxOf(profile.sea + (if (burning) 12 else 0),
            if (now < bloomUntil) profile.guns else 0)

        fun detect(now: Double): String {
            burning = target.hasEffect(fire) || target.hasEffect(StatusEffects.burning)
            if (enemy === Team.sharded) {
                for (station in stations) {
                    val radius = station.fogRadius() * Vars.tilesize
                    if (radius > 0f && station.dst2(target) <= radius * radius) return "雷达"
                }
            }
            val range = sea(now) * Vars.tilesize.toFloat()
            val close = PROXIMITY * Vars.tilesize.toFloat()
            for (vessel in contacts.keys) {
                if (vessel.team !== enemy || !vessel.isValid) continue
                val dist2 = vessel.dst2(target)
                if (dist2 <= close * close) return "近距"
                if (dist2 <= range * range && !blocked(vessel, target)) return "海面"
            }
            val air = profile.air * Vars.tilesize.toFloat()
            for (plane in scouts) {
                if (plane.team === enemy && plane.dst2(target) <= air * air)
                    return "空中"
            }
            return ""
        }

        fun illuminate() {
            // Unit.inFogTo samples eight edges for hitSize > 16, never the centre.
            val offset = if (target.hitSize <= 16f) 0f else target.hitSize * 0.5f
            val sx = if (target.x + offset < Vars.world.unitWidth() - Vars.tilesize) target.x + offset
                else target.x - offset
            val eye = beacon?.takeIf { it.isValid } ?: acquire(enemy)
            eye.set(sx, target.y)
            if (!eye.isAdded) eye.add()
            beacon = eye
        }

        fun park() {
            val eye = beacon ?: return
            beacon = null
            if (!eye.isAdded) return
            val home = enemy.core()
            if (home == null || !eye.isValid) {
                Call.unitDespawn(eye)
                return
            }
            eye.set(home.x, home.y)
            parked.getOrPut(enemy) { ArrayList() }.add(eye)
        }

        fun clearHistory() {
            for (con in viewers) if (con.isConnected)
                con.send(RemoveMarkerCallPacket().also { it.id = markerId }, true)
            viewers.clear()
            historyUntil = 0.0
        }

        fun showHistory() {
            // Never put a team's last known position into state.markers (broadcast to everyone).
            for (p in sessions.values) {
                if (p.team() !== enemy || !viewers.add(p.con)) continue
                p.con.send(CreateMarkerCallPacket().also {
                    it.id = markerId
                    it.marker = TextMarker("[lightgray]◇ 旧位[]", x, y).apply { fontSize = 0.75f }
                }, true)
            }
        }

        fun scan(now: Double) {
            val seen = detect(now)
            if (seen.isNotEmpty()) {
                if (historyUntil > 0) clearHistory()
                lastSeen = now
                x = target.x
                y = target.y
                cause = seen
            } else if (cause.isNotEmpty() && now - lastSeen >= FADE) {
                cause = ""
                park()
                historyUntil = now + MEMORY
            }
            if (historyUntil > now) showHistory()
            else if (historyUntil > 0) clearHistory()
        }

        fun close() {
            clearHistory()
            park()
        }
    }

    private fun acquire(team: Team): Ship {
        val pool = parked[team]
        while (pool != null && pool.isNotEmpty()) {
            val eye = pool.removeAt(pool.lastIndex)
            if (eye.isValid) return eye
        }
        return sight.create(team).apply { controller(NoAI()) }
    }

    fun track(ship: Ship) {
        if (ship !in contacts) contacts[ship] = Contact(ship)
    }

    fun spotted(ship: Ship) = ship.isValid && !contacts[ship]?.cause.isNullOrEmpty()

    private fun station(x: Int, y: Int) {
        val b = Vars.world.build(x,y) ?: return
        if (b.team === Team.sharded && b.block.name == "dp-station-radar" && b.isValid) stations.add(b)
    }

    fun fired(owner: Ship, now: Double) {
        if (operation && owner.isValid && owner.type.name in profiles) track(owner)
        val c = contacts[owner] ?: return
        if (c.profile.guns > 0) c.bloomUntil = now + FLASH
    }

    fun update(now: Double) {
        val scan = now >= nextScan
        if (scan) {
            nextScan = now + SCAN
            scouts.clear()
            if (operation) {
                stations.clear()
                station(276,294)
                station(148,214)
                station(192,92)
            }
            for (u in Groups.unit) {
                if (!u.isValid) continue
                if (u.type === aircraft) scouts.add(u)
                else if (operation && u.type.name in profiles &&
                    (u.team === Team.sharded || u.team === Team.crux)) track(u)
            }
        }
        val it = contacts.values.iterator()
        while (it.hasNext()) {
            val c = it.next()
            if (!c.target.isValid) {
                c.close()
                it.remove()
                continue
            }
            if (scan) c.scan(now)
        }
        // Release expired contacts before assigning this frame's new ones.
        for (c in contacts.values) {
            // The wave team uses the contact list directly. It has no player or core to park an eye on.
            if (c.cause.isNotEmpty() && (!operation || c.enemy === Team.sharded)) c.illuminate()
        }
    }

    fun indicator(ship: Ship, now: Double): String {
        val c = contacts[ship] ?: return ""
        val status = if (c.cause.isEmpty()) "[#91e3c4]隐蔽中[]" else "[#ff9a72]已被发现 · " + c.cause + "[]"
        val seconds = kotlin.math.ceil((c.bloomUntil - now) / 60).toInt()
        val flash = if (seconds > 0) "  [orange]主炮暴露 " + seconds + " 秒[]" else ""
        return "\n" + status + "  海面 " + c.sea(now) + " 格  空中 " + c.profile.air + " 格" +
            (if (c.burning) "  [scarlet]起火[]" else "") + flash
    }

    fun close() {
        for (c in contacts.values) c.close()
        // A world reset may already have discarded the old units.
        for (pool in parked.values) for (eye in pool) if (eye.isAdded) Call.unitDespawn(eye)
        parked.clear()
        contacts.clear()
        scouts.clear()
        stations.clear()
    }
}
