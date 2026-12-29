package dev.orbit.nte

import java.io.*
import kotlin.math.roundToInt
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

/** Synthetic icons at the shipped atlas coordinates. Exercises the real matcher,
 * color gates and gesture callbacks without using private screenshots or ADB. */
class BaitFlowTest {
    private val positions=mutableMapOf<String,Pair<Int,Int>>()
    private fun paint(rgb:IntArray,key:String) {
        val (x,y)=positions.getValue(key)
        val random=Random(key.hashCode())
        val color=if(key=="baitEmpty") 0xff0000 else 0xffffff
        for(j in -9..8) for(i in -12..11)
            rgb[(y+j)*1200+x+i]=if(random.nextBoolean()) color else 0
    }
    private val atlas=run {
        val bytes=ByteArrayOutputStream()
        val out=DataOutputStream(bytes)
        val rgb=IntArray(1200*540)
        DataInputStream(File("src/main/assets/mobile.dat").inputStream().buffered()).use { src ->
            while(src.available()>0) {
                val key=src.readUTF()
                val cx=src.readUnsignedShort()
                val y=src.readUnsignedShort()
                src.skipBytes(196)
                if(key !in keys) continue
                val x=if(key=="baitEmpty") positions.getValue("baitBag").first else cx
                positions[key]=x to y
                paint(rgb,key)
                out.writeUTF(key)
                for(n in listOf(x,y,24,18)) out.writeShort(n)
                for(j in 0..11) for(i in 0..15) {
                    val u=x+((i+.5)*1.5-12).roundToInt()
                    val v=y+((j+.5)*1.5-9).roundToInt()
                    var sum=0
                    for(dy in -1..1) for(dx in -1..1)
                        if(rgb[(v+dy)*1200+u+dx]!=0) sum+=if(key=="baitEmpty") 76 else 255
                    out.writeByte(sum/9)
                }
                rgb.fill(0)
            }
        }
        MobileAtlas(bytes.toByteArray().inputStream())
    }
    private fun scene(names:String):MobileAtlas.Frame {
        val rgb=IntArray(1200*540)
        val icons=names.split(" ")
        for(k in icons) {
            if(k=="twoDigits") {
                for(dx in listOf(-10,0,7)) for(i in 0..3) rgb[172*1200+998+dx+i]=0xffffff
                continue
            }
            paint(rgb,k)
            val (x,y)=positions.getValue(k)
            if(k=="baitBag" || k=="bagCard") {
                val half=if(y<200) 45 else 30
                for(j in -19..19) for(i in listOf(-half,half)) rgb[(y+j)*1200+x+i]=0xff0088
            }
            if(k=="baitEquip") {
                val (bx,by)=positions.getValue("baitBag")
                for(i in -4..4) rgb[(by+37)*1200+bx+i]=0xffffff
            }
            if(k=="buyBait") for(i in -2..2) rgb[y*1200+x-60+i]=0xffffff
        }
        return atlas.Frame(Pixels(1200,540,rgb),.85f)
    }
    private var pilot=FishingPilot(true)
    private var time=10000L
    private fun step(frame:String,action:String?,elapsed:Long=1500,ack:Boolean=true,notice:String=""):Command? {
        time+=elapsed
        val c=pilot.observe(scene(frame),time,{ isBaitShortage(notice) }){null}
        assertEquals("$frame ${pilot.hint} ${c?.stop}",action,c?.action)
        if(c?.stop==null) {
            c?.beforeSend?.invoke(time)
            if(ack) c?.onSent?.invoke(time)
        }
        return c
    }
    private fun shop() {
        step(game,"检查鱼饵",notice="饵料不足")
        step(empty,"万能鱼饵已用完 · 前往商店")
        step("gear bagCard bagShell","选择贝壳价万能鱼饵")
        step(initial,"拉满万能鱼饵数量")
        step(quote,null)
    }
    @Test fun defaultIgnoresShortageAndNeverOpensShop() {
        pilot=Runner(Config(selected=listOf("fish"))).fishing
        assertEquals("DISABLED",pilot.baitStage)
        step(game,"抛竿",notice="饵料不足")
        assertEquals("DISABLED",pilot.baitStage)
    }
    @Test fun emptyToPurchaseToCast() {
        shop()
        step(quote,null,100)
        step(quote,"补万能鱼饵 ×99 · 495 蓝色贝壳",250)
        step(quote,null)
        step("gearReceipt gearDismiss","关闭鱼饵回执")
        step(quote,null)
        step("gear bagName bagDetail twoDigits gearClose","已到账 · 关闭商店")
        step(game,"检查鱼饵")
        step(stock,"确认万能鱼饵")
        step(game,"抛竿")
    }
    @Test fun noRetryAfterUnacknowledgedPurchase() {
        shop()
        step(quote,"补万能鱼饵 ×99 · 495 蓝色贝壳",350,false)
        pilot.reset()
        step(quote,null)
        assertTrue(step(quote,"暂停",9000)!!.stop!!.contains("不再扣费"))
    }
    @Test fun receiptWithoutCreditStops() {
        shop()
        step(quote,"补万能鱼饵 ×99 · 495 蓝色贝壳",350)
        step("gearReceipt gearDismiss","关闭鱼饵回执")
        assertTrue(step(quote,"暂停",9000)!!.stop!!.contains("未核实万能鱼饵到账"))
    }
    @Test fun changedQuoteStops() {
        for(key in listOf("cost495","qty99","shell","zeroOwned","bagName","bagShell","sliderEnd","maxBait")) {
            pilot=FishingPilot(true)
            shop()
            step(quote.replace(" $key",""),"暂停",350)
        }
    }
    @Test fun wrongBaitStops() {
        step(game,"检查鱼饵")
        step(empty.replace(" baitBag",""),"暂停")
    }
    @Test fun bannerCanBrieflyCoverCardWithoutAnotherTap() {
        val depleted=empty.replace(" baitCheck","")
        step(game,"检查鱼饵",notice="需要装备鱼饵才可以钓鱼")
        step(depleted.replace(" baitBag",""),null,850)
        step(depleted,"万能鱼饵已用完 · 前往商店",1200)
    }
    @Test fun waitForCounterWhenCardIsVisible() {
        step(game,"检查鱼饵",notice="需要装备鱼饵才可以钓鱼")
        step(empty.replace(" baitEmpty",""),null,900)
        step(empty,"万能鱼饵已用完 · 前往商店",900)
    }
    @Test fun obscuredCounterTimesOutWithoutBuying() {
        step(game,"检查鱼饵",notice="需要装备鱼饵才可以钓鱼")
        step(empty.replace(" baitEmpty",""),"暂停",3600)
    }
    @Test fun permanentlyObscuredCardStops() {
        step(game,"检查鱼饵",notice="需要装备鱼饵才可以钓鱼")
        val incomplete=empty.replace(" baitBag","")
        step(incomplete,null,900)
        step(incomplete,"暂停",2700)
    }
    @Test fun disabledSkipsStore() {
        pilot=FishingPilot(false)
        step(game,"抛竿")
    }
    @Test fun zeroAloneDoesNotAuthorizePurchase() {
        step(game,"检查鱼饵")
        step(empty,"库存为零，等待缺饵提示")
        step(game,"抛竿")
        step(game,null,300,notice="贝壳不足")
        step(game,"检查鱼饵",350,notice="鱼饵不足，请补充！")
        step(empty,"万能鱼饵已用完 · 前往商店")
    }
    @Test fun stockedBaitCannotBePurchasedOnNotice() {
        step(game,"检查鱼饵",notice="当前饵料数量不足")
        step(stock,"暂停")
    }
    @Test fun repeatedNoticeCannotRearmPurchase() {
        emptyToPurchaseToCast()
        step(game,null,350,notice="鱼饵不足")
    }
    @Test fun onlyExplicitShortageMatches() {
        assertTrue(isBaitShortage("需要装备鱼饵才可以钓鱼"))
        assertTrue(isBaitShortage("饵 料 不 足！"))
        assertTrue(isBaitShortage("万能鱼饵已耗尽"))
        for(text in listOf("库存不足","鱼饵有库存","鱼饵不足时自动购买","钓鱼失败","鱼饵不足以外"))
            assertFalse(isBaitShortage(text))
    }
    @Test fun laterRoundsSkipChecksUntilNotice() {
        val runner=Runner(Config(selected=listOf("fish"),fishRounds=3,autoBait=true))
        pilot=runner.fishing
        step(game,"检查鱼饵")
        step(stock,"鱼饵有库存")
        step(game,"抛竿")
        runner.accepted("收鱼",time)
        assertEquals(2,runner.round)
        step(game,"抛竿")
        emptyToPurchaseToCast()
        runner.accepted("收鱼",time)
        assertEquals(3,runner.round)
        step(game,"抛竿")
    }
    companion object {
        const val game="fishExit fishBait fishHook"
        const val empty="baitList baitBag baitCheck baitCancel baitToShop baitEmpty"
        const val stock="baitList baitBag baitCheck baitCancel baitEquip"
        const val base="gear bagCard bagShell bagName bagDetail zeroOwned shell buyBait maxBait"
        const val initial="$base qtyOne costFive"
        const val quote="$base qty99 cost495 sliderEnd"
        val keys=("$game $empty $stock $initial $quote qty98 cost490 fishCaught fishAlbum fishSetup fishBegin fishBox "+
            "gearReceipt gearDismiss gearClose bagShell oneOwned").split(" ").toSet()
    }
}
