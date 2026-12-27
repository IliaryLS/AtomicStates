package mapScript

/** One instance per match. Only the seats locked at battle start can affect the result. */
class StraitRound {
    enum class Phase { LOBBY, BATTLE, FINISHED }
    data class Seat(val side: Int, var hull: String = "momentum", var alive: Boolean = true, var away: Int = 0,
                    var disqualified: Boolean = false)
    class Zone(val y: Int) {
        var owner = -1
        var claimant = -1
        var progress = 0
        var contested = false
        fun update(mask: Int) {
            contested = mask == 3
            if (contested) return
            if (mask == 0 || owner >= 0 && mask == (1 shl owner)) {
                progress = (progress - 1).coerceAtLeast(0)
                if (progress == 0) claimant = -1
                return
            }
            val side = mask - 1 // one occupant bit, 1 or 2
            if (claimant != side) {
                claimant = side
                progress = 0
            }
            if (++progress == CAPTURE) {
                owner = side
                progress = 0
                claimant = -1
            }
        }
    }

    companion object {
        const val CAPTURE = 20
        const val GRACE = 45
        const val LIMIT = 720
        const val GOAL = 600
        const val PREP = 30
        const val CAPACITY = 12
        val hulls = listOf("wake", "flux", "momentum", "apex", "frontier")
    }

    val seats = linkedMapOf<String, Seat>()
    val zones = listOf(Zone(52), Zone(144), Zone(236))
    val score = intArrayOf(150, 150)
    var phase = Phase.LOBBY
        private set
    var prep = PREP
        private set
    var elapsed = 0
        private set
    var winner = -1
        private set
    var reason = ""
        private set

    fun enter(id: String, preferred: Int): Seat? {
        seats[id]?.let { return it }
        if (phase != Phase.LOBBY || seats.size >= 2 * CAPACITY) return null
        val blue = seats.values.count { it.side == 0 }
        val red = seats.size - blue
        val side = if (blue > red || (blue == red && preferred == 1)) 1 else 0
        return Seat(side).also { seats[id] = it }
    }

    fun choose(id: String, hull: String): Boolean {
        val seat = seats[id] ?: return false
        if (phase != Phase.LOBBY || hull !in hulls) return false
        seat.hull = hull
        return true
    }

    fun leave(id: String) {
        if (phase != Phase.LOBBY) return
        seats.remove(id)
        if (!ready()) prep = PREP
    }

    fun ready() = seats.values.any { it.side == 0 } && seats.values.any { it.side == 1 }

    /** Lock the seat before relinquishing control. Further packets or a reconnect cannot return it. */
    fun disqualify(id: String): Boolean {
        val seat = seats[id] ?: return false
        if (phase != Phase.BATTLE || !seat.alive) return false
        seat.disqualified = true
        seat.alive = false
        score[1 - seat.side] += 35
        return true
    }

    /** Called once per 60 simulation ticks. No wall-clock time elapses while paused. */
    fun prepare(): Boolean {
        if (phase != Phase.LOBBY || !ready() || --prep > 0) return false
        phase = Phase.BATTLE
        return true
    }

    // All losses in the same step are evaluated together, including mutual destruction.
    fun step(online: Set<String>, lost: Set<String>, occupants: List<Set<String>>) {
        if (phase != Phase.BATTLE) return
        elapsed++
        for ((id, seat) in seats) {
            if (!seat.alive) continue
            seat.away = if (id in online) 0 else seat.away + 1
            if (id in lost || seat.away >= GRACE) {
                seat.alive = false
                score[1 - seat.side] += 35
            }
        }
        val blue = seats.values.any { it.side == 0 && it.alive }
        val red = seats.values.any { it.side == 1 && it.alive }
        if (!blue || !red) {
            finish(if (blue) 0 else if (red) 1 else -1, "舰队全灭")
            return
        }
        for ((i, zone) in zones.withIndex()) {
            var mask = 0
            for (id in occupants[i]) {
                val seat = seats[id] ?: continue
                if (seat.alive && seat.away == 0) mask = mask or (1 shl seat.side)
            }
            zone.update(mask)
            if (elapsed % 5 == 0 && zone.owner >= 0 && (mask == 0 || mask == (1 shl zone.owner)))
                score[zone.owner] += 3
        }
        if (elapsed >= LIMIT || score.any { it >= GOAL }) {
            finish(if (score[0] == score[1]) -1 else if (score[0] > score[1]) 0 else 1,
                if (elapsed >= LIMIT) "时间到" else "积分达标")
        }
    }

    private fun finish(side: Int, cause: String) {
        phase = Phase.FINISHED
        winner = side
        reason = cause
    }
}
