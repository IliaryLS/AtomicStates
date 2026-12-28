import mapScript.NewportEscort
import mapScript.StraitSalvo
import mapScript.StraitVision
import mindustry.Vars
import mindustry.ai.types.MissileAI
import mindustry.ai.types.NoAI
import mindustry.content.Blocks
import mindustry.game.Team
import mindustry.gen.Groups
import mindustry.gen.Player
import mindustry.gen.Unit as Ship
import kotlin.system.exitProcess
import kotlin.check as verify

/** Compile with NewportCheck.java, the vision, salvo and escort scripts. Supply the WOWS operation .msav. */
fun main(args: Array<String>) = NewportCheck.launch(args, EscortTest())

private class EscortTest : NewportCheck() {
    override fun checkProfile(map: mindustry.maps.Map) {
        verify(Vars.state.rules.tags.get("tide-mode") == "newport-v1")
    }

    override fun prepareFleet() {
        val vision = StraitVision(emptyMap())
        val escort = NewportEscort(vision)
        val salvo = StraitSalvo(listOf("wake","flux","momentum","apex","frontier"))
        val fired = mutableSetOf<String>()
        salvo.onMainShot = {
            if (it.team === blue) fired.add(it.type.name)
            vision.fired(it, Vars.state.tick)
        }
        fun step(frames: Int) {
            repeat(frames) {
                vision.update(Vars.state.tick)
                escort.update(Vars.state.tick)
                tick(1)
                salvo.update()
            }
        }
        fun spawn(team: Team, hull: String, x: Int, y: Int): Ship {
            val u = Vars.content.unit("dp-" + hull).spawn(team, x * 8f, y * 8f)
            verify(u.floorOn().isLiquid) { "grounded at " + x + "," + y }
            return u
        }
        val enemy = spawn(red, "apex", 210, 428)
        val scout = spawn(blue, "wake", 216, 360)
        val observer = Player.create()
        observer.team(blue)
        // A Player outside Groups is an invalid controller. The engine would hand this
        // ship back to its AI after a tick, letting it fire and reveal itself.
        observer.add()
        observer.unit(scout)
        enemy.flag = 702.0
        step(45)
        verify(scout.controller() === observer && !vision.spotted(scout) && enemy.flag == 702.0)
        verify(!enemy.isShooting && enemy.mounts.none { it.target === scout })
        step(180)
        verify(enemy.tileY() < 426) { "enemy stuck " + enemy.y }
        vision.fired(scout, Vars.state.tick)
        step(25)
        verify(vision.spotted(scout) && enemy.isShooting && enemy.mounts[0].target === scout)
        verify(enemy.mounts.any { !it.weapon.controllable && it.target === scout })
        scout.set(322 * 8f, 134 * 8f)
        scout.snapInterpolation()
        step(75)
        verify(!vision.spotted(scout) && !enemy.isShooting && enemy.mounts.none { it.target === scout }) {
            "scout at ${scout.tileX()},${scout.tileY()}, seen=${vision.spotted(scout)}, " +
                "shoot=${enemy.isShooting}, targets=${enemy.mounts.map { it.target }}"
        }
        enemy.remove()
        observer.clearUnit()
        observer.remove()
        scout.remove()
        println("PASS wave pathfinding, flagship flag, hidden/revealed/lost contacts and secondary fire")
        val coast = spawn(red, "flux", 210, 428)
        val fort = Vars.world.tile(210, 384)
        fort.setBlock(Blocks.duo, blue)
        val ridge = (202..218).map { Vars.world.tile(it, 406) }.associateWith { it.floor() }
        for (cell in ridge.keys) cell.setFloor(Blocks.dacite.asFloor())
        step(24)
        verify(!coast.isShooting) { "shooting through a ridge at " + coast.mounts[2].target }
        for ((cell, floor) in ridge) cell.setFloor(floor)
        step(20)
        verify(coast.isShooting && coast.mounts[2].target === fort.build)
        coast.remove()
        fort.setAir()
        println("PASS red ships only engage a shore battery with line of sight")
        val plane = spawn(red, "frontier-saiun", 210, 428)
        val watch = spawn(blue, "wake", 210, 398)
        watch.controller(NoAI())
        plane.rotation = 270f
        step(9)
        verify(!vision.spotted(watch) && plane.mounts.none { it.target === watch })
        step(25)
        verify(vision.spotted(watch) && plane.mounts.any { it.target === watch })
        plane.remove()
        watch.remove()
        println("PASS red carrier aircraft only attacks a detected hull")
        val patrol = spawn(blue, "flux", 322, 134)
        escort.guard(patrol)
        val lure = spawn(red, "apex", 246, 264)
        val idle = Player.create()
        idle.team(red)
        idle.add()
        idle.unit(lure)
        repeat(3) {
            vision.fired(lure, Vars.state.tick)
            step(180)
        }
        val excursion = patrol.dst(322 * 8f, 134 * 8f) / 8
        verify(excursion in 37f..46f) { "Patrol left its station by " + excursion + " tiles" }
        verify(lure.controller() === idle)
        idle.clearUnit()
        idle.remove()
        lure.remove()
        patrol.remove()
        println("PASS bounded pursuit of a distant contact")
        val guard = spawn(blue, "wake", 322, 134)
        val dd = spawn(blue, "flux", 312, 116)
        val ca = spawn(blue, "momentum", 324, 96)
        val bb = spawn(blue, "apex", 346, 98)
        val cv = spawn(blue, "frontier", 356, 74)
        val fleet = listOf(guard,dd,ca,bb,cv)
        for (u in fleet) {
            u.rotation = 135f
            escort.guard(u)
        }
        step(100)
        verify(guard.within(322 * 8f, 134 * 8f, 3 * 8f))
        guard.health = guard.maxHealth * .24f
        step(440)
        verify(guard.within(344 * 8f, 92 * 8f, 26 * 8f) && guard.healthf() > .24f)
        step(1060)
        verify(guard.within(322 * 8f, 134 * 8f, 6 * 8f) && guard.healthf() >= .8f)
        println("PASS retreat to the actual processor's repair zone and resume defense")
        val light = spawn(red, "flux", 288, 152)
        val heavy = spawn(red, "apex", 288, 162)
        vision.fired(light, Vars.state.tick)
        step(22)
        verify(fleet.all { it.isShooting })
        verify(ca.mounts[0].target === light && dd.mounts[0].target === heavy && bb.mounts[0].target === heavy)
        verify(ca.aimX != light.x || ca.aimY != light.y)
        verify(dd.mounts[0].aimX != dd.mounts[2].aimX || dd.mounts[0].aimY != dd.mounts[2].aimY)
        step(138)
        verify(Groups.unit.any {
            it.team === blue && it.type.name == "dp-frontier-saiun" && (it.controller() as MissileAI).shooter === cv
        })
        verify(fired.containsAll(listOf("dp-wake","dp-flux","dp-momentum","dp-apex")))
        println("PASS five roles, target preference, independent torpedo lead, gunfire and carrier launch")
        light.remove()
        heavy.remove()
        val player = Player.create()
        player.team(blue)
        verify(dd.isValid && dd.mounts[0].reload > 0)
        val retained = dd.mounts[0].reload
        escort.release(dd)
        player.unit(dd)
        escort.guard(dd)
        escort.update(Vars.state.tick)
        verify(player.unit() === dd && dd.isPlayer && dd.mounts[0].reload == retained)
        player.clearUnit()
        dd.remove()
        println("PASS human handoff with reload retained")
        escort.close()
        vision.close()
        exitProcess(0)
    }
}
