package mapScript

import arc.util.Align
import arc.util.serialization.JsonWriter
import mindustry.Vars
import mindustry.game.MapObjectives.TextMarker
import mindustry.game.Team
import mindustry.gen.Call
import mindustry.gen.Groups
import mindustry.gen.Player
import mindustry.gen.Unit as Ship
import mindustry.gen.UpdateMarkerTextCallPacket
import mindustry.logic.LMarkerControl
import mindustry.ai.types.NoAI
import java.util.UUID
import kotlin.math.ceil

/** The host-only world processor changes rules and labels outside the regular wave snapshots. */
class NewportMission {
    private var lastText: String? = null
    private var timer = Vars.state.rules.waveTimer
    private var sending = Vars.state.rules.waveSending
    private var waves = Vars.state.rules.waves
    private var attack = Vars.state.rules.attackMode
    private val stations = arrayOfNulls<String>(5)

    fun refresh(p: Player) {
        Call.setRule(p.con, "mission", JsonWriter.OutputType.json.quoteValue(Vars.state.rules.mission.orEmpty()))
    }

    fun sync() {
        val rules = Vars.state.rules
        val text = rules.mission.orEmpty()
        if (text != lastText) {
            Call.setRule("mission", JsonWriter.OutputType.json.quoteValue(text))
            lastText = text
        }
        if (timer != rules.waveTimer) Call.setRule("waveTimer", rules.waveTimer.toString())
        if (sending != rules.waveSending) Call.setRule("waveSending", rules.waveSending.toString())
        if (waves != rules.waves) Call.setRule("waves", rules.waves.toString())
        if (attack != rules.attackMode) Call.setRule("attackMode", rules.attackMode.toString())
        timer = rules.waveTimer
        sending = rules.waveSending
        waves = rules.waves
        attack = rules.attackMode

        // Only the three radar and two supply labels are public. Never broadcast enemy positions.
        for (i in stations.indices) {
            val marker = Vars.state.markers.get(611 + i) as? TextMarker ?: continue
            if (stations[i] == marker.text) continue
            // Losing a station is a one-off change. The stock marker RPC is unreliable.
            Vars.net.send(UpdateMarkerTextCallPacket().also {
                it.id = 611 + i
                it.type = LMarkerControl.flushText
                it.text = marker.text
                it.fetch = false
            }, true)
            stations[i] = marker.text
        }
    }
}

/** Cooperative command roster. The world processors own the waves, repairs, objectives and result. */
class NewportWatch(
    private val vision: StraitVision,
    private val sessions: MutableMap<String, Player>,
    private val ships: MutableMap<String, Ship>,
    private val motion: MutableMap<String, StraitMotion>,
    private val names: List<String>,
    private val warning: String,
    private val assign: (Player, Team, Ship?) -> Unit
) {
    private data class Berth(val hull: String, val x: Int, val y: Int)
    private data class Offer(val menu: Int, val vessels: List<Int>)
    private val berths = listOf(
        Berth("frontier",356,74), Berth("apex",346,98), Berth("apex",336,78),
        Berth("momentum",334,118), Berth("momentum",324,96), Berth("momentum",318,72),
        Berth("flux",322,134), Berth("flux",312,116), Berth("flux",308,96), Berth("flux",306,74)
    )
    private val blue = Team.sharded
    val mission = NewportMission()
    private val escort = NewportEscort(vision)
    private val choices = linkedMapOf<String, String>()
    private val penalized = mutableSetOf<String>()
    private val away = mutableMapOf<String, Double>()
    private val offers = mutableMapOf<String, Offer>()
    private var menuId = 43018600
    private val reserve = linkedMapOf<Int, Ship>()
    private val seats = mutableMapOf<String, Int>()
    private val returning = mutableMapOf<Int, Ship>()
    private var returnDeadline = Double.NaN
    private var deadline = Double.NaN
    private var nextSecond = 0.0
    private val restored = Vars.state.rules.tags.get("newport-fleet") == "launched"
    var launched = restored
        private set

    init {
        if (!launched) {
            Vars.state.rules.waveTimer = false
            Vars.state.rules.waveSending = false
        } else {
            // The server may resume an idle save. Never spawn a second fleet or rewind its clock.
            for (u in Groups.unit.copy()) {
                if (u.team !== blue || !u.isValid || u.isPlayer) continue
                // The contact list will rebuild these eyes at the next scan.
                if (u.type.name == "dp-strait-vision") {
                    Call.unitDespawn(u)
                    continue
                }
                val seat = (u.flag - FLEET_FLAG).toInt()
                if (seat !in 0..berths.size || u.flag != FLEET_FLAG + seat) continue
                if (seat == 0) addReserve(u) else {
                    returning[seat] = u
                    u.controller(NoAI())
                }
            }
        }
    }

    // Rules travel to the clients. Keep raw player IDs out of them.
    private fun token(id: String): String {
        val salt = Vars.state.rules.tags.get("newport-roster")
        return UUID.nameUUIDFromBytes(("$salt/$id").toByteArray()).toString()
    }

    private fun registerSeat(id: String, seat: Int) {
        seats[id] = seat
        Vars.state.rules.tags.put("newport-seat-$seat", token(id))
    }

    // A captain gets a seat only after winning a claim. Saved seats include absent
    // and disqualified captains who may not yet have joined this server session.
    private fun claimSeat(id: String): Boolean {
        if (id in seats) return true
        val tags = Vars.state.rules.tags
        val free = (1..berths.size).firstOrNull { tags.get("newport-seat-$it") == null } ?: return false
        registerSeat(id, free)
        return true
    }

    private fun restoreSeat(id: String, p: Player) {
        val key = token(id)
        for (seat in 1..berths.size) {
            val saved = Vars.state.rules.tags.get("newport-seat-$seat") ?: continue
            if (saved == "!$key") {
                penalized.add(id)
                return
            }
            if (saved != key) continue
            seats[id] = seat
            // An in-place script reload can leave the player at the helm. A save load
            // instead restores the hull in the returning fleet.
            val current = p.unit()?.takeIf {
                it.isValid && it.team === blue && it.controller() === p && it.flag == FLEET_FLAG + seat
            }
            (current ?: returning.remove(seat))?.takeIf { it.isValid }?.let { ships[id] = it }
            return
        }
    }

    private fun addReserve(u: Ship) {
        reserve[u.id] = u
        escort.guard(u)
    }

    private fun board(id: String, p: Player, u: Ship) {
        ships[id] = u
        u.flag = FLEET_FLAG + seats.getValue(id)
        if (p.unit() !== u) {
            u.controlWeapons(false,false)
            u.snapInterpolation()
        }
        assign(p,blue,u)
        motion[id] = StraitMotion(u,Vars.state.tick)
    }

    private fun label(hull: String) = names[StraitRound.hulls.indexOf(hull)]
    private fun eligible(id: String) = (launched || id in choices) && id !in penalized && id !in ships

    fun menu(p: Player) {
        val id = p.uuid()
        if (sessions[id] !== p || !eligible(id)) return
        val number = ++menuId
        if (!launched) {
            offers[id] = Offer(number,emptyList())
            Call.menu(p.con,number,"保卫纽波特 · 选舰",
                "全队 10 艘，空位由 AI 补齐。战沉后可以接管尚存的 AI 补位舰。\n" +
                    warning + "\n[accent]当前  " + label(choices.getValue(id)) + "[]",
                arrayOf(arrayOf(names[0],names[1]),arrayOf(names[2],names[3]),arrayOf(names[4])))
            return
        }
        val options = reserve.values.filter { it.isValid && !it.isPlayer && it.team === blue }
        if (options.isEmpty()) {
            offers.remove(id)
            return
        }
        offers[id] = Offer(number,options.map { it.id })
        val buttons = options.map { u ->
            val health = (u.healthf() * 100).toInt().coerceIn(1,100)
            label(u.type.name.removePrefix("dp-")) + "  " + health + "%  (" + u.tileX() + "," + u.tileY() + ")"
        }
        val title = if (id in seats) "战沉接管" else "中途加入"
        Call.menu(p.con,number,"$title · 选择 AI 补位舰",
            "接管后保留舰船的当前位置、血量、装填和异常状态。关闭后点地图可重选。\n" + warning,
            buttons.chunked(2).map { it.toTypedArray() }.toTypedArray())
    }

    fun choose(p: Player, number: Int, option: Int) {
        val id = p.uuid()
        val offer = offers[id] ?: return
        if (sessions[id] !== p || number != offer.menu || !eligible(id)) return
        offers.remove(id)
        if (option < 0) return
        if (!launched) {
            choices[id] = StraitRound.hulls.getOrNull(option) ?: return
            p.sendMessage("[accent]已选 " + names[option] + "[]，出航前点地图可改选。")
            return
        }
        // Keep the menu's exact unit IDs. Another captain may have boarded an adjacent ship.
        val unitId = offer.vessels.getOrNull(option) ?: return
        val u = reserve[unitId]
        if (u == null || !u.isValid || u.isPlayer || u.team !== blue || u.id != unitId) {
            p.sendMessage("[lightgray]该舰已战沉或被接管，已刷新可选舰船。")
            menu(p)
            return
        }
        if (!claimSeat(id)) {
            p.sendMessage("[lightgray]本局席位已满，保留友军视野观战。")
            return
        }
        reserve.remove(unitId)
        escort.release(u)
        board(id,p,u)
        p.sendMessage("[accent]已接管 " + label(u.type.name.removePrefix("dp-")) + "[]")
    }

    private fun join(id: String, p: Player, now: Double) {
        sessions[id] = p
        mission.refresh(p)
        away.remove(id)
        if (!launched && choices.size < berths.size) choices.putIfAbsent(id,"momentum")
        if (restored && id !in seats && id !in penalized) restoreSeat(id,p)
        val current = ships[id]?.takeIf { it.isValid }
        if (current != null) board(id,p,current)
        else assign(p,blue,null)
        when {
            id in penalized -> p.sendMessage("[scarlet]违规强制观战，本局不能接管友舰。")
            !launched && id !in choices -> p.sendMessage("[lightgray]编队已满，准备期有空位时会自动递补。")
            !launched -> {
                if (deadline.isNaN()) deadline = now + StraitRound.PREP * 60.0
                menu(p)
            }
            current == null && reserve.isEmpty() ->
                p.sendMessage("[lightgray]已无可接管的 AI 补位舰，保留友军视野观战。")
            current == null -> menu(p)
        }
    }

    fun leave(id: String) {
        offers.remove(id)
        if (!launched) {
            if (choices.remove(id) == null) return
            if (choices.isEmpty()) deadline = Double.NaN
            sessions.entries.firstOrNull { it.key != id && it.key !in choices }?.let {
                join(it.key,it.value,Vars.state.tick)
            }
        } else if (id in ships) {
            away[id] = Vars.state.tick + StraitRound.GRACE * 60.0
        }
    }

    fun disqualify(id: String): Boolean {
        if (id !in ships || !penalized.add(id)) return false
        Vars.state.rules.tags.put("newport-seat-" + seats.getValue(id), "!" + token(id))
        offers.remove(id)
        return true
    }

    private fun launch() {
        offers.clear()
        launched = true
        val state = Vars.state
        state.rules.tags.put("newport-roster", UUID.randomUUID().toString())
        for ((i,id) in choices.keys.withIndex()) registerSeat(id,i + 1)
        val available = berths.toMutableList()
        val plan = linkedMapOf<Berth, String>()
        // Match typical roles first, then use spare berths for duplicate or off-roster picks.
        for ((id,hull) in choices) {
            val berth = available.find { it.hull == hull } ?: continue
            plan[berth] = id
            available.remove(berth)
        }
        for (id in choices.keys) if (id !in plan.values) plan[available.removeAt(available.lastIndex)] = id
        for (b in berths) {
            val id = plan[b]
            val hull = if (id == null) b.hull else choices.getValue(id)
            val ship = Vars.content.unit("dp-" + hull).spawn(blue,b.x * Vars.tilesize.toFloat(),b.y * Vars.tilesize.toFloat())
            ship.rotation = 135f
            ship.flag = FLEET_FLAG
            vision.track(ship)
            if (id == null) addReserve(ship)
            else board(id,sessions.getValue(id),ship)
        }
        state.rules.tags.put("newport-fleet","launched")
        state.wavetime = state.rules.waveSpacing
        state.rules.waveSending = false
        state.rules.waveTimer = true
        Call.announce("[accent]纽波特舰队出航[]  守住基地，抵御十波进攻！")
        for (p in sessions.values) p.sendMessage(warning)
    }

    private fun losses(now: Double) {
        if (returning.isNotEmpty()) {
            if (returnDeadline.isNaN() && !Groups.player.isEmpty)
                returnDeadline = now + StraitRound.GRACE * 60.0
            returning.values.removeAll { !it.isValid }
            if (now >= returnDeadline) {
                for (u in returning.values) u.kill()
                returning.clear()
            }
        }
        reserve.values.removeAll { !it.isValid || it.team !== blue || it.isPlayer }
        val lost = ships.filter { (id,u) -> !u.isValid || (away[id] ?: Double.POSITIVE_INFINITY) <= now }.keys
        for (id in lost) {
            val u = ships.remove(id) ?: continue
            motion.remove(id)
            away.remove(id)
            if (u.isValid) u.kill()
            val p = sessions[id] ?: continue
            assign(p,blue,null)
            p.sendMessage(if (reserve.isEmpty()) "[salmon]战舰沉没，已无补位舰，转为观战。"
                else "[salmon]战舰沉没。[] 可接管一艘存活的 AI 补位舰。")
            menu(p)
        }
    }

    fun update(now: Double) {
        if (launched) escort.update(now)
        if (now < nextSecond) return
        nextSecond = now + 60
        if (launched) losses(now)
        for (p in Groups.player) {
            val id = p.uuid()
            if (sessions[id] !== p) join(id,p,now)
            assign(p,blue,ships[id]?.takeIf { it.isValid })
        }
        if (!launched && choices.isNotEmpty() && now >= deadline) launch()
        for ((id,p) in sessions) {
            val text = when {
                id in penalized -> "[scarlet]违规脱控 · 本局强制观战[]"
                !launched && id !in choices -> "[lightgray]纽波特 · 等待空位[]"
                !launched -> "[accent]纽波特[]  " + ceil((deadline-now)/60).toInt() + " 秒后出航  " +
                    choices.size + " 名舰长 · AI 补齐 10 艘\n" + label(choices.getValue(id)) + "  点地图改选"
                id in ships -> "[accent]纽波特[]  友舰 " + (ships.size+reserve.size+returning.size) + " / 10  ·  AI " +
                    reserve.size + vision.indicator(ships.getValue(id),now)
                reserve.isNotEmpty() -> "[accent]点地图接管 AI 补位舰[]  剩余 " + reserve.size + " 艘"
                else -> "[lightgray]已无补位舰 · 观战中[]"
            }
            Call.infoPopup(p.con,text,1.25f,Align.top,100,0,0,0)
        }
    }

    fun close() {
        escort.close()
        offers.clear()
        reserve.clear()
        returning.clear()
    }

    companion object {
        // Keep this separate from the operation processor's 701 (Romeo) and 702 (enemy flagship).
        private const val FLEET_FLAG = 430185.0
    }
}
