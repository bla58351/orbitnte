package dev.orbit.nte

import kotlin.math.roundToInt

/** One stock check per fishing task, performed before the first cast. This path
 * deliberately ignores user-trained coordinates and OCR aliases: the store's
 * default item costs another currency. */
class BaitRefill {
    private enum class Stage { CHECK, LIST, SHOP, QUOTE, RECEIPT, CREDIT, RETURN, VERIFY, READY }
    private var stage=Stage.CHECK
    private var since=0L
    private var stableAt:Long?=null
    private var last:Hit?=null
    private var checkedUniversal=false
    val busy get()=stage!=Stage.CHECK && stage!=Stage.READY
    val ready get()=stage==Stage.READY
    var hint=""
        private set

    private fun stop(h:Hit,reason:String)=Command("暂停",h,stop=reason)
    private fun tap(action:String,h:Hit,next:Stage,delay:Long=850L):Command {
        return Command(action,h,settle=delay,onSent={ t ->
            stage=next; since=t; stableAt=null; last=h
        })
    }
    private fun waiting(time:Long,reason:String):Command? {
        hint=reason
        if(time-since>8000 && last!=null) return stop(last!!,"$reason，请手动检查鱼饵")
        return null
    }

    fun observe(f:MobileAtlas.Frame,time:Long):Command? {
        val previous=stableAt
        stableAt=null
        val store=f.get("gear",.89f)
        val list=f.get("baitList",.88f)
        when(stage) {
            Stage.READY -> return null
            Stage.CHECK, Stage.RETURN -> {
                val returning=stage==Stage.RETURN
                if(returning && list!=null) return inspect(f,list,true)
                val opener=when {
                    f.get("fishSetup",.82f)!=null -> f.get("prepBait",.81f)
                    f.get("fishExit",.78f)!=null -> f.get("fishBait",.82f)
                    else -> null
                } ?: return waiting(time,"等待选择鱼饵按钮")
                return tap("检查鱼饵",opener,if(returning) Stage.VERIFY else Stage.LIST)
            }
            Stage.LIST,Stage.VERIFY -> {
                if(list==null) return waiting(time,"等待鱼饵库存")
                return inspect(f,list,stage==Stage.VERIFY)
            }
            Stage.SHOP -> {
                if(store==null) return waiting(time,"等待渔具商店")
                val card=f.get("bagCard",.91f)
                val price=f.get("bagShell",.91f)
                if(card==null || price==null || !aligned(f,card,price,0,60))
                    return stop(store,"无法核对万能鱼饵和贝壳单价")
                return tap("选择贝壳价万能鱼饵",card,Stage.QUOTE)
            }
            Stage.QUOTE -> {
                if(store==null) return waiting(time,"等待商品详情")
                val buy=quote(f) ?: return stop(store,"库存、商品、数量或价格不符，未购买")
                if(previous==null || time-previous !in 1..1200) {
                    stableAt=time
                    return waiting(time,"复核 1 份万能鱼饵 · 5 蓝色贝壳")
                }
                if(time-previous<220) {
                    stableAt=previous
                    return null
                }
                // A cancellation or pause can race a completed debit. Consume this
                // round's only purchase attempt before sending, never on preview.
                return Command("补万能鱼饵 ×1 · 5 蓝色贝壳",buy,settle=1400,beforeSend={ now ->
                    stage=Stage.RECEIPT; since=now; last=buy
                },onSent={})
            }
            Stage.RECEIPT -> {
                val dismiss=f.get("gearDismiss",.88f)
                if(dismiss!=null && f.get("gearReceipt",.88f)!=null)
                    return tap("关闭鱼饵回执",dismiss,Stage.CREDIT)
                return waiting(time,"未确认购买回执，不再扣费")
            }
            Stage.CREDIT -> {
                if(store==null) return waiting(time,"等待商店库存更新")
                val close=f.get("gearClose",.86f)
                if(close==null || f.get("bagName",.89f)==null || f.get("bagDetail",.90f)==null ||
                    f.get("oneOwned",.92f)==null) return waiting(time,"未核实万能鱼饵到账")
                return tap("已到账 · 关闭商店",close,Stage.RETURN)
            }
        }
    }

    private fun inspect(f:MobileAtlas.Frame,list:Hit,verify:Boolean):Command {
        val bag=f.get("baitBag",.86f)
        val cancel=f.get("baitCancel",.88f)
        // These two labels share the same white button. Compare their relative
        // scores as well as the absolute score, not just the button outline.
        val equipHit=f.get("baitEquip",.80f)
        val shopHit=f.get("baitToShop",.80f)
        val change=equipHit?.takeIf { it.confidence>=.93f && it.confidence>(shopHit?.confidence ?: 0f)+.025f }
        val shop=shopHit?.takeIf { it.confidence>=.93f && it.confidence>(equipHit?.confidence ?: 0f)+.025f }
        val check=f.get("baitCheck",.81f)
        if(bag==null || cancel==null) return stop(list,"鱼饵列表不完整，请检查当前鱼饵")
        val equipped=check!=null && aligned(f,bag,check,21,-22)
        val x=(bag.x*f.p.w).roundToInt()
        val y=(bag.y*f.p.h).roundToInt()+37
        var red=0
        var white=0
        for(j in -4..4) for(i in -14..14) {
            val c=f.p.rgb[(y+j)*f.p.w+x+i]
            val r=c shr 16 and 255; val g=c shr 8 and 255; val b=c and 255
            if(r>110 && r>g+65 && r>b+65) red++
            if(minOf(r,g,b)>130) white++
        }
        val zero=red>=5 && white==0 && f.near("baitEmpty",bag.x,y.toFloat()/f.p.h,3,2,.80f)!=null
        if(verify) {
            if(white<3 || red>0 || change==null || !equipped && !selected(f,bag))
                return stop(list,"请手动核对已购买的万能鱼饵")
            return tap("确认万能鱼饵",if(equipped) cancel else change,Stage.READY)
        }
        if(shop!=null && zero && selected(f,bag) && (equipped || checkedUniversal))
            return tap("万能鱼饵已用完 · 前往商店",shop,Stage.SHOP,1200)
        if(change==null || shop!=null || equipped && (white<3 || red>0))
            return stop(list,"当前鱼饵已用完或无法核对，只支持补万能鱼饵")
        checkedUniversal=equipped
        return tap("鱼饵有库存",cancel,Stage.READY)
    }

    private fun aligned(f:MobileAtlas.Frame,a:Hit,b:Hit,dx:Int,dy:Int)=
        kotlin.math.abs((b.x-a.x)*f.p.w-dx)<4 && kotlin.math.abs((b.y-a.y)*f.p.h-dy)<4

    private fun selected(f:MobileAtlas.Frame,h:Hit):Boolean {
        val x=(h.x*f.p.w).roundToInt()
        val y=(h.y*f.p.h).roundToInt()
        val half=if(y<200) 45 else 30
        return listOf(x-half,x+half).all { edge ->
            (-19..19 step 2).count { j -> (-3..3).any { i ->
                val c=f.p.rgb[(y+j)*f.p.w+edge+i]
                (c shr 16 and 255)>190 && (c shr 8 and 255)<115 && (c and 255)>70
            } }>=12
        }
    }

    private fun quote(f:MobileAtlas.Frame):Hit? {
        val card=f.get("bagCard",.91f) ?: return null
        val detail=f.get("bagDetail",.92f) ?: return null
        val count=f.get("zeroOwned",.94f) ?: return null
        if(!selected(f,card) || f.get("bagName",.90f)==null || !aligned(f,detail,count,69,22)) return null
        val qty=f.get("qtyOne",.975f) ?: return null
        val shell=f.get("shell",.94f) ?: return null
        val price=f.get("costFive",.978f) ?: return null
        val buy=f.get("buyBait",.91f) ?: return null
        if(!aligned(f,shell,qty,-78,0) || !aligned(f,shell,price,49,0) ||
            !aligned(f,shell,buy,-29,67) || f.bright(buy,-60)<170) return null
        return buy
    }
}
