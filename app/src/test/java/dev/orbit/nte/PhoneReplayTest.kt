package dev.orbit.nte

import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeTrue

class PhoneReplayTest {
    private val atlas=MobileAtlas(File("src/main/assets/mobile.dat").inputStream())
    private fun frame(name:String):MobileAtlas.Frame {
        val raw=File("../.tools/screens/$name.gray")
        assumeTrue("Private raw QA frames are local only",raw.exists())
        val gray=raw.readBytes()
        val color=File("../.tools/screens/$name.rgb")
        if(color.exists()) {
            val data=color.readBytes()
            val p=Pixels(1200,540,IntArray(gray.size) { i ->
                ((data[3*i].toInt() and 255) shl 16) or ((data[3*i+1].toInt() and 255) shl 8) or (data[3*i+2].toInt() and 255)
            })
            return atlas.Frame(p,.85f)
        }
        return atlas.Frame(Pixels(1200,540,IntArray(gray.size){ (gray[it].toInt() and 255)*0x10101 }),.85f)
    }
    private var time=10000L
    // Composite fixtures only: the phone has 62 universal bait. Reuse the actual
    // empty counter / shop button and 0 or 1 owned badge from the grain bait run.
    private fun fixture(base:String,source:String,x:Int,y:Int,w:Int,h:Int,toX:Int=x):MobileAtlas.Frame {
        val data=frame(base).p.rgb.copyOf()
        val from=frame(source).p.rgb
        for(row in y until y+h) from.copyInto(data,row*1200+toX,row*1200+x,row*1200+x+w)
        return atlas.Frame(Pixels(1200,540,data),.85f)
    }
    private fun emptyUniversal():MobileAtlas.Frame {
        val data=fixture("baitSelect","baitZero",680,345,78,34).p.rgb
        val zero=frame("baitZero").p.rgb
        for(y in 299..311) zero.copyInto(data,y*1200+435,y*1200+501,y*1200+556)
        return atlas.Frame(Pixels(1200,540,data),.85f)
    }
    private fun stocked(n:String)=fixture("baitUniversal",n,981,160,44,22)
    private fun refill(r:Runner,f:MobileAtlas.Frame,expected:String?=null,notice:Boolean=false) {
        time+=1400
        val c=r.fishing.observe(f,time,{ notice }) { null }
        assertEquals("${r.fishing.hint} ${c?.stop}",expected,c?.action)
        if(c?.stop==null) {
            c?.beforeSend?.invoke(time)
            c?.onSent?.invoke(time)
        }
    }
    private fun enterStore():Runner {
        val r=Runner(Config(selected=listOf("fish"),autoBait=true))
        refill(r,frame("baitGame"),"检查鱼饵",notice=true)
        refill(r,emptyUniversal(),"万能鱼饵已用完 · 前往商店")
        refill(r,frame("baitBuyEntry"),"选择贝壳价万能鱼饵")
        return r
    }
    @Test fun depletedUniversalWithoutEquippedBadge() {
        val notice=frame("baitNotice")
        val none=frame("baitNone")
        assertTrue(notice.noBaitBanner())
        assertFalse(none.noBaitBanner())
        val r=Runner(Config(selected=listOf("fish"),autoBait=true))
        refill(r,notice,"检查鱼饵")
        refill(r,none,"库存为零，等待缺饵提示")
        refill(r,notice,"抛竿")
        refill(r,notice,"检查鱼饵",notice=notice.noBaitBanner())
        refill(r,none,"万能鱼饵已用完 · 前往商店")
    }
    @Test fun stockCheckedOncePerTask() {
        val r=Runner(Config(selected=listOf("fish"),fishRounds=3,autoBait=true))
        refill(r,frame("baitPrep"),"检查鱼饵")
        refill(r,frame("baitPrepSelect"),"鱼饵有库存")
        refill(r,frame("baitReturn"),"开始钓鱼")
        refill(r,frame("baitGame"),"抛竿")
        r.accepted("收鱼",time)
        assertEquals(2,r.round)
        for(round in 2..3) {
            assertEquals(round,r.round)
            refill(r,frame("baitGame"),"抛竿")
            r.accepted("收鱼",time)
        }
    }
    @Test fun otherBaitRunsDryAtTaskStart() {
        val r=Runner(Config(selected=listOf("fish"),autoBait=true))
        refill(r,frame("baitPrep"),"检查鱼饵")
        refill(r,frame("baitZero"),"暂停")
    }
    @Test fun singleSwitchApprovesVerifiedMaxQuote() {
        val r=Runner(Config(selected=listOf("fish"),autoBait=true))
        refill(r,frame("baitNotice"),"检查鱼饵",notice=true)
        refill(r,frame("baitNone"),"万能鱼饵已用完 · 前往商店")
        refill(r,frame("baitShopNow"),"选择贝壳价万能鱼饵")
        refill(r,frame("baitSingleNow"),"拉满万能鱼饵数量")
        refill(r,frame("baitMaxNow"))
        val c=r.fishing.observe(frame("baitMaxNow"),time+350) { null }
        assertEquals("补万能鱼饵 ×99 · 495 蓝色贝壳",c?.action)
        assertNull(c?.stop)
        assertNotNull(c?.beforeSend)
        assertTrue(c!!.hit.x in .81f.. .86f && c.hit.y in .92f.. .97f)
        c.beforeSend!!.invoke(time+350)
        assertEquals("RECEIPT",r.fishing.baitStage)
        refill(r,frame("baitMaxNow"))
    }
    @Test fun realMaxRejectsNearMax() {
        val r=Runner(Config(selected=listOf("fish"),autoBait=true))
        refill(r,frame("baitNotice"),"检查鱼饵",notice=true)
        refill(r,frame("baitNone"),"万能鱼饵已用完 · 前往商店")
        refill(r,frame("baitShopNow"),"选择贝壳价万能鱼饵")
        refill(r,frame("baitSingleNow"),"拉满万能鱼饵数量")
        refill(r,frame("baitNearMax"),"暂停")
    }
    @Test fun buyMaxAndConfirmCredit() {
        val r=enterStore()
        refill(r,stocked("baitBefore"),"拉满万能鱼饵数量")
        val empty=frame("baitMaxNow")
        refill(r,empty)
        time-=900
        refill(r,empty,"补万能鱼饵 ×99 · 495 蓝色贝壳")
        refill(r,empty)
        refill(r,frame("baitOrder"))
        refill(r,frame("baitReceipt"),"关闭鱼饵回执")
        refill(r,empty)
        refill(r,frame("baitMaxAfter"),"已到账 · 关闭商店")
        refill(r,frame("baitGame"),"检查鱼饵")
        refill(r,frame("baitCounts"),"确认万能鱼饵")
        refill(r,frame("baitGame"),"抛竿")
    }
    @Test fun rejectWrongShopAndStalePurchase() {
        for(f in listOf(frame("baitGear"),frame("baitGrain"),frame("baitUniversal"),
            frame("baitDouble"),stocked("baitAfter"))) {
            refill(enterStore(),f,"暂停")
        }
        val r=enterStore()
        refill(r,stocked("baitBefore"),"拉满万能鱼饵数量")
        val empty=frame("baitMaxNow")
        refill(r,empty)
        time-=900
        refill(r,empty,"补万能鱼饵 ×99 · 495 蓝色贝壳")
        time+=9000
        refill(r,empty,"暂停")
    }
    @Test fun rejectIndividualPaymentMismatches() {
        for((source,x) in listOf("baitBefore" to 1080,"baitDouble" to 953,"baitGear" to 1031)) {
            val data=stocked("baitBefore").p.rgb
            val from=frame(source).p.rgb
            for(y in 425..456) {
                val start=y*1200+x-18
                from.copyInto(data,start,start,start+36)
            }
            refill(enterStore(),atlas.Frame(Pixels(1200,540,data),.85f),"暂停")
        }
    }
    @Test fun cancelledPurchaseCannotBeRepeated() {
        val r=enterStore()
        refill(r,stocked("baitBefore"),"拉满万能鱼饵数量")
        val empty=frame("baitMaxNow")
        refill(r,empty)
        val c=r.fishing.observe(empty,time+350) { null }!!
        c.beforeSend!!.invoke(time+350)
        // No onSent callback: simulate pressing pause during the purchase.
        refill(r,empty)
        refill(r,empty)
        time+=8500
        refill(r,empty,"暂停")
    }
    private fun fish(r:Runner,name:String):Command? {
        val f=frame(name)
        val c=r.fishing.observe(f,time) { null }
        println("$name ${c?.action} ${r.fishing.hint} ${c?.stop}")
        if(c!=null && c.stop==null) c.onSent?.invoke(time) ?: r.accepted(c.action,time)
        time+=500
        return c
    }
    private fun dismissCatch(r:Runner,result:String,ready:String) {
        assertNull(fish(r,result))
        time+=850
        assertEquals("关闭鱼获",fish(r,result)?.action)
        assertFalse(r.done)
        time+=1100
        val confirmation=fish(r,ready)!!
        assertTrue(confirmation.observeOnly)
        assertEquals("收鱼",confirmation.action)
    }
    @Test fun tunaPanelSwallowsFirstTap() {
        val r=Runner(Config(selected=listOf("fish")))
        assertNull(fish(r,"fLast7"))
        time+=1400
        assertEquals("关闭鱼获",fish(r,"fLast8")?.action)
        time+=1500
        assertEquals("关闭鱼获",fish(r,"fLast9")?.action)
        time+=1500
        assertNotNull(fish(r,"fLast10")?.stop)
        assertFalse(r.done)
        assertTrue(fish(r,"fDone0")!!.observeOnly)
        assertTrue(r.done)
    }
    @Test fun fishingAtTheMarina() {
        val r=Runner(Config(selected=listOf("fish")))
        assertEquals("钓鱼",fish(r,"fTrial1")?.action)
        assertEquals("开始钓鱼",fish(r,"fDock0")?.action)
        assertEquals("抛竿",fish(r,"fOpen2")?.action)
        for(i in 0..2) assertNull(fish(r,"fCast$i"))
        assertEquals("提竿",fish(r,"fCast3")?.action)
        assertNull(fish(r,"fCast4"))
        assertNull(fish(r,"fHook0"))
        assertEquals("黄标在绿区内，松开方向键",r.fishing.hint)
        val far=fish(r,"fHook2")!!
        assertEquals("向右",far.action)
        assertTrue(far.hold>fish(r,"fHook3")!!.hold)
        assertEquals("向左",fish(r,"fDir0")?.action)
        dismissCatch(r,"fEnd2","fAgain1")
        assertTrue(r.done)
    }
    @Test fun fishingResumeAndLimits() {
        val r=Runner(Config(selected=listOf("fish"),fishRounds=2))
        for(name in listOf("world","after","activity","collect","complete","fCast2"))
            assertNull(name,fish(r,name))
        assertEquals("提竿",fish(r,"fHold0")?.action)
        assertNull(fish(r,"fAgain1"))
        time+=4200
        assertNotNull(fish(r,"fAgain1")?.stop)
        dismissCatch(r,"fEnd1","fAgain1")
        assertEquals(2,r.round)
        assertEquals("抛竿",fish(r,"fAgain0")?.action)
        assertNull(fish(r,"fAgain1"))
        time+=4200
        assertNotNull(fish(r,"fAgain1")?.stop)
    }
    @Test fun tackleFlashesBeforeSunfishResult() {
        val r=Runner(Config(selected=listOf("fish")))
        assertEquals("钓鱼",fish(r,"fLogin0")?.action)
        assertEquals("开始钓鱼",fish(r,"fOpen0")?.action)
        assertEquals("抛竿",fish(r,"fOpen1")?.action)
        assertNull(fish(r,"fRun2"))
        assertEquals("提竿",fish(r,"fCast5")?.action)
        assertNull(fish(r,"fRun4"))
        assertNull(fish(r,"fRun5"))
        assertNull(fish(r,"fResume0"))
        assertNull(fish(r,"fRun6"))
        dismissCatch(r,"fRun7","fResume0")
        assertTrue(r.done)
    }
    @Test fun independentLiveRunFrames() {
        // Captured after building the APK. None of these frames train mobile.dat.
        val r=Runner(Config(selected=listOf("exp"),singleReward=true))
        expect(r,"rAuto4","进入 · 合订本")
        for(name in listOf("rBattle1","rLoot1")) {
            val scene=frame(name)
            assertNull(name,scene.get("win",.76f))
            assertNull(name,scene.souvenir())
        }
        val far=frame("rLook0")
        assertEquals(.585f,far.souvenir()!!.x,.008f)
        // Both snapshots were taken DURING a drag (stick visibly displaced).
        // At 2 m the marker overlaps the arm. Do not demand a new movement
        // from this frame, or accept a different object as the target.
        val near=frame("rLook1")
        near.souvenir()?.let { assertEquals(.533f,it.x,.008f) }
        for(scene in listOf(far,near)) {
            assertNotNull(scene.get("win",.76f))
            assertNull(scene.stick())
            assertNull(r.mobile.observe(scene,time+1000,{null}) { emptyMap() })
        }
        // Animated, partially transparent payment dialog must not trigger any touch.
        val cmd=see(r,"rLook2")
        assertTrue(cmd==null || cmd.stop!=null)
    }
    @Test fun brightLandingAndRedHairedCharacter() {
        val r=Runner(Config(selected=listOf("exp")))
        expect(r,"fight0","接近敌人")
        expect(r,"newfight0","接近敌人")
        assertTrue(see(r,"newstep")?.action in listOf("技能","普攻"))
        assertNotNull(frame("newatk1").attack())
        for(n in listOf("newfight1","newfight2","newout2")) assertTrue(n,frame(n).enemies())
        for(n in listOf("newnow2","world","after","boxClose")) assertFalse(n,frame(n).enemies())
    }
    @Test fun rewardTracksDistanceAndRequiresInteraction() {
        val r=Runner(Config(selected=listOf("exp"),singleReward=true))
        val far=expect(r,"after","靠近纪念品")
        val mid=expect(r,"toBox","靠近纪念品")
        val near=expect(r,"box","靠近纪念品")
        assertTrue(far.dragTo!!.x>far.hit.x)
        assertTrue(far.hold>mid.hold && mid.hold>near.hold)
        assertNotNull(see(r,"collect")?.stop)
        expect(r,"boxClose","领取纪念品")
        assertNull(see(r,"boxClose"))
        expect(r,"collect","单倍领取 40")
        assertNull(see(r,"after"))
        assertNotNull(see(r,"collect")?.stop)
    }
    @Test fun lostMarkerNeverDrivesForward() {
        for(n in listOf("newentry2","newfight1","newatk1","newout2","newnow2","fight0","fight1")) {
            val f=frame(n)
            assertNull(n,f.souvenir())
        }
        val r=Runner(Config(selected=listOf("exp")))
        // Replace the marker with a blank patch to simulate a target behind the camera.
        val pixels=frame("after").p
        for(y in 248..299) for(x in 621..680) pixels.gray[y*pixels.w+x]=100
        fun lost():Command? {
            time+=1000
            val c=r.mobile.observe(atlas.Frame(pixels,.85f),time,{null}) { emptyMap() }
            c?.onSent?.invoke(time)
            return c
        }
        repeat(5) {
            assertNull(lost())
            assertNull(lost())
            val turn=lost()!!
            assertEquals("转动视角寻找纪念品",turn.action)
            assertEquals(turn.hit.y,turn.dragTo!!.y,.001f)
        }
        assertNull(lost())
        assertNull(lost())
        assertNotNull(lost()?.stop)
        expect(r,"boxClose","领取纪念品")
    }
    private fun see(r:Runner,name:String,enemy:Boolean=false):Command? {
        time+=3000
        val base=frame(name)
        val scene=if(enemy) atlas.Frame(withBoss(base.p),.85f) else base
        val c=r.mobile.observe(scene,time,{null}) { emptyMap() }
        println("$name: ${c?.action} ${c?.hit} ${r.mobile.hint}")
        c?.onSent?.invoke(time)
        return c
    }
    private fun expect(r:Runner,name:String,a:String,enemy:Boolean=false):Command {
        val c=see(r,name,enemy)
        assertEquals(name,a,c?.action)
        return c!!
    }
    @Test fun dungeonRun() {
        val r=Runner(Config(selected=listOf("exp"),singleReward=true))
        expect(r,"world","任务手册")
        expect(r,"handbook","异象界域")
        expect(r,"domains","前往 · 角色经验")
        expect(r,"expEntry","传送")
        assertNotNull(expect(r,"teleArrival","接近入口").dragTo)
        expect(r,"portal","界域交互")
        expect(r,"challenge","进入 · 合订本")
        assertNull(see(r,"challenge2"))
        expect(r,"fight0","接近敌人")
        expect(r,"fight1","接近敌人")
        expect(r,"fight1","普攻")
        expect(r,"after","靠近纪念品")
        expect(r,"boxClose","领取纪念品")
        val take=expect(r,"collect","单倍领取 40")
        assertTrue(take.hit.x<.5f)
        assertNotNull(see(r,"collect")?.stop)
        expect(r,"complete","完成结算")
        assertTrue(r.done)
    }
    @Test fun rejectUnconfirmedPayment() {
        for(id in listOf("exp","mail","skip","combat")) {
            val r=Runner(Config(selected=listOf(id)))
            assertNotNull(see(r,"collect")?.stop)
        }
    }
    @Test fun dailyRun() {
        val r=Runner(Config(selected=listOf("activity","season")))
        expect(r,"world","任务手册")
        expect(r,"handbook","活跃度")
        expect(r,"activity","领取活跃任务")
        expect(r,"active20","领取活跃宝箱")
        expect(r,"activebox","收起奖励")
        assertNull(see(r,"claimed"))
        expect(r,"claimed","结束活跃检查")
        expect(r,"backHud","环期赏令")
        expect(r,"season","环期任务")
        expect(r,"sTasks","全部领取")
    }
    @Test fun chooseCorrectRow() {
        for((id,choice,pos) in listOf(Triple("exp","甲硬币",.64f),Triple("exp","弧盘经验",.485f),
            Triple("skill","扑克茶会",.485f),Triple("disc","泡影罐头·苹果核",.326f),Triple("curtain","钟表把戏",.326f))) {
            val r=Runner(Config(selected=listOf(id),choices=mapOf(id to choice)))
            if(id!="exp") expect(r,"domains",r.current!!.name)
            val c=expect(r,if(id=="exp") "domains" else "dom"+id.replaceFirstChar { it.uppercase() },"前往 · $choice")
            assertEquals(pos,c.hit.y,.015f)
        }
    }
    @Test fun combatCooldownAndSafety() {
        val r=Runner(Config(selected=listOf("combat"),combo=listOf("技能","终结技","切换角色","普攻")))
        assertNull(see(r,"world"))
        expect(r,"world","技能",enemy=true)
        expect(r,"basicSkill","普攻",enemy=true)
        expect(r,"exited","切换角色",enemy=true)
        expect(r,"strike","普攻",enemy=true)
        for(n in listOf("game4","challenge","activity","complete","menu","reward","after","coffee","skilluse")) {
            assertNull(n,see(r,n))
        }
    }
    @Test fun coffeeAndMailStayInTheirOwnPanels() {
        val r=Runner(Config(selected=listOf("mail","coffee")))
        expect(r,"world","菜单")
        expect(r,"menu","邮件")
        val claim=expect(r,"mail","领取全部邮件")
        assertTrue(claim.hit.x<.22f)
        expect(r,"mail","退出邮箱")
        expect(r,"mailBack","收起手机")
        expect(r,"backHud","都市大亨")
        expect(r,"cityFull","一咖舍")
        expect(r,"coffee","提取收益")
        expect(r,"coffee","结束营业检查")
        assertTrue(r.done)
    }
    @Test fun stopWalkingOnMissingTarget() {
        val r=Runner(Config(selected=listOf("exp")))
        expect(r,"expEntry","传送")
        repeat(3) { expect(r,"teleArrival","接近入口") }
        assertNotNull(see(r,"teleArrival")?.stop)
        assertNull(see(r,"login"))
    }
    @Test fun realSkillCooldownAndUltimate() {
        val r=Runner(Config(selected=listOf("combat"),combo=listOf("终结技","技能","终结技")))
        expect(r,"world","终结技",enemy=true)
        expect(r,"basicSkill","普攻",enemy=true)
        expect(r,"walk","普攻",enemy=true)
    }
    @Test fun actualScenes() {
        val expectations=mapOf(
            "world" to "guide phone city dodge jump attackA joy",
            "fight0" to "enemies exit dodge jump joy",
            "fight1" to "enemies exit dodge jump",
            "after" to "win exit dodge jump joy",
            "boxClose" to "loot win",
            "collect" to "prompt single double cost40",
            "complete" to "result leave retry",
            "portal" to "door dodge jump",
            "challenge" to "enter domainLabel",
            "handbook" to "manual activeTab domainTab close",
            "activity" to "activePage claimPink",
            "active20" to "activePage activeBox",
            "domSkill" to "manual skillPage",
            "domDisc" to "manual discPage",
            "domCurtain" to "manual curtainPage",
            "domHunt" to "manual huntList",
            "domTour" to "manual tourList",
            "domains" to "manual expPage go",
            "expEntry" to "teleport domainMap",
            "sTasks" to "seasonPage seasonAll",
            "menu" to "menuBar envelope",
            "coffee" to "cash cafePage",
            "mail" to "mailbox claimMail"
        )
        val missed=mutableListOf<String>()
        for((name,list) in expectations) {
            val f=frame(name)
            for(key in list.split(" ")) if(f.get(key,.78f)==null) missed.add("$name/$key")
            if(f.hud) println("$name attack=${f.attack()} skill=${f.glyph(-175,97,25,85)} ult=${f.glyph(-175,4,30,75,true)} team=${f.team()}")
            if(name !in listOf("world","fight0","fight1","after","boxClose","portal")) assertFalse(name,f.hud)
        }
        assertEquals(emptyList<String>(),missed)
    }
}
