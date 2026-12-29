package dev.orbit.nte

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class OrbitTest {
    private val hit=Hit(.7f,.8f,"文字")
    @Test fun directTasksStayOutOfSavedQueue() {
        val ids=queueIds(listOf("skip","ball","mail","exp","combat","fish","unknown"))
        assertEquals(listOf("skip","mail","combat"),ids)
        val queue=Config(selected=ids,preview=true)
        assertEquals(queue,queue.toggled("ball").toggled("exp"))
        assertEquals(listOf("skip","combat"),queue.toggled("mail").selected)
        for(p in plans.filter { it.group.direct }) {
            val runner=Runner(queue.forTask(p))
            assertEquals(p,runner.directTask)
            assertEquals(listOf(p.id),runner.config.selected)
            assertTrue(runner.config.preview)
            runner.next()
            assertTrue(runner.done)
        }
        assertEquals(ids,queue.selected)
    }
    @Test fun fishingHasIndependentRounds() {
        val queue=Config(selected=listOf("mail","combat"),rounds=2,fishRounds=3)
        val r=Runner(queue.forTask(byId.getValue("fish")))
        assertFalse(r.combat)
        assertFalse(r.config.autoBait)
        repeat(3) {
            assertEquals("自动钓鱼 ${it+1}/3",r.title)
            r.accepted("收鱼",it*1000L)
        }
        assertTrue(r.done)
        val ball=Runner(queue.forTask(byId.getValue("ball")))
        assertEquals(2,ball.roundLimit)
        repeat(2) { ball.accepted("完成本局",it*1000L) }
        assertTrue(ball.done)
    }
    private fun canvas(w:Int=1200,h:Int=540,value:Int=0xff21252b.toInt())=IntArray(w*h){value}
    private fun image(name:String):Pixels {
        // Android's compile classpath omits java.desktop, available on the local test JVM.
        val icon=Class.forName("javax.imageio.ImageIO").getMethod("read",File::class.java)
            .invoke(null,File("src/main/assets/buttons/$name.png"))
        val w=icon.javaClass.getMethod("getWidth").invoke(icon) as Int
        val h=icon.javaClass.getMethod("getHeight").invoke(icon) as Int
        val rgb=icon.javaClass.methods.first { it.name=="getRGB" && it.parameterCount==7 }
        return Pixels(w,h,rgb.invoke(icon,0,0,w,h,null,0,w) as IntArray)
    }
    @Test fun catalogAndImages() {
        assertEquals(plans.size,byId.size)
        plans.forEach { assertTrue(it.steps.isNotEmpty()) }
        icons.values.forEach { assertTrue(image(it).w>0) }
    }
    @Test fun templateInWideFrame() {
        val icon=image("teleport")
        val data=canvas()
        for(y in 0 until icon.h) icon.rgb.copyInto(data,(300+y)*1200+980,y*icon.w,(y+1)*icon.w)
        val stamp=Stamp(icon)
        val p=Pixels(1200,540,data)
        val h=stamp.find(p,area("传送"),.85f,"图标")!!
        assertEquals((980+icon.w/2f)/1200,h.x,.002f)
        assertEquals((300+icon.h/2f)/540,h.y,.002f)
        assertNull(stamp.find(p,Zone(0f,0f,.5f,.5f),.85f,"图标"))
    }
    @Test fun rejectPlainAndWeakAppearance() {
        val p=Pixels(1200,540,canvas())
        assertFalse(Stamp(p.patch(30,30,50)!!).valid)
        assertNull(Stamp(image("skip_dialog")).find(p,Zone(),.8f,""))
        assertNull(p.patch(2,2,50))
    }
    @Test fun learnedAppearanceMovesAndDisappears() {
        val p=canvas()
        for(x in 520..548) for(y in 150..180) if(x%6<3) p[y*1200+x]=-1
        val a=Pixels(1200,540,p)
        val stamp=Stamp(a.patch(534,165,54)!!)
        val shifted=canvas()
        p.copyInto(shifted,22+1200*5,0,p.size-22-1200*5)
        val h=stamp.find(Pixels(1200,540,shifted),Zone(.4f,.26f,.6f,.4f),.86f,"")!!
        assertEquals(556f/1200,h.x,.005f)
        assertNull(stamp.find(Pixels(1200,540,canvas()),Zone(),.86f,""))
    }
    @Test fun dailyAdvanceAndWatchRemain() {
        val r=Runner(Config(selected=listOf("mail","travel","coffee")))
        assertEquals("mail",r.current?.id)
        r.accepted("邮件",3)
        assertTrue("一键领取" in r.wanted(4))
        r.accepted("传送",5)
        assertEquals("mail",r.current?.id)
        r.accepted("一键领取",6)
        assertEquals("coffee",r.current?.id)
        r.accepted("领取收益",7)
        assertFalse(r.done)
        assertEquals(listOf("传送"),r.wanted(8))
    }
    @Test fun dialogConfirmExpires() {
        val r=Runner(Config(selected=listOf("skip")))
        assertFalse("确认跳过" in r.wanted(100))
        r.accepted("跳过",300)
        assertTrue("确认跳过" in r.wanted(310))
        assertFalse("确认跳过" in r.wanted(5000))
    }
    @Test fun combatNeedsAttackAndUsesCombo() {
        val r=Runner(Config(selected=listOf("combat")))
        assertNull(r.choose(mapOf("技能" to hit),10,enemyVisible=true))
        val both=mapOf("技能" to hit,"普攻" to hit)
        assertNull(r.choose(both,50))
        assertEquals("技能",r.choose(both,100,enemyVisible=true)?.action)
        r.accepted("技能",100)
        assertNull(r.choose(both,150,enemyVisible=false))
        assertEquals("普攻",r.choose(both,200,enemyVisible=true)?.action)
    }
    @Test fun mobileAttackNeedsCompanionAndGlyph() {
        val data=canvas()
        fun drawRing(cx:Int,cy:Int,r:Int) {
            for(x in cx-r-2..cx+r+2) for(y in cy-r-2..cy+r+2) {
                val d=kotlin.math.hypot((x-cx).toDouble(),(y-cy).toDouble())
                if(kotlin.math.abs(d-r)<1.7) data[y*1200+x]=-1
            }
        }
        drawRing(1040,430,40)
        assertNull(CombatHud.attack(Pixels(1200,540,data),.85f))
        drawRing(960,462,24)
        assertNull(CombatHud.attack(Pixels(1200,540,data),.85f))
        for(i in -13..13) for(j in -3..3) data[(430+i)*1200+1040+i+j]=-1
        val hit=CombatHud.attack(Pixels(1200,540,data),.85f)!!
        assertEquals(1040/1200f,hit.x,.004f)
        assertEquals(430/540f,hit.y,.004f)
    }
    @Test fun returnToMenuAndRespectFinalRound() {
        val r=Runner(Config(selected=listOf("mail","activity","ball")))
        r.accepted("一键领取",900)
        assertTrue("收起奖励" in r.wanted(1100))
        r.accepted("收起奖励",1200)
        r.accepted("关闭",1500)
        assertFalse("关闭" in r.wanted(1700))
        assertTrue("任务手册" in r.wanted(1700))
        r.accepted("领取奖励",2200)
        assertFalse("下一关" in r.wanted(2500))
        r.accepted("完成本局",2700)
        assertTrue(r.done)
    }
    @Test fun dungeonBoundedRounds() {
        val r=Runner(Config(selected=listOf("hunt"),rounds=2,choices=mapOf("hunt" to "斑蝶")))
        assertTrue("斑蝶" in r.wanted(1))
        assertFalse(r.combat)
        r.accepted("开始挑战",2)
        assertTrue(r.combat)
        val end=mapOf("再次挑战" to hit,"完成结算" to hit)
        assertEquals("再次挑战",r.choose(end,3)?.action)
        r.accepted("再次挑战",3)
        assertEquals(2,r.round)
        assertEquals("完成结算",r.choose(end,6000)?.action)
        assertNull(r.choose(mapOf("再次挑战" to hit),6000))
        r.accepted("完成结算",8)
        assertTrue(r.done)
    }
    @Test fun fishingFeedback() {
        fun steer(pointer:Int):FishingBar.Steering? {
            val data=canvas()
            for(y in 33..42) {
                for(x in 550..650) data[1200*y+x]=0xff40ce91.toInt()
                for(x in pointer..pointer+7) data[1200*y+x]=0xffffdf44.toInt()
            }
            return FishingBar.read(Pixels(1200,540,data))
        }
        assertEquals("向左",steer(690)?.direction)
        assertEquals("保持",steer(598)?.direction)
        assertEquals("向右",steer(490)?.direction)
        assertEquals(112L,steer(627)!!.duration)
        assertEquals(352L,steer(657)!!.duration)
        assertEquals(352L,steer(537)!!.duration)
        assertEquals(450L,steer(690)!!.duration)
        assertNull(FishingBar.direction(Pixels(1200,540,canvas())))
    }
    @Test fun drumEdgesAreNotContinuous() {
        val sensor=DrumSensor()
        val p=Pixels(1200,540,canvas(value=-1))
        val dark=Pixels(1200,540,canvas())
        assertTrue(sensor.read(p,200,emptyMap()).isEmpty())
        assertEquals(4,sensor.read(dark,300,emptyMap()).size)
        assertTrue(sensor.read(dark,500,emptyMap()).isEmpty())
    }
}

