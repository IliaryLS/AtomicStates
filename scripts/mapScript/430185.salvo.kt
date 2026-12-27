package mapScript

import mindustry.Vars
import mindustry.ctype.ContentType
import mindustry.entities.bullet.ArtilleryBulletType
import mindustry.entities.bullet.BulletType
import mindustry.entities.bullet.EmptyBulletType
import mindustry.gen.Bullet
import mindustry.gen.CreateBulletCallPacket
import mindustry.gen.Groups
import mindustry.gen.Unit as Ship

/** Only built for --strait. Other maps retain normal offline artillery. */
class StraitSalvo(hulls: List<String>) {
    var onMainShot: ((Ship) -> Unit)? = null
    private val proxies = mutableSetOf<BulletType>()
    private val pending = ArrayList<Bullet>()

    init {
        for (id in hulls) {
            for (weapon in Vars.content.unit("dp-" + id).weapons) {
                val proxy = weapon.bullet
                val real = proxy.fragBullet
                if (proxy !is EmptyBulletType || real !is ArtilleryBulletType) continue
                require(!proxy.hittable && !proxy.collides && proxy.fragBullets == 0 &&
                    !proxy.fragOnDespawn && !proxy.fragOnHit && proxy.damage == 0f)
                require(!real.keepVelocity && real.velocityScaleRandMin == 1f && real.velocityScaleRandMax == 1f &&
                    real.lifeScaleRandMin == 1f && real.lifeScaleRandMax == 1f)
                require(Vars.content.getByID<BulletType>(ContentType.bullet, real.id.toInt()) === real)
                proxies.add(proxy)
            }
        }
        require(proxies.size == 20) { "Expected 1 + 2 + 8 + 9 networked guns. Rebuild with --strait." }
    }

    fun update() {
        // Do not modify Groups.bullet during iteration. Never forward flak or CIWS.
        pending.clear()
        for (shot in Groups.bullet) if (shot.type in proxies) pending.add(shot)
        for (shot in pending) {
            (shot.owner as? Ship)?.let { onMainShot?.invoke(it) }
            val packet = release(shot)
            // Call.createBullet would create a second server round and send unreliably.
            if (Vars.net.server()) Vars.net.send(packet, true)
        }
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

        @JvmStatic fun release(shot: Bullet): CreateBulletCallPacket {
            val packet = sample(shot)
            // The proxy already includes hull velocity and the server's one dispersion roll.
            // Pass identical polar values to both simulations, preserving server attribution.
            with(packet) {
                type.create(shot.owner, team, x, y, angle, damage, velocityScl, lifetimeScl, null)
            }
            shot.remove()
            return packet
        }
    }
}
