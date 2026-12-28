package mapScript

import mapScript.StraitRound.Phase

/** No server, clock or random seed required. Each step is one simulated second. */
fun main() {
    val empty = List(3) { emptySet<String>() }
    fun match(): StraitRound {
        val r = StraitRound()
        r.enter("blue", 0)
        repeat(60) { check(!r.prepare()) }
        check(r.prep == 30)
        check(r.enter("red", 0)!!.side == 1)
        repeat(5) { check(!r.prepare()) }
        r.leave("red")
        check(!r.ready() && r.prep == 30)
        r.enter("red", 1)
        check(!r.choose("blue", "unknown") && r.choose("blue", "apex"))
        check(r.enter("blue", 1)!!.side == 0 && r.seats.size == 2)
        repeat(29) { check(!r.prepare()) }
        check(r.prepare() && r.phase == Phase.BATTLE)
        check(r.enter("late", 0) == null && !r.choose("blue","flux"))
        check(r.seats.getValue("blue").hull == "apex")
        return r
    }
    val up = setOf("blue", "red")
    val blueA = listOf(setOf("blue"), emptySet(), emptySet())
    val redA = listOf(setOf("red"), emptySet(), emptySet())
    val contested = listOf(up, emptySet(), emptySet())
    val r = match()
    repeat(10) { r.step(up, emptySet(), blueA) }
    repeat(10) { r.step(up, emptySet(), contested) }
    check(r.zones[0].progress == 10 && r.zones[0].contested && r.score[0] == 150)
    repeat(10) { r.step(up, emptySet(), blueA) }
    check(r.zones[0].owner == 0 && r.score[0] == 153)
    repeat(5) { r.step(up, emptySet(), empty) }
    repeat(5) { r.step(up, emptySet(), contested) }
    check(r.score[0] == 156)
    repeat(20) { r.step(up, emptySet(), redA) }
    check(r.zones[0].owner == 1 && r.score.contentEquals(intArrayOf(156, 153)))
    repeat(500) { r.step(up, emptySet(), List(3) { setOf("red") }) }
    check(r.winner == 1 && r.reason == "积分达标" && r.elapsed < StraitRound.LIMIT)

    val draw = match()
    repeat(720) { draw.step(up, emptySet(), empty) }
    check(draw.phase == Phase.FINISHED && draw.winner == -1 && draw.reason == "时间到")
    val timed = match()
    repeat(720) { timed.step(up, emptySet(), blueA) }
    check(timed.winner == 0 && timed.reason == "时间到")
    val gone = match()
    repeat(44) { gone.step(setOf("red"), emptySet(), blueA) }
    check(gone.zones[0].progress == 0 && gone.enter("blue", 1)!!.alive)
    gone.step(up, emptySet(), empty)
    check(gone.seats.getValue("blue").away == 0)
    repeat(45) { gone.step(setOf("red"), emptySet(), empty) }
    check(gone.phase == Phase.FINISHED && gone.winner == 1 && !gone.enter("blue",1)!!.alive)
    val both = match()
    both.step(up, up, empty)
    check(both.phase == Phase.FINISHED && both.winner == -1)
    val penalty = match()
    check(penalty.disqualify("blue") && !penalty.disqualify("blue"))
    check(penalty.enter("blue",1)!!.disqualified && !penalty.enter("blue",1)!!.alive)
    penalty.step(up, setOf("blue"), blueA)
    check(penalty.winner == 1 && penalty.score.contentEquals(intArrayOf(150,185)))
    val fleet = StraitRound()
    repeat(24) { check(fleet.enter(it.toString(), 0)!!.side == it % 2) }
    check(fleet.enter("excess",0) == null)
    repeat(30) { fleet.prepare() }
    val roster = fleet.seats.keys
    repeat(25) { fleet.step(roster, setOf("1"), List(3) { setOf("1","late") }) }
    check(fleet.score.contentEquals(intArrayOf(185,150)) && fleet.zones.none { it.owner >= 0 })
    check(!fleet.enter("1",0)!!.alive && !fleet.choose("1","wake"))
    fleet.step(roster, fleet.seats.filterValues { it.side == 0 }.keys, empty)
    check(fleet.winner == 1 && fleet.phase == Phase.FINISHED)
    println("PASS draft, synchronized start, three zones, contest, scoring, draw, elimination, reconnect, one life and roster cap")
}
