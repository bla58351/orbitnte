package dev.orbit.nte

import kotlin.math.roundToInt

/** On Android, cast and pull share the same icon. The equipment row is visible
 * only before casting, and the luminous ring appears only when a fish bites. */
class FishingPilot(autoBait:Boolean=false) {
    private val refill=if(autoBait) BaitRefill() else null
    val baitStage get()=refill?.debugStage ?: "DISABLED"
    private var startSentAt:Long?=null
    private var cast=false
    private var pulled=false
    private var opened=false
    private var prepared=false
    private var readySince:Long?=null
    private var resultSince:Long?=null
    private var dismissals=0
    var hint=""
        private set

    fun reset() {
        refill?.nextRound()
        startSentAt=null
        cast=false; pulled=false; opened=false; prepared=false; hint=""
        readySince=null
        resultSince=null
        dismissals=0
    }
    private fun waitFor(message:String):Command? {
        hint=message
        return null
    }
    private fun ring(p:Pixels,hook:Hit):Boolean {
        val x=(hook.x*p.w).roundToInt()
        val y=(hook.y*p.h).roundToInt()
        if(x<26 || x>=p.w-26 || y<26 || y>=p.h-26) return false
        val counts=IntArray(4)
        for(j in -25..25) for(i in -25..25) {
            if(i*i+j*j !in 17*17..25*25) continue
            val c=p.rgb[(y+j)*p.w+x+i]
            val blue=c and 255
            if(blue>185 && blue-(c shr 16 and 255)>85 && blue-(c shr 8 and 255)>35)
                counts[(if(i<0) 1 else 0)+(if(j<0) 2 else 0)]++
        }
        return counts.count { it>=12 }>=3 && counts.sum()>=85
    }

    fun observe(f:MobileAtlas.Frame,time:Long,trained:(String)->Hit?):Command? =
        observe(f,time,{ false },trained)

    fun observe(f:MobileAtlas.Frame,time:Long,shortageNotice:()->Boolean,trained:(String)->Hit?):Command? {
        hint=""
        val since=readySince
        readySince=null
        val resultStart=resultSince
        resultSince=null
        fun button(key:String,name:String,limit:Float=.82f)=f.get(key,limit) ?: trained(name)
        fun checkStock():Command? {
            val cmd=refill!!.observe(f,time)
            hint=refill.hint
            return cmd
        }
        // Read text only around preparation and casting, never during steering or payment.
        if(refill?.watching==true && !pulled && dismissals==0 &&
            (f.get("fishSetup",.82f)!=null || f.get("fishBait",.82f)!=null ||
                f.get("baitList",.88f)!=null || (startSentAt?.let { time-it<2500 }==true)) &&
            shortageNotice()) {
            refill.onShortage()
            cast=false
            prepared=false
            startSentAt=null
            return checkStock()
        }
        if(refill?.busy==true) return checkStock()
        // A delivered touch can be swallowed by the reveal animation. Count the
        // catch only after the controls reappear, without touching the hook.
        if(f.get("fishCaught",.85f)!=null || f.get("fishAlbum",.89f)!=null) {
            val blank=button("fishDismiss","收鱼",.84f) ?: return waitFor("等待鱼获结算")
            resultSince=resultStart ?: time
            if(resultStart==null || time-resultStart<1100L) return waitFor("等待鱼获画面稳定")
            if(dismissals>=2) return Command("暂停",blank,stop="请手动关闭鱼获后继续")
            return Command("关闭鱼获",blank,settle=1100,onSent={ dismissals++ })
        }
        if(dismissals>0) {
            val box=f.get("fishBox",.80f) ?: f.get("fishBait",.82f)
            if(box!=null && f.get("fishExit",.78f)!=null && button("fishHook","抛竿")!=null)
                return Command("收鱼",box,observeOnly=true)
            return waitFor("等待鱼具栏恢复")
        }
        val steer=FishingBar.read(f.p)
        if(steer!=null) {
            val left=button("fishLeft","向左")
            val right=button("fishRight","向右")
            if(left!=null && right!=null && left.x<.35f && right.x>.65f) {
                if(steer.direction=="保持") return waitFor("黄标在绿区内，松开方向键")
                val target=if(steer.direction=="向左") left else right
                return Command(steer.direction,target,steer.duration,settle=65,onSent={ pulled=true })
            }
        }
        if(f.get("fishSetup",.82f)!=null) {
            if(refill?.ready==false && !cast && !pulled) return checkStock()
            val begin=button("fishBegin","开始钓鱼",.86f) ?: return waitFor("请检查鱼竿和鱼饵")
            if(prepared && startSentAt?.let { time-it<1500 }==true) return waitFor("等待钓鱼准备完成")
            if(prepared || cast || pulled || f.bright(begin,-50)<160)
                return Command("暂停",begin,stop=if(refill!=null)
                    "鱼饵可能在本次任务中用完，请补充后重新开始"
                    else "请检查钓鱼准备和鱼饵，未自动购买")
            return Command("开始钓鱼",begin,settle=if(refill?.watching==true) 180 else 1500,onSent={ prepared=true; startSentAt=it })
        }
        if(f.get("fishExit",.78f)!=null) {
            val ready=f.get("fishBox",.80f)!=null || f.get("fishBait",.82f)!=null
            if(ready) {
                if(refill?.ready==false && !cast && !pulled) return checkStock()
                val hook=button("fishHook","抛竿") ?: return waitFor("等待抛竿按钮")
                if(cast || pulled) {
                    // Tackle briefly reappears between the last steer and the catch
                    // animation. Never cast again while waiting for the result.
                    readySince=since ?: time
                    if(since==null || time-since<4000L) return waitFor("等待鱼获动画结束")
                    return Command("暂停",hook,stop="未确认鱼获，已停止重复抛竿")
                }
                return Command("抛竿",hook,380,settle=if(refill?.watching==true) 120 else 1200,onSent={ cast=true; startSentAt=it })
            }
            if(pulled) return waitFor("等待绿区或鱼获结算")
            val hook=button("fishHook","提竿",.78f) ?: return waitFor("等待鱼钩或控条")
            if(f.get("fishBite",.79f)!=null || ring(f.p,hook))
                return Command("提竿",hook,settle=400,onSent={ pulled=true })
            return waitFor("已抛竿，等待咬钩")
        }
        if(f.hud && !opened && !prepared && !cast && !pulled) {
            val spot=button("fishDock","钓鱼",.86f) ?: return waitFor("请走到钓点的粉色钓鱼按钮旁")
            return Command("钓鱼",spot,settle=1250,onSent={ opened=true })
        }
        return waitFor("等待钓点、钓鱼界面或结算")
    }
}
