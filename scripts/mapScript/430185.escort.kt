package mapScript

import arc.math.Angles
import arc.math.geom.Vec2
import mindustry.Vars
import mindustry.ai.Pathfinder
import mindustry.ai.types.GroundAI
import mindustry.ai.types.MissileAI
import mindustry.content.Blocks
import mindustry.core.World
import mindustry.entities.Predict
import mindustry.entities.Units
import mindustry.entities.units.AIController
import mindustry.game.Team
import mindustry.gen.Building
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
            val reach = ship.range()
            for (candidate in visible) {
                if (candidate.team === ship.team || !candidate.isValid) continue
                val d = ship.dst(candidate)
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
            focus = best ?: if (!defend) shore() else null
            nextOrder = tick + 12 + ship.id % 5
        }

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
            if (!ship.within(station, tolerance)) moveTo(station, 0f)
        }

        override fun faceTarget() {
            val enemy = focus
            if (enemy == null) {
                faceMovement()
                return
            }
            var bearing = ship.angleTo(enemy)
            if (job == Role.BATTLESHIP || job == Role.CRUISER) {
                // Choose the nearest broadside to bring the stern battery to bear.
                bearing += if (Angles.within(ship.rotation, bearing + 90f, 90f)) 90f else -90f
            }
            ship.lookAt(bearing)
        }

        override fun updateUnit() {
            if (ship.controller() !== this) return
            val old = focus
            if (tick >= nextOrder || (old is Ship && !vision.spotted(old)) ||
                (old is Building && !old.isValid)) select()
            if (nearby?.let { !vision.spotted(it) } == true) nearby = null
            val enemy = focus
            if (defend) {
                defendHarbor(enemy)
                faceTarget()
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
        }

        private fun aim(enemy: Teamc?) {
            ship.isShooting = false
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
