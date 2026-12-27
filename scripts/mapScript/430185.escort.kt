package mapScript

import arc.math.Angles
import arc.math.geom.Vec2
import mindustry.Vars
import mindustry.ai.Pathfinder
import mindustry.ai.types.GroundAI
import mindustry.ai.types.MissileAI
import mindustry.async.PhysicsProcess
import mindustry.content.Blocks
import mindustry.core.World
import mindustry.entities.Predict
import mindustry.entities.Units
import mindustry.entities.bullet.ArtilleryBulletType
import mindustry.entities.bullet.EmptyBulletType
import mindustry.entities.units.AIController
import mindustry.game.Team
import mindustry.gen.Building
import mindustry.gen.Bullet
import mindustry.gen.Groups
import mindustry.gen.Teamc
import mindustry.gen.Unit as Ship
import mindustry.type.Weapon
import mindustry.world.blocks.environment.StaticWall

/** Newport only. The world processors still own waves, formation speed, healing and mission flags. */
class NewportEscort(private val vision: StraitVision) {
    private val tile = Vars.tilesize.toFloat()
    private val repair = Vec2(344 * tile, 92 * tile)
    private val pilots = mutableMapOf<Ship, AIController>()
    private val visible = ArrayList<Ship>()
    private val incoming = ArrayList<Bullet>()
    private var nextWatch = 0.0
    private var tick = 0.0

    // Maximum excursion from a berth and preferred combat distance, both in tiles.
    private enum class Role(val patrol: Float, val distance: Float) {
        FRIGATE(46f, 52f), DESTROYER(44f, 46f), CRUISER(32f, 112f),
        BATTLESHIP(22f, 152f), CARRIER(12f, 198f)
    }

    private fun role(ship: Ship) = when (ship.type.name) {
        "dp-wake" -> Role.FRIGATE
        "dp-flux" -> Role.DESTROYER
        "dp-momentum" -> Role.CRUISER
        "dp-apex" -> Role.BATTLESHIP
        "dp-frontier" -> Role.CARRIER
        else -> null
    }

    fun guard(ship: Ship) {
        if (!ship.isValid || ship.team !== Team.sharded || ship.isPlayer || ship in pilots) return
        install(ship, Captain(ship, role(ship) ?: return, true))
    }

    private fun install(ship: Ship, ai: AIController) {
        pilots[ship] = ai
        ship.controller(ai)
    }

    fun update(now: Double) {
        tick = now
        pilots.entries.removeAll { (ship, ai) -> !ship.isValid || ship.controller() !== ai }
        visible.clear()
        for (ship in Groups.unit) {
            if (!ship.isValid) continue
            val job = role(ship)
            if (job != null && vision.spotted(ship)) visible.add(ship)
            // Wave-nine reinforcements have no seat. Respect the processor's entry course,
            // then guard their station once the engine restores the default controller.
            if (job != null && ship.team === Team.sharded && !ship.isPlayer &&
                (ship.flag == 701.0 || ship.flag == 0.0) && ship.controller().javaClass == GroundAI::class.java)
                guard(ship)
            if (ship.team !== Team.crux || ship.isPlayer || ship in pilots) continue
            if (job != null) install(ship, Captain(ship, job, false))
            else if (ship.type.name == "dp-frontier-saiun") {
                val original = ship.controller() as? MissileAI ?: continue
                install(ship, Strike(original))
            }
        }
        // Scan once per fleet, not once per hull. Never retain pooled projectiles between scans.
        if (now >= nextWatch) {
            nextWatch = now + 6
            for (b in Groups.bullet) {
                if (b.type.underwater || b.type is ArtilleryBulletType) incoming.add(b)
            }
            if (incoming.isNotEmpty()) for (ai in pilots.values) if (ai is Captain) ai.watch()
            incoming.clear()
        }
    }

    fun release(ship: Ship) {
        val ai = pilots.remove(ship) ?: return
        if (!ship.isValid || ship.controller() !== ai) return
        if (ai is Strike) {
            ship.controller(ai.original)
            return
        }
        ship.controlWeapons(false, false)
        for (m in ship.mounts) if (m.weapon.controllable || secondary(m.weapon)) {
            m.target = null
            m.retarget = 0f
        }
        ship.resetController()
    }

    fun close() {
        for (ship in pilots.keys.toList()) release(ship)
        visible.clear()
    }

    // Crux is an AI wave team. Native fog therefore considers every target visible to it.
    // Leave the aircraft's steering, payload and expiry to MissileAI, including its carrier's aim.
    private inner class Strike(val original: MissileAI) : MissileAI() {
        init { shooter = original.shooter }
        private fun hidden(t: Teamc?) = t is Ship && role(t) != null && !vision.spotted(t)
        override fun target(x: Float, y: Float, range: Float, air: Boolean, ground: Boolean) =
            Units.closestTarget(unit.team, x, y, range,
                { it.checkTarget(air, ground) && !it.isMissile && !hidden(it) },
                { ground && !it.block.underBullets })
        override fun invalid(t: Teamc?) = hidden(t) || super.invalid(t)
        override fun checkTarget(t: Teamc?, x: Float, y: Float, range: Float) =
            hidden(t) || super.checkTarget(t, x, y, range)
    }

    // Interceptors, flak and repair beams retain their own independent targeting.
    private fun secondary(w: Weapon) = !w.controllable && w.autoTarget &&
        w.javaClass == Weapon::class.java && w.bullet.collidesGround

    private inner class Captain(val ship: Ship, val job: Role, val defend: Boolean) : GroundAI() {
        private val berth = Vec2(ship.x, ship.y)
        private val station = Vec2()
        private var retreat = false
        private var nextOrder = 0.0
        private var focus: Teamc? = null
        private var nearby: Ship? = null
        private var closestHull: Ship? = null
        private val thrust = Vec2()
        private var course = Float.NaN
        private var side = 1f
        private var gunsReady = false
        private var attackBearing = 0f
        private var torpedoShots = torpedoesFired()
        private var turnAwayUntil = 0.0
        private var turnAway = 0f
        private var dodgeUntil = 0.0
        private var dodgeHeading = 0f
        private var dodgeThrottle = 0f
        private var dodgingTorpedo = false

        private fun preferred(other: Role?) = when (job) {
            Role.FRIGATE, Role.CRUISER -> other == Role.DESTROYER || other == Role.FRIGATE
            Role.DESTROYER, Role.CARRIER -> other == Role.BATTLESHIP || other == Role.CARRIER
            Role.BATTLESHIP -> other == Role.CRUISER || other == Role.BATTLESHIP
        }

        private fun shore(): Building? {
            // Approach the harbor before bombarding it. A distant bastion behind a ridge
            // must not trigger a salvo and reveal a formation across the map.
            val radius = minOf(ship.range(), 120 * tile)
            return Units.findEnemyTile(ship.team, ship.x, ship.y, radius) { b ->
                b.block.targetable && !b.block.underBullets &&
                    !World.raycast(ship.tileX(), ship.tileY(), b.tileX(), b.tileY()) { x, y ->
                        val t = Vars.world.tile(x, y)
                        t != null && (t.block() is StaticWall || t.floor() === Blocks.stone ||
                            t.floor() === Blocks.dacite)
                    }
            }
        }

        private fun select() {
            var score = Float.MAX_VALUE
            var best: Ship? = null
            var closest = 82 * tile
            nearby = null
            closestHull = null
            var nearest = 110 * tile
            val reach = ship.range()
            for (candidate in visible) {
                if (candidate.team === ship.team || !candidate.isValid) continue
                val d = ship.dst(candidate)
                if (d < nearest) {
                    nearest = d
                    closestHull = candidate
                }
                if (d < closest && !StraitVision.blocked(ship, candidate)) {
                    closest = d
                    nearby = candidate
                }
                if (d > reach + (if (defend) job.patrol * tile else 0f)) continue
                var cost = d
                if (d > reach) cost += reach
                if (preferred(role(candidate))) cost *= .72f
                if (focus === candidate) cost *= .84f
                if (candidate.healthf() < .22f) cost *= .8f
                if (cost < score) {
                    best = candidate
                    score = cost
                }
            }
            val selected = best ?: if (!defend) shore() else null
            if (selected != null && selected !== focus) {
                side = if (Angles.within(ship.rotation, ship.angleTo(selected) + 90f, 90f)) 1f else -1f
            }
            focus = selected
            nextOrder = tick + 12 + ship.id % 5
        }

        private fun torpedoesFired(): Int {
            var shots = 0
            for (m in ship.mounts) if (m.weapon.bullet.underwater) shots += m.totalShots
            return shots
        }

        // Avoid nearby ordnance without resolving its owner or granting a contact.
        fun watch() {
            if (tick < dodgeUntil && dodgingTorpedo) return
            var priority = Float.MAX_VALUE
            var danger: Bullet? = null
            var eta = 0f
            for (b in incoming) {
                if (b.team === ship.team || !b.isAdded) continue
                val torpedo = b.type.underwater
                if (!torpedo && tick < dodgeUntil) continue
                if (!ship.within(b, (if (torpedo) 32f else 96f) * tile)) continue
                val remaining = b.lifetime - b.time
                val dx = b.x - ship.x
                val dy = b.y - ship.y
                val vx = b.vel.x - ship.vel.x
                val vy = b.vel.y - ship.vel.y
                // Crossing a shell's flight path is safe. Only the splash at expiry matters.
                val time = if (torpedo) -(dx * vx + dy * vy) / maxOf(.001f, vx * vx + vy * vy)
                    else remaining
                if (time <= 0f || time > remaining || time > 156f) continue
                val margin = ship.hitSize * .6f + tile + if (torpedo) b.hitSize * .5f else b.type.splashDamageRadius
                val x = dx + vx * time
                val y = dy + vy * time
                if (x * x + y * y > margin * margin) continue
                val rank = if (torpedo) time else time + 160f
                if (rank >= priority) continue
                if (torpedo && World.raycast(b.tileX(), b.tileY(), ship.tileX(), ship.tileY()) { tx,ty ->
                        !ship.canPass(tx,ty)
                    }) continue
                priority = rank
                danger = b
                eta = time
            }
            val shot = danger ?: return
            val torpedo = shot.type.underwater
            val x = shot.x + shot.vel.x * eta - ship.x
            val y = shot.y + shot.vel.y * eta - ship.y
            // Compare port, starboard, straight ahead and reverse under the actual rudder limit.
            // Torpedoes reward distance across, not along, their track.
            val rudder = minOf(78f, ship.type.rotateSpeed * ship.speedMultiplier * eta)
            val coast = minOf(eta, 1f / ship.type.accel.coerceAtLeast(.01f))
            var best = -1f
            for (option in 0..4) {
                val turn = when (option) {
                    0 -> 0f
                    1, 3 -> side * rudder
                    else -> -side * rudder
                }
                val throttle = if (option < 3) 1f else -.65f
                val direction = ship.rotation + turn * .5f
                if (!clear(direction, throttle)) continue
                thrust.trns(direction, throttle * ship.speed() * (eta - coast))
                val dx = thrust.x + ship.vel.x * coast - x
                val dy = thrust.y + ship.vel.y * coast - y
                val separation = if (torpedo) kotlin.math.abs(dx * shot.vel.y - dy * shot.vel.x)
                    else dx * dx + dy * dy
                if (separation <= best) continue
                best = separation
                dodgeHeading = ship.rotation + turn
                dodgeThrottle = throttle
            }
            if (best < 0f) return
            dodgingTorpedo = torpedo
            dodgeUntil = tick + (eta + 10f).coerceIn(30f, 100f)
        }

        private fun clear(heading: Float, throttle: Float, steps: Int = 8): Boolean {
            thrust.trns(heading, if (throttle < 0) -tile * .5f else tile * .5f)
            for (i in 1..steps) {
                if (!ship.canPass(World.toTile(ship.x + i * thrust.x), World.toTile(ship.y + i * thrust.y)))
                    return false
            }
            return true
        }

        // GroundAI calls pathfind and faceTarget in sequence. Collect the original flow
        // field's course here and apply just one turn for the entire frame in steer().
        override fun pathfind(pathTarget: Int, stopAtTargetTile: Boolean, avoidance: Boolean) {
            val from = ship.tileOn() ?: return
            val avoid = if (avoidance && ship.collisionLayer() == PhysicsProcess.layerGround) ship.id else 0
            val next = Vars.pathfinder.getField(ship.team, ship.type.flowfieldPathType, pathTarget)
                .getNextTile(from, avoid) ?: return
            if (next === from && stopAtTargetTile || !ship.canPass(next.x.toInt(), next.y.toInt())) return
            course = ship.angleTo(next.worldx(),next.worldy())
        }

        override fun faceTarget() = Unit

        private fun defendHarbor(enemy: Teamc?) {
            if (ship.healthf() <= .35f) retreat = true
            if (ship.healthf() >= .8f) retreat = false
            when {
                retreat -> station.set(repair)
                enemy == null -> station.set(berth)
                else -> {
                    // Hold station at effective range. Cap both pursuit and backing off.
                    station.set(enemy.x(), enemy.y()).sub(berth)
                    val travel = (station.len() - job.distance * tile).coerceIn(-10 * tile, job.patrol * tile)
                    station.nor().scl(travel).add(berth)
                }
            }
            val tolerance = if (retreat) 12 * tile else 3 * tile
            if (!ship.within(station, tolerance)) course = ship.angleTo(station)
        }

        private fun steer(heading: Float, throttle: Float) {
            ship.lookAt(heading)
            // A flow-field step can turn around a headland after just one tile.
            val steps = if (!defend && heading == course) 2 else 8
            if (throttle == 0f || !clear(ship.rotation, throttle, steps)) return
            ship.moveAt(thrust.trns(ship.rotation, ship.speed() * throttle))
        }

        private fun navigate(enemy: Teamc?) {
            val contact = closestHull?.takeIf { vision.spotted(it) }
            if (job == Role.DESTROYER) {
                val shots = torpedoesFired()
                if (shots > torpedoShots && enemy is Ship && ship.within(enemy, 105 * tile)) {
                    turnAway = ship.angleTo(enemy) + side * 150f
                    turnAwayUntil = tick + 190
                }
                torpedoShots = shots
            }
            if (tick < dodgeUntil && clear(dodgeHeading, dodgeThrottle)) {
                steer(dodgeHeading, dodgeThrottle)
                return
            }

            var heading = course
            var throttle = if (course.isNaN()) 0f else 1f
            if (!retreat) {
                // Even a slow carrier can back out while bringing its stern toward the threat.
                val withdraw = when {
                    tick < turnAwayUntil -> turnAway
                    job == Role.CARRIER && contact != null -> ship.angleTo(contact) + 180f
                    job == Role.CRUISER && contact != null -> ship.angleTo(contact) + side * 137f
                    else -> Float.NaN
                }
                if (!withdraw.isNaN()) {
                    heading = withdraw
                    throttle = if (Angles.within(ship.rotation, heading, 90f)) 1f else -.6f
                } else if (enemy != null && ship.within(enemy, ship.range()) &&
                    (enemy is Ship || course.isNaN())) {
                    // A shore target off the route must not pin a whole wave against an island.
                    when (job) {
                        Role.BATTLESHIP -> {
                            // Both bow and stern turrets bear at 60–120 degrees to the lead.
                            heading = attackBearing + side * (if (gunsReady) 76f else 34f)
                            if (throttle != 0f) {
                                if (!defend && !gunsReady && !Angles.within(heading, course, 60f)) heading = course
                                else throttle = if (Angles.within(heading, course, 90f)) .85f else -.55f
                            }
                        }
                        Role.CRUISER -> heading = attackBearing + side * (if (gunsReady) 65f else 30f)
                        Role.FRIGATE -> if (defend && throttle == 0f) heading = ship.angleTo(enemy) + side * 25f
                        else -> if (heading.isNaN()) heading = ship.angleTo(enemy)
                    }
                }
            }
            if (heading.isNaN()) return
            if (defend && !retreat && !ship.within(berth, job.patrol * tile)) {
                val home = ship.angleTo(berth)
                if (!ship.within(berth,(job.patrol + 3) * tile)) {
                    heading = home
                    throttle = 1f
                } else if (!Angles.within(ship.rotation + (if (throttle < 0f) 180f else 0f), home, 90f)) {
                    throttle = 0f
                }
            }
            if (throttle != 0f && !clear(heading, throttle) && !course.isNaN()) {
                heading = course
                throttle = 1f
            }
            if (throttle > 0 && !Angles.within(ship.rotation,heading,80f)) throttle = 0f
            steer(heading, throttle)
        }

        override fun updateUnit() {
            if (ship.controller() !== this) return
            val old = focus
            if (tick >= nextOrder || (old is Ship && !vision.spotted(old)) ||
                (old is Building && !old.isValid)) select()
            if (nearby?.let { !vision.spotted(it) } == true) nearby = null
            val enemy = focus
            course = Float.NaN
            if (defend) {
                defendHarbor(enemy)
            } else {
                // Keep native naval flow fields, stuck recovery and advance on the core.
                super.updateMovement()
                // GroundAI stops at half range (128 tiles for a battleship). Close the
                // gap if we still have no clear shot at a ship or shore installation.
                val core = ship.closestEnemyCore()
                if (enemy == null && core != null && ship.within(core, ship.type.range * .5f))
                    pathfind(Pathfinder.fieldCore, true)
            }
            target = enemy
            aim(enemy)
            navigate(enemy)
        }

        private fun aim(enemy: Teamc?) {
            ship.isShooting = false
            gunsReady = false
            attackBearing = if (enemy == null) ship.rotation else ship.angleTo(enemy)
            for (m in ship.mounts) {
                val w = m.weapon
                if (secondary(w)) {
                    // Prevent Weapon.update from bypassing the operation's contact list.
                    m.retarget = 60f
                    m.target = nearby
                }
                if (!w.controllable || w.noAttack) continue
                m.target = enemy
                m.shoot = false
                m.rotate = enemy != null
                if (enemy == null) continue
                // EmptyBulletType proxies have collidesGround=false. Aim them explicitly
                // and leave dispersion, firing arcs, reloads and shell replication intact.
                val lead = Predict.intercept(ship, enemy, w.bullet)
                m.aimX = lead.x
                m.aimY = lead.y
                if ((job == Role.BATTLESHIP || job == Role.CRUISER) && w.bullet is EmptyBulletType &&
                    w.bullet.fragBullet is ArtilleryBulletType) {
                    attackBearing = ship.angleTo(lead)
                    val turn = (if (job == Role.BATTLESHIP) 42f else 35f) /
                        (ship.type.rotateSpeed * ship.speedMultiplier).coerceAtLeast(.01f)
                    if (m.reload <= (turn + 20f) * ship.reloadMultiplier) gunsReady = true
                }
                val torpedo = job == Role.DESTROYER && w.bullet.collidesGround
                if (!ship.within(lead, w.range()) || (torpedo &&
                        (enemy !is Ship || StraitVision.blocked(ship, enemy)))) continue
                m.shoot = true
                ship.isShooting = true
                ship.aimX = lead.x
                ship.aimY = lead.y
            }
        }
    }
}
