package dev.orbit.nte

import java.io.File
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class CombatWarningTest {
    private val atlas=MobileAtlas(File("src/main/assets/mobile.dat").inputStream())
    private val config=Config(selected=listOf("combat"),autoDodge=true)

    private fun frame(name:String,prefix:String="cue"):MobileAtlas.Frame {
        val file=File("../.tools/screens/$prefix$name.rgb")
        assumeTrue("Local game recordings only",file.exists())
        val data=file.readBytes()
        return atlas.Frame(Pixels(1200,540,IntArray(1200*540) { i ->
            ((data[3*i].toInt() and 255) shl 16) or ((data[3*i+1].toInt() and 255) shl 8) or
                (data[3*i+2].toInt() and 255)
        }),.85f)
    }

    @Test fun optInRequiresCombat() {
        assertFalse(Runner(Config(selected=listOf("combat"))).mobile.guarding)
        assertFalse(Runner(config.copy(selected=listOf("travel"))).mobile.guarding)
        assertFalse(Runner(config.forTask(byId.getValue("fish"))).mobile.guarding)
        assertTrue(Runner(config).mobile.guarding)
    }

    @Test fun waitResumeAndStopOnTheFirstVictoryFrame() {
        val pilot=Runner(config.copy(combo=listOf("普攻"))).mobile
        fun action(n:String)=pilot.observe(frame(n,"enemy"),1000,{ null }) { emptyMap() }?.action
        assertNull(action("01-22"))
        assertEquals("等待敌人出现",pilot.hint)
        assertEquals("普攻",action("02-70"))
        assertNull(action("01-22"))
        assertEquals("普攻",action("03-132"))
        for(n in listOf("03-152","03-153","03-180")) {
            assertFalse(n,frame(n,"enemy").enemyVisible)
            assertNull(n,action(n))
        }
    }

    @Test fun completedBossCounterBlocksAttackBeforeBannerSettles() {
        val end=frame("04-760","kill")
        val title=requireNotNull(end.get("enemies",.73f))
        assertEquals(EnemyDetector.Progress.COMPLETE,EnemyDetector.progress(end.p,
            (title.x*end.p.w).roundToInt(),(title.y*end.p.h).roundToInt()))
        assertNull(end.get("win",.77f))
        assertFalse(end.enemies())
        assertFalse(end.enemyVisible)
        val pilot=Runner(config.copy(combo=listOf("技能"))).mobile
        assertNull(pilot.observe(end,1000,{ null }) { emptyMap() })
        assertNull(pilot.react(end,1000) { null })
        assertTrue(frame("04-754","kill").enemyVisible)
        val residual=atlas.Frame(withBoss(end.p),.85f)
        assertTrue(EnemyDetector.healthBar(residual.p))
        assertFalse(residual.enemyVisible)
    }

    @Test fun cueWithHudButWithoutEnemyCannotCounter() {
        for(n in listOf("04-2","03-121")) {
            val source=frame(n)
            val a=source.p.rgb.copyOf()
            a.fill(0,0,1200*52)
            val f=atlas.Frame(Pixels(1200,540,a),.85f)
            assertTrue(n,f.hud)
            assertNotNull(n,CombatWarning.detect(f.p))
            assertFalse(n,f.enemyVisible)
            assertNull(n,Runner(config).mobile.react(f,1000) { null })
        }
    }

    @Test fun colorAndGeometryNeedHud() {
        val rgb=IntArray(1200*540)
        fun scan()=CombatWarning.detect(Pixels(1200,540,rgb))
        for(x in 0..1199) rgb[220*1200+x]=0xff1122
        assertNull(scan())
        for(y in 0..539) rgb[y*1200+570]=0xff1122
        assertEquals(Warning.RED,scan())
        assertNull(Runner(config).mobile.react(atlas.Frame(Pixels(1200,540,rgb),.85f),1000){null})
        for(y in 0..539) for(x in 0..1199) {
            val r=hypot(x-580.0,y-230.0)
            rgb[y*1200+x]=if(r<22 || r in 125.0..140.0) 0xffbd35 else 0
        }
        assertNull("Plain orange arc without a bright edge",scan())
        for(y in 0..539) for(x in 0..1199) {
            if(hypot(x-580.0,y-230.0) in 130.0..139.0) rgb[y*1200+x]=0xffefaa
        }
        assertEquals(Warning.GOLD,scan())
        rgb.fill(0xffbd35)
        assertNull(scan())
    }

    @Test fun bossCuesAndFriendlyEffects() {
        for(n in listOf("03-188","03-189","04-2","04-3","04-64"))
            assertEquals(n,Warning.RED,CombatWarning.detect(frame(n).p))
        for(n in listOf("01-44","03-121","04-81"))
            assertEquals(n,Warning.GOLD,CombatWarning.detect(frame(n).p))
        for(n in listOf("04-68","03-170","03-208","01-47","04-66","04-39","04-37","04-71"))
            assertNull(n,CombatWarning.detect(frame(n).p))
    }

    @Test fun counterInputsAreOrderedAndDebounced() {
        for((n,action) in listOf("04-2" to "红光闪避反击","03-121" to "黄圈切人打击")) {
            val pilot=Runner(config).mobile
            val f=frame(n)
            val cmd=pilot.react(f,1000) { null }
            assertEquals(n,action,cmd?.action)
            requireNotNull(cmd)
            assertTrue(cmd.hit.x>.84f && cmd.followUp!!.x in .76f..0.84f)
            if(action=="红光闪避反击") {
                assertTrue(cmd.hit.y in .84f..0.90f)
                assertTrue(f.jump!!.y in .65f..0.73f)
                assertEquals(cmd.hit, f.sprint(f.jump))
                assertTrue(cmd.followUp!!.y in .73f..0.80f)
            }
            assertTrue(cmd.followAfterMs>cmd.hold && cmd.followAfterMs<=180)
            cmd.onSent!!.invoke(1200)
            assertNull(pilot.react(f,1350) { null })
        }
    }

    @Test fun distinguishGoldRingFromRedExplosion() {
        assertNull(CombatWarning.detect(frame("03-142","dodge").p))
        assertNull(CombatWarning.detect(frame("02-37","dodge").p))
        assertEquals(Warning.RED,CombatWarning.detect(frame("02-93","dodge").p))
        for(n in listOf("01-49","01-59"))
            assertEquals(n,Warning.GOLD,CombatWarning.detect(frame(n,"dodge").p))
    }

    @Test fun estimatedRangeAndAirborneCues() {
        assertEquals(0L,Cue(Warning.RED,600,295).delayMs(1200))
        assertEquals(0L,Cue(Warning.RED,370,112).delayMs(1200))
        assertEquals(0L,Cue(Warning.RED,370,240,true).delayMs(1200))
        assertTrue(Cue(Warning.RED,464,245).delayMs(1200) in 100..175)
        assertEquals(180L,Cue(Warning.RED,260,244).delayMs(1200))
    }

    @Test fun delayedDodgeRechecksEnemyAndBlocksOnlyRegularSwitches() {
        val runner=Runner(config.copy(combo=listOf("切换角色","普攻")))
        val pilot=runner.mobile
        val red=frame("04-632","kill")
        val next=frame("04-633","kill")
        assertNull(pilot.react(red,1000) { null })
        assertTrue(pilot.waitingDodge)
        assertNull(pilot.react(next,1050) { null })
        val cmd=requireNotNull(pilot.react(next,1170) { null })
        assertEquals(170L,cmd.dodgeTiming!!.waitedMs)
        cmd.onSent!!.invoke(1330)
        assertFalse(pilot.canRotate(2000))
        assertTrue(pilot.canRotate(2380))
        val buttons=mapOf("普攻" to cmd.followUp!!,"切换角色" to cmd.hit)
        assertEquals("普攻",runner.choose(buttons,1450,true)?.action)
        assertEquals("普攻",pilot.observe(next,1550,{null}){emptyMap()}?.action)
        assertEquals("黄圈切人打击",pilot.react(frame("03-121"),1650){null}?.action)
        assertNull(pilot.react(red,3000){null})
        assertNull(pilot.react(frame("04-760","kill"),3170){null})
        assertFalse(pilot.waitingDodge)
        assertNull(pilot.react(red,4000){null})
        assertNull(pilot.react(next,4510){null})
        assertFalse(pilot.waitingDodge)
    }

    @Test fun obscuredBeamNeedsRecentMatchedButtons() {
        val pilot=Runner(config).mobile
        val flash=frame("04-749","kill")
        assertTrue(CombatWarning.locate(flash.p)!!.obscured)
        assertFalse(flash.hud)
        assertNull(pilot.react(flash,900){null})
        val clear=frame("04-746","kill")
        pilot.observe(clear,1000,{null}) { emptyMap() }
        val dodge=requireNotNull(pilot.react(flash,2090){null})
        assertTrue(dodge.dodgeTiming!!.cachedSprint)
        assertEquals(clear.dodge!!.y,dodge.hit.y,.002f)
        assertNull(pilot.react(flash,2400){null})
        pilot.observe(clear,3000,{null}) { emptyMap() }
        pilot.clearProbes()
        assertNull(pilot.react(flash,3100){null})
    }

    @Test fun brightWeaponAndRailsAreDifferent() {
        assertEquals(Warning.RED,CombatWarning.detect(frame("05-102","dodge").p))
        assertTrue(CombatWarning.locate(frame("06-443","dodge").p)!!.obscured)
        for(n in listOf("04-735","04-740"))
            assertNull(n,CombatWarning.detect(frame(n,"kill").p))
    }

    @Test fun lastSliverAndDimVictoryCounter() {
        val low=frame("06-760","dodge")
        assertTrue(low.enemyVisible)
        val end=frame("06-784","dodge")
        val title=requireNotNull(end.get("enemies",.73f))
        assertEquals(EnemyDetector.Progress.COMPLETE,EnemyDetector.progress(end.p,
            (title.x*end.p.w).roundToInt(),(title.y*end.p.h).roundToInt()))
        assertFalse(end.enemyVisible)
        assertNull(Runner(config).mobile.observe(end,1500,{null}) { emptyMap() })
    }

    @Test fun upperButtonMustNeverReceiveTheSprintGesture() {
        val f=frame("04-47","dodge")
        val pilot=Runner(config).mobile
        val cmd=pilot.react(f,1000) { if(it=="闪避") f.jump else null }!!
        assertEquals("红光闪避反击",cmd.action)
        assertEquals(.868f,cmd.hit.y,.015f)
        assertTrue(cmd.hit.y>cmd.followUp!!.y)
        val gold=frame("04-189","dodge")
        assertEquals("黄圈切人打击",pilot.react(gold,1800) { null }?.action)
    }
}
