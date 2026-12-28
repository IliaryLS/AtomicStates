package mapScript

import mindustry.Vars
import mindustry.gen.Call
import mindustry.gen.ClientSnapshotCallPacket
import mindustry.gen.Unit as Ship
import kotlin.math.abs
import kotlin.math.hypot

/** One instance per occupied hull. Game-thread only, recreated when a pilot rejoins. */
class StraitMotion(private val ship: Ship, now: Double) {
    private var frame = now
    private var sample = now
    // Keep a short history because multiple reliable position corrections can be in flight.
    private class Correction(val tick: Double, val x: Float, val y: Float)
    private val corrections = ArrayDeque<Correction>()
    private var started = false
    private var x = ship.x
    private var y = ship.y
    private var heading = degrees(ship.rotation)
    private var goalX = x
    private var goalY = y
    private var goalAngle = heading

    private fun turn(from: Float, to: Float): Float {
        val d = to - from
        return when {
            d > 180f -> d - 360f
            d < -180f -> d + 360f
            else -> d
        }
    }

    private fun degrees(angle: Float): Float {
        val reduced = angle % 360f
        return if (reduced < 0f) reduced + 360f else reduced
    }

    /** Run before NetServer.clientSnapshot. The caller checks pilot, unit ID and sequence number. */
    fun filter(packet: ClientSnapshotCallPacket, now: Double): String? {
        update(now)
        val speed = ship.speed()
        val elapsed = (now - sample).coerceAtLeast(0.0)
        val px = packet.x
        val py = packet.y
        val angle = degrees(packet.rotation)
        val valid = px.isFinite() && py.isFinite() && angle.isFinite()
        if (valid) {
            // Compare consecutive requests AND the actual hull. A correction or a backlog can
            // separate the two. This margin affects sanctions only, never the movement budget.
            val distance = hypot(px - x, py - y)
            val travel = maxOf(6f * Vars.tilesize, ship.type.speed * 1.3f * (elapsed.toFloat() + 12f) + 24f)
            val sweep = maxOf(40f, ship.type.rotateSpeed * (elapsed.toFloat() + 12f) + 12f)
            while (corrections.isNotEmpty() && now - corrections.first().tick > 150.0) corrections.removeFirst()
            val jump = distance > travel && hypot(px - goalX, py - goalY) > travel &&
                corrections.none { hypot(px - it.x, py - it.y) <= 24f }
            val spin = abs(turn(heading, angle)) > sweep && abs(turn(goalAngle, angle)) > sweep
            if (started && jump) return "瞬移"
            if (started && spin) return "舰艏瞬转"

            // The client's first snapshot after spawn/reconnect can still carry its old pose.
            // Discard it without granting repeated immunity or storing any extra time.
            if (!jump && !spin) {
                goalX = px
                goalY = py
                goalAngle = angle
            }
            sample = now
            started = true
            if (distance > maxOf(24f, speed * 24f) &&
                (corrections.isEmpty() || now - corrections.last().tick >= 30.0)) {
                val connection = ship.getPlayer()?.con
                if (connection != null && Vars.net.server()) {
                    Call.setPosition(connection, x, y)
                    corrections.addLast(Correction(now, x, y))
                }
            }
        }
        // Vanilla can use the submitted coordinates directly and extrapolate to twice the
        // last delta. Give it a stationary interpolation pair, retaining aim and trigger inputs.
        packet.x = x
        packet.y = y
        packet.rotation = heading
        val magnitude = hypot(packet.xVelocity, packet.yVelocity)
        if (!valid || !magnitude.isFinite()) {
            packet.xVelocity = 0f
            packet.yVelocity = 0f
        } else if (magnitude > speed) {
            packet.xVelocity *= speed / magnitude
            packet.yVelocity *= speed / magnitude
        }
        return null
    }

    /** Called before spotting, scoring and gun processing, including frames without a packet. */
    fun update(now: Double) {
        if (!ship.isValid) return
        // Do not bank stationary time, spend the same tick twice, or keep chasing a stale request.
        val dt = (minOf(now, sample + 12.0) - frame).coerceIn(0.0, 12.0).toFloat()
        frame = maxOf(frame, now)
        ship.set(x, y)
        val speed = ship.speed()
        if (dt > 0f) {
            val dx = goalX - x
            val dy = goalY - y
            val length = hypot(dx, dy)
            if (length > 0f) {
                val scale = minOf(1f, speed * dt / length)
                ship.move(dx * scale, dy * scale) // native naval collision and sliding along the shoreline
                x = ship.x
                y = ship.y
            }
            val limit = ship.type.rotateSpeed * ship.speedMultiplier * dt
            heading = degrees(heading + turn(heading, goalAngle).coerceIn(-limit, limit))
        }
        ship.rotation = heading
        ship.vel.limit(speed)
        ship.snapInterpolation()
    }
}
