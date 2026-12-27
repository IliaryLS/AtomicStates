package mapScript

import arc.Events
import arc.util.Align
import coreMindustry.lib.listen
import coreMindustry.lib.listenPacket2Server
import coreMindustry.lib.registerActionFilter
import mapScript.lib.modeIntroduce
import mindustry.Vars
import mindustry.ai.types.NoAI
import mindustry.game.EventType
import mindustry.game.Team
import mindustry.gen.Call
import mindustry.gen.ClientSnapshotCallPacket
import mindustry.gen.Groups
import mindustry.gen.Player
import mindustry.gen.Unit as Ship
import mindustry.net.Administration.ActionType

val modeLabel = "WOWS"
val fairPlay = "[scarlet]原地瞬转舰艏或瞬移属于作弊，检测到将强制脱控并转为观战，本局不可再上舰。[]"
modeIntroduce(modeLabel, "点地图选舰，准备 30 秒。主炮开火会暴露 12 秒。山脊遮挡海面视野，流云可越山侦察。\n" +
    "三汐海峡 · 每人一舰，独占 20 秒占领，每 5 秒加 3 分。先到 600 分或歼灭对方获胜。\n" +
    "纽波特行动 · AI 补满 10 艘，中途加入或战沉可接管存活的 AI 补位舰，保护基地抵御十波进攻。\n" + fairPlay)

val teams = listOf(Team.sharded, Team.crux)
val observers = Team.get(255)
val names = listOf("潮痕 · 护卫舰", "潮汐 · 驱逐舰", "潮涌 · 巡洋舰", "潮极 · 战列舰", "潮界 · 航空母舰")
val colors = listOf("[#71ceff]", "[#ff8276]")
var round = StraitRound()
var salvo: StraitSalvo? = null
var vision: StraitVision? = null
var operation: NewportWatch? = null
val motion = mutableMapOf<String, StraitMotion>()
val ships = mutableMapOf<String, Ship>()
val sessions = mutableMapOf<String, Player>()
val pending = mutableMapOf<String, Int>()
var nextMenu = 43018500
var lastSecond = -1L
var running = false
var restoreModeName: (() -> Unit)? = null

fun menuFor(p: Player) {
    val id = p.uuid()
    val seat = round.seats[id] ?: return
    if (round.phase != StraitRound.Phase.LOBBY || !running) return
    val number = ++nextMenu
    pending[id] = number
    val side = if (seat.side == 0) "[#71ceff]蓝队 · 西港" else "[#ff8276]红队 · 东港"
    Call.menu(p.con, number, "三汐海峡  $side[]",
        "每局一舰，战沉后保留己方视野。点地图可改选。\n$fairPlay\n[accent]当前  ${names[StraitRound.hulls.indexOf(seat.hull)]}[]",
        arrayOf(arrayOf(names[0],names[1]), arrayOf(names[2],names[3]), arrayOf(names[4])))
}

fun assign(p: Player, side: Team, ship: Ship?) {
    if (p.unit() !== ship && !p.dead()) p.clearUnit()
    if (p.team() !== side) p.team(side)
    if (ship != null && p.unit() !== ship) {
        p.unit(ship)
        p.set(ship.x,ship.y)
        Call.setPosition(p.con,ship.x,ship.y)
    }
}

fun join(p: Player) {
    val id = p.uuid()
    if (sessions[id] === p) return
    sessions[id] = p
    val seat = round.enter(id, teams.indexOf(p.team()))
    if (seat == null || !seat.alive) {
        assign(p, if (seat == null) observers else teams[seat.side], null)
        p.sendMessage(if (seat?.disqualified == true) "[scarlet]本局已因违规强制观战，重连不能解除。" else "[lightgray]本局观战，下一局可重新选舰。")
        return
    }
    val ship = ships[id]?.takeIf { it.isValid }
    assign(p, teams[seat.side], ship)
    if (ship != null) motion[id] = StraitMotion(ship, Vars.state.tick)
    if (round.phase == StraitRound.Phase.LOBBY) menuFor(p)
}

fun launchFleet() {
    pending.clear()
    for (side in teams.indices) {
        val roster = round.seats.filterValues { it.side == side }.keys
        for ((i,id) in roster.withIndex()) {
            val seat = round.seats.getValue(id)
            val x = if (side == 0) 40 else 343
            val y = 144f + (i - (roster.size - 1) / 2f) * 16f
            val hull = Vars.content.unit("dp-" + seat.hull)
            val ship = hull.spawn(teams[side], x * Vars.tilesize.toFloat(), y * Vars.tilesize)
            ship.rotation = if (side == 0) 0f else 180f
            ships[id] = ship
            motion[id] = StraitMotion(ship, Vars.state.tick)
            vision?.track(ship)
            sessions[id]?.let { assign(it,teams[side],ship) }
        }
    }
    Call.announce("[accent]出航！[]  南 A · 中 B · 北 C   |   占点或歼灭敌舰")
    for (p in sessions.values) p.sendMessage(fairPlay)
}

fun battle() {
    val lost = ships.filterValues { !it.isValid }.keys
    val circles = round.zones.map { zone ->
        ships.filterValues { it.within(192f * Vars.tilesize,zone.y * Vars.tilesize.toFloat(),20f * Vars.tilesize) }.keys
    }
    round.step(sessions.keys,lost,circles)
    for ((id,seat) in round.seats) {
        if (seat.alive) continue
        val ship = ships.remove(id) ?: continue
        motion.remove(id)
        if (ship.isValid) ship.kill() // disconnected for the full grace period
        sessions[id]?.let {
            assign(it,teams[seat.side],null)
            it.sendMessage("[salmon]舰船沉没。[] 本局转为观战，保留己方视野。")
        }
    }
    if (round.phase == StraitRound.Phase.FINISHED) {
        val winner = teams.getOrNull(round.winner) ?: Team.derelict
        val result = listOf("[#71ceff]蓝队获胜", "[#ff8276]红队获胜").getOrNull(round.winner) ?: "[accent]平局"
        Call.sendMessage("$result[] · ${round.reason}   ${round.score[0]}  –  ${round.score[1]}")
        Events.fire(EventType.GameOverEvent(winner)) // wayzer/maps owns the rotation
    }
}

fun hud() {
    val lobby = round.phase == StraitRound.Phase.LOBBY
    val text = if (lobby) {
        val blue = round.seats.values.count { it.side == 0 }
        val wait = if (round.ready()) "${round.prep} 秒后出航" else "等待双方加入"
        "[accent]三汐海峡[]  ${colors[0]}$blue[] / ${colors[1]}${round.seats.size-blue}[]  $wait"
    } else {
        val remaining = StraitRound.LIMIT - round.elapsed
        val clock = "${remaining / 60}:${(remaining % 60).toString().padStart(2, '0')}"
        val points = round.zones.mapIndexed { i,z ->
            val owner = colors.getOrNull(z.owner) ?: "[lightgray]"
            val status = when {
                z.contested -> "[accent]争夺"
                z.progress > 0 -> colors[z.claimant] + "${z.progress * 100 / StraitRound.CAPTURE}%"
                else -> ""
            }
            "$owner${'A' + i}[]$status[]"
        }.joinToString("    ")
        "${colors[0]}蓝 ${round.score[0]}[]    $clock    ${colors[1]}红 ${round.score[1]}[]\n$points"
    }
    for ((id,p) in sessions) {
        val seat = round.seats[id]
        val detail = when {
            seat == null -> "\n[lightgray]观战中 · 仅显示局势"
            seat.disqualified -> "\n[scarlet]违规脱控 · 本局强制观战[]"
            !seat.alive -> "\n[lightgray]观战中 · 己方视野"
            lobby -> "\n点地图选舰  ·  " + names[StraitRound.hulls.indexOf(seat.hull)]
            else -> ships[id]?.let { vision?.indicator(it, Vars.state.tick) }.orEmpty()
        }
        Call.infoPopup(p.con,text + detail,1.25f,Align.top,100,0,0,0)
    }
}

onEnable {
    val rules = Vars.state.rules
    val newport = rules.tags.get("tide-mode") == "newport-v1" && !rules.pvp && rules.fog && rules.waves
    running = newport || (rules.tags.get("tide-mode") == "strait-v1" && rules.pvp)
    if (running) {
        round = StraitRound()
        lastSecond = -1L
        require(StraitRound.hulls.all { Vars.content.unit("dp-" + it) != null })
        // The earlier, fog-free edition of this map can still run during an upgrade.
        if (rules.fog) vision = StraitVision(sessions)
        salvo = StraitSalvo(StraitRound.hulls).also { guns ->
            guns.onMainShot = { owner -> vision?.fired(owner, Vars.state.tick) }
        }
        if (newport) {
            operation = NewportWatch(requireNotNull(vision), sessions, ships, motion, names, fairPlay, ::assign)
        } else rules.canGameOver = false
        // Server discovery sends this label separately from the PvP enum.
        val previous = rules.modeName
        val activeLabel = if (newport) "WOWS 行动" else modeLabel
        rules.modeName = activeLabel
        restoreModeName = { if (rules.modeName == activeLabel) rules.modeName = previous }
    }
}

listen<EventType.MenuOptionChooseEvent> { e ->
    operation?.let { it.choose(e.player,e.menuId,e.option); return@listen }
    val id = e.player.uuid()
    if (running && sessions[id] === e.player && pending[id] == e.menuId) {
        pending.remove(id)
        val hull = StraitRound.hulls.getOrNull(e.option)
        if (hull != null && round.choose(id,hull))
            e.player.sendMessage("[accent]已选 " + names[e.option] + "[]，开战前点地图可改选。")
    }
}

listen<EventType.TapEvent> { e ->
    operation?.let { it.menu(e.player); return@listen }
    if (running && sessions[e.player.uuid()] === e.player) menuFor(e.player)
}

listen<EventType.PlayerJoin> { e ->
    salvo?.joined(e.player)
}

listen<EventType.UnitDamageEvent> { e ->
    salvo?.hit(e.bullet)
}

listen<EventType.PlayerConnectionConfirmed> { e ->
    // A new world on the same connection resets client-side markers.
    val p = e.player
    if (p.con.hasConnected && sessions[p.uuid()] === p) operation?.mission?.refresh(p)
}

listen<EventType.PlayerLeave> { e ->
    val id = e.player.uuid()
    if (sessions[id] === e.player) {
        sessions.remove(id)
        motion.remove(id)
        pending.remove(id)
        if (operation != null) operation?.leave(id) else round.leave(id)
        ships[id]?.takeIf { it.isValid }?.let { it.controller(NoAI()) }
    }
}

// Inspect only the registered captain's own hull. The stock handler still processes aim and firing.
listenPacket2Server<ClientSnapshotCallPacket> { con, packet ->
    if (!running || con.kicked || (operation?.launched != true && round.phase != StraitRound.Phase.BATTLE))
        return@listenPacket2Server true
    val player = con.player ?: return@listenPacket2Server true
    val id = player.uuid()
    if (sessions[id] !== player || packet.snapshotID < con.lastReceivedClientSnapshot)
        return@listenPacket2Server true
    val ship = ships[id] ?: return@listenPacket2Server true
    if (!ship.isValid || player.unit() !== ship)
        return@listenPacket2Server true
    if (packet.dead || packet.unitID != ship.id) {
        // Snapshots in flight during a handoff are not movement requests for this hull.
        packet.rotation = ship.rotation
        packet.x = ship.x
        packet.y = ship.y
        return@listenPacket2Server true
    }
    val reason = motion[id]?.filter(packet, Vars.state.tick) ?: return@listenPacket2Server true
    if (operation?.disqualify(id) ?: round.disqualify(id)) {
        motion.remove(id)
        ships.remove(id)
        assign(player, ship.team, null)
        ship.kill()
        player.sendMessage("[scarlet]检测到$reason，已强制脱控并转为观战。本局不可再上舰。[]")
    }
    false
}

val locked = setOf(ActionType.control, ActionType.respawn, ActionType.command, ActionType.commandUnits,
    ActionType.commandBuilding, ActionType.placeBlock, ActionType.breakBlock, ActionType.buildSelect)
registerActionFilter {
    when {
        !running -> true
        operation != null -> it.type == ActionType.pingLocation
        else -> it.type !in locked
    }
}

listen(EventType.Trigger.update) {
    val game = Vars.state
    if (!running || !game.isPlaying || game.isPaused || game.gameOver || round.phase == StraitRound.Phase.FINISHED)
        return@listen
    for (guard in motion.values) guard.update(game.tick)
    salvo?.update()
    vision?.update(game.tick)
    operation?.let { it.update(game.tick); return@listen }
    val sec = game.tick.toLong() / 60
    if (sec == lastSecond) return@listen
    lastSecond = sec
    for (p in Groups.player) {
        join(p)
        val id = p.uuid()
        val seat = round.seats[id]
        val team = if (seat != null) teams[seat.side] else observers
        assign(p, team, ships[id]?.takeIf { it.isValid })
    }
    if (round.phase == StraitRound.Phase.LOBBY) {
        if (round.prepare()) launchFleet()
    } else battle()
    if (round.phase != StraitRound.Phase.FINISHED) hud()
}

// Run after world processors, including their last update before victory is evaluated.
listen(EventType.Trigger.afterGameUpdate) {
    salvo?.afterUpdate()
    operation?.mission?.sync()
}

onDisable {
    running = false
    restoreModeName?.invoke()
    restoreModeName = null
    salvo = null
    operation?.close()
    operation = null
    vision?.close()
    vision = null
    motion.clear()
    sessions.clear()
    pending.clear()
    ships.clear()
}
