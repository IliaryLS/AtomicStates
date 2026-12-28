package mapScript

import mindustry.Vars
import mindustry.ctype.ContentType
import mindustry.entities.bullet.ArtilleryBulletType
import mindustry.entities.bullet.BasicBulletType
import mindustry.entities.bullet.BulletType
import mindustry.entities.bullet.EmptyBulletType
import mindustry.gen.Bullet
import mindustry.gen.CreateBulletCallPacket
import mindustry.gen.Groups
import mindustry.gen.Player
import mindustry.gen.Unit as Ship

/** Only built for --strait. Other maps retain their stock weapon simulation. */
class StraitSalvo(hulls: List<String>) {
    var onMainShot: ((Ship) -> Unit)? = null
    private val proxies = mutableSetOf<BulletType>()
    private val flights = mutableMapOf<BulletType, BulletType>()
    private val pending = ArrayList<Bullet>()
    private val tracked = ArrayList<Bullet>()

    init {
        for (id in hulls) {
            for (weapon in Vars.content.unit("dp-" + id).weapons) {
                val proxy = weapon.bullet
                val real = proxy.fragBullet
                if (proxy !is EmptyBulletType || real == null) continue
                if (proxy.underwater) {
                    registerTube(proxy, real)
                    continue
                }
                if (real !is ArtilleryBulletType) continue
                require(!proxy.hittable && !proxy.collides && proxy.fragBullets == 0 &&
                    !proxy.fragOnDespawn && !proxy.fragOnHit && proxy.damage == 0f)
                require(!real.keepVelocity && real.velocityScaleRandMin == 1f && real.velocityScaleRandMax == 1f &&
                    real.lifeScaleRandMin == 1f && real.lifeScaleRandMax == 1f)
                require(Vars.content.getByID<BulletType>(ContentType.bullet, real.id.toInt()) === real)
                // Old maps only have the live type. New maps register the flight and
                // cosmetic impact in disabled lightning and fragment slots.
                val flight = proxy.lightningType as? ArtilleryBulletType
                if (flight != null) {
                    val effect = flight.fragBullet
                    require(proxy.lightning == 0 && flight.speed == real.speed && flight.lifetime == real.lifetime &&
                        flight.hittable && !flight.keepVelocity && !flight.collides && !flight.despawnHit &&
                        flight.splashDamageRadius <= 0f && flight.fragBullets == 0 && !flight.fragOnDespawn &&
                        flight.lightning == 0 && flight.velocityScaleRandMin == 1f && flight.velocityScaleRandMax == 1f &&
                        flight.lifeScaleRandMin == 1f && flight.lifeScaleRandMax == 1f)
                    require(effect is EmptyBulletType && effect.speed == 0f && !effect.hittable &&
                        !effect.absorbable && !effect.collides && effect.damage == 0f && effect.splashDamageRadius <= 0f)
                    for (kind in listOf(flight, effect)) {
                        require(Vars.content.getByID<BulletType>(ContentType.bullet, kind.id.toInt()) === kind)
                    }
                }
                flights[real] = flight ?: real
                proxies.add(proxy)
            }
        }
        require(proxies.count { !it.underwater } == 20) { "Expected 1 + 2 + 8 + 9 networked guns." }
        // Maps made before torpedo replication have ordinary BasicBulletType mounts.
        require(proxies.size == 20 || proxies.size == 22) { "Incomplete torpedo mounts" }
    }

    private fun registerTube(proxy: BulletType, real: BulletType) {
        val flight = proxy.lightningType
        require(proxy.collidesGround && !proxy.collides && !proxy.hittable && proxy.damage == 0f &&
            proxy.fragBullets == 0 && !proxy.fragOnHit && !proxy.fragOnDespawn && proxy.lightning == 0)
        require(real is BasicBulletType && real.underwater && real.collides && real.hittable &&
            real.speed == proxy.speed && real.lifetime == proxy.lifetime && !real.keepVelocity)
        require(flight is BasicBulletType && flight.underwater && flight.speed == real.speed &&
            flight.lifetime == real.lifetime && flight.fragBullets == 0 && flight.lightning == 0 &&
            !flight.despawnHit && !flight.keepVelocity)
        require(flight.fragBullet is EmptyBulletType && flight.lightningType is EmptyBulletType)
        for (kind in listOf(flight, flight.fragBullet, flight.lightningType)) {
            require(!kind.collides && !kind.hittable && !kind.absorbable && kind.damage == 0f &&
                kind.splashDamageRadius <= 0f && Vars.content.getByID<BulletType>(ContentType.bullet, kind.id.toInt()) === kind)
        }
        proxies.add(proxy)
        flights[real] = flight
    }

    // Broadcasts through Net.send also reach clients still loading the world.
    // Only confirmed players receive live shots, so catch-up cannot overlap them.
    private fun send(packet: CreateBulletCallPacket) {
        if (!Vars.net.server()) return
        for (player in Groups.player) {
            val con = player.con ?: continue
            if (con.hasConnected && !con.kicked && !con.hasDisconnected) con.send(packet, true)
        }
    }

    // PlayerJoin fires once after world load. Reloading the script in an active
    // battle must not replay existing rounds to captains already at the helm.
    fun joined(player: Player) {
        val con = player.con ?: return
        if (!Vars.net.server() || !con.hasConnected || con.kicked || con.hasDisconnected) return
        for (shell in Groups.bullet) {
            val flight = flights[shell.type] ?: continue
            if (!shell.isAdded || shell.absorbed || shell.time >= shell.lifetime) continue
            if (shell.type.underwater) {
                // The next regular segment already reaches this connection.
                if (shell.fdata > shell.time) con.send(segment(shell, flight), true)
                continue
            }
            con.send(CreateBulletCallPacket().apply {
                type = flight
                team = shell.team
                x = shell.x
                y = shell.y
                angle = shell.vel.angle()
                damage = shell.damage.coerceAtLeast(0f)
                velocityScl = shell.vel.len() / flight.speed
                lifetimeScl = (shell.lifetime - shell.time) / flight.lifetime
            }, true)
        }
    }

    // The stock protocol cannot retract a bullet. Refresh a short, harmless visual
    // every 12 ticks so an intercepted torpedo cannot continue down an empty lane.
    // Only our live BasicBulletTypes use fdata: next segment time, or -1 on a unit hit.
    private fun segment(b: Bullet, flight: BulletType) = CreateBulletCallPacket().apply {
        type = flight
        team = b.team
        x = b.x
        y = b.y
        angle = b.vel.angle()
        damage = 0f
        velocityScl = b.vel.len() / flight.speed
        lifetimeScl = (minOf(b.fdata, b.lifetime) - b.time) / flight.lifetime
    }

    private fun track(b: Bullet) {
        tracked.add(b)
        if (b.type.underwater && b.time >= b.fdata && b.time < b.lifetime) {
            b.fdata = b.time + 12f
            send(segment(b, flights.getValue(b.type)))
        }
    }

    fun hit(b: Bullet) {
        // Bullet.hit alone also includes running aground.
        if (b.type.underwater && b.type in flights) b.fdata = -1f
    }

    fun update() {
        // Do not modify Groups.bullet during iteration. Never forward flak or CIWS.
        pending.clear()
        tracked.clear()
        for (shot in Groups.bullet) {
            if (shot.type in proxies) pending.add(shot)
            else if (shot.type in flights) track(shot)
        }
        for (shot in pending) {
            if (!shot.type.underwater) (shot.owner as? Ship)?.let { onMainShot?.invoke(it) }
            val packet = sample(shot)
            val shell = with(packet) {
                type.create(shot.owner, team, x, y, angle, damage, velocityScl, lifetimeScl, null)
            }
            shot.remove()
            if (shell == null) continue
            track(shell)
            if (shell.type.underwater) continue
            // Server ownership applies team and status multipliers exactly once.
            packet.damage = shell.damage
            packet.type = flights.getValue(shell.type)
            send(packet)
        }
    }

    // Groups.update recycles removed entities at the start of the next tick.
    // Read the authoritative impact position before then, even for early CIWS hits.
    fun afterUpdate() {
        for (shell in tracked) {
            if (shell.isAdded || shell.absorbed) continue
            val flight = flights[shell.type] ?: continue
            if (flight === shell.type) continue
            send(CreateBulletCallPacket().apply {
                type = if (shell.type.underwater && shell.fdata >= 0f) flight.lightningType else flight.fragBullet
                team = shell.team
                x = shell.x
                y = shell.y
                angle = shell.rotation()
                damage = 0f
                velocityScl = 0f
                lifetimeScl = 1f
            })
        }
        tracked.clear()
    }

    companion object {
        @JvmStatic fun sample(shot: Bullet): CreateBulletCallPacket {
            val real = shot.type.fragBullet
            return CreateBulletCallPacket().apply {
                type = real
                team = shot.team
                x = shot.originX
                y = shot.originY
                angle = shot.vel.angle()
                damage = real.damage
                velocityScl = shot.vel.len() / real.speed
                lifetimeScl = shot.lifetime / real.lifetime
            }
        }
    }
}
