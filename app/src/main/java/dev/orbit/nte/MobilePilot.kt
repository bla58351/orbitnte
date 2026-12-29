package dev.orbit.nte

import kotlin.math.*

/** Phone-specific scene transitions. No screen coordinates alone authorize a gesture. */
class MobilePilot(private val r:Runner) {
    private val field=setOf("exp","skill","disc","curtain")
    private val bosses=setOf("hunt","tour")
    private val dailies=setOf("activity","season","coffee","mail")
    private val id get()=r.current?.id
    val supported get()=id in field || id in bosses || id in dailies
    private enum class Route { GUIDE, PORTAL, ENTERED, BATTLE, LOOT, PROMPT, CLAIMED }
    private var route=Route.GUIDE
    private var strides=0
    private var turns=0
    private var missed=0
    private var attacks=0
    private var combo=0
    private var clears=0
    private var previous=""
    private var repeats=0
    private var lastTime=-5000L
    private var cleanup=false
    private var received=false
    private var aim=""
    private val cooldown=mutableMapOf<String,Long>()
    val guarding get()=r.config.autoDodge && "combat" in r.config.selected && r.current==null && r.combat
    private val rotate="切换角色" in r.config.combo || r.config.autoDodge
    private var party=PartyRotation()
    private var reactAfter=0L
    private var redAfter=0L
    private var rotateAfter=0L
    private data class Sprint(val hit:Hit,val anchor:Hit,val width:Int,val time:Long)
    private data class Pending(val cue:Cue,val start:Long,val delay:Long)
    private var recentSprint:Sprint?=null
    private var pending:Pending?=null
    internal val waitingDodge get()=pending!=null
    internal fun canRotate(time:Long)=time>=rotateAfter
    internal fun clearProbes() {
        recentSprint=null
        pending=null
    }
    private var clock=0L
    private lateinit var f:MobileAtlas.Frame
    // A decision is cleared at the start of each observation.
    var handled=false
        private set
    var hint=""
        private set

    fun reset() {
        route=Route.GUIDE
        strides=0; turns=0; missed=0; attacks=0; combo=0; clears=0; repeats=0; previous=""
        received=false; cleanup=false; aim=""
        cooldown.clear()
        party=PartyRotation()
        reactAfter=0L
        redAfter=0L
        rotateAfter=0L
        clearProbes()
    }
    private fun pause(reason:String,hit:Hit)=Command("暂停",hit,stop=reason)
    private fun waitFor(text:String):Command? {
        handled=true
        hint=text
        return null
    }
    private fun tap(a:String,h:Hit,delay:Long=870,after:(Long)->Unit={}):Command? {
        handled=true
        if(previous==a && clock-lastTime<delay+250) return waitFor("等待 $a 生效")
        if(previous==a && repeats>=3) return pause("$a 后画面未变化，请检查",h)
        return Command(a,h,settle=delay,onSent={ t ->
            repeats=if(previous==a) repeats+1 else 1
            previous=a
            lastTime=t
            after(t)
        })
    }
    private fun advance(a:String,h:Hit):Command? = tap(a,h,1200) {
        r.next()
        cleanup=true
    }
    fun observe(frame:MobileAtlas.Frame,time:Long,trained:(String)->Hit?,
                read:(List<String>)->Map<String,Hit>):Command? {
        f=frame; clock=time; hint=""; handled=false
        val which=id
        if(f.get("prompt",.82f)!=null || f.get("double",.85f)!=null) {
            // Never fall through to the generic "领取" or "确认" text handlers here.
            val button=f.get("single",.90f) ?: return waitFor("请核对领取金额")
            if(which !in field || route!=Route.PROMPT || !r.config.singleReward || f.get("cost40",.92f)==null ||
                f.get("prompt",.88f)==null || f.get("double",.86f)==null)
                return pause("请手动确认体力消耗，结算后继续",button)
            return tap("单倍领取 40",button,2100) { route=Route.CLAIMED }
        }
        if(f.get("result",.86f)!=null && f.get("retry",.86f)!=null) {
            if(which !in field && which !in bosses) return waitFor("副本已完成")
            if(r.round<r.roundLimit && route!=Route.GUIDE)
                return tap("再次挑战",f.get("retry")!!,2800) { t ->
                    r.accepted("再次挑战",t)
                    route=Route.ENTERED; strides=0; attacks=0; combo=0; cooldown.clear()
                    party=PartyRotation()
                }
            val exit=f.get("leave",.88f) ?: return waitFor("等待退出按钮")
            return advance("完成结算",exit)
        }
        if("login" in r.config.selected) {
            f.get("login")?.let { return tap("进入游戏",it,4500) }
            f.get("dailyLogin")?.let { return tap("领取今日奖励",it,1700) }
        }
        f.get("dismiss")?.let {
            if(which in dailies || cleanup || "login" in r.config.selected) return tap("收起奖励",it)
            return waitFor("奖励弹窗已遮挡操作")
        }
        if(f.get("dailyLogin")!=null) return waitFor("等待领取今日奖励")
        if(cleanup && !f.hud) {
            (f.get("close") ?: f.get("lightClose"))?.let { return tap("关闭",it,1200) }
            if(f.get("cityHome")!=null) f.near("close",.867f,.06f,limit=.76f)?.let { return tap("返回手机",it,1500) }
            if(f.get("menuBar")!=null) {
                val envelope=f.get("envelope") ?: return waitFor("等待游戏手机菜单")
                return tap("收起手机",envelope.copy(x=envelope.x*.5f,y=.55f),1500) { cleanup=false }
            }
        }
        if(f.hud) cleanup=false
        if(which in dailies) return daily(which!!,trained)
        if(which in field || which in bosses) return dungeon(which!!,trained,read)
        if("travel" in r.config.selected) f.get("teleport",.90f)?.let { return tap("传送",it,2800) }
        if(r.combat && f.hud) {
            if(f.get("win",.77f)!=null) return waitFor("战斗已结束")
            if(!f.enemyVisible && r.config.selected.any { it!="combat" }) {
                // Let other watches (e.g. pickup) use the normal recognition path.
                hint="等待敌人出现"
                return null
            }
            return attack(trained)
        }
        return null
    }

    private fun daily(task:String,trained:(String)->Hit?):Command? {
        when(task) {
            "activity" -> {
                if(f.get("activePage")!=null && f.get("manual")!=null) {
                    // Match only the boxed pink action; a white 'go' on a nearby card is not a claim.
                    for(col in 0..3) {
                        val h=f.near("claimPink",(.270f+col*.144f),.793f,28,10,.84f) ?: continue
                        if(f.selected(h)) return tap("领取活跃任务",h)
                    }
                    for(k in 4 downTo 0) {
                        val h=f.near("activeBox",.372f+k*.111f,.197f,18,9,.84f) ?: continue
                        if(f.bright(h)>155) return tap("领取活跃宝箱",h,1550)
                    }
                    // Require a second stable empty frame before closing an animated panel.
                    if(++clears<2) return waitFor("核对活跃奖励")
                    f.get("close")?.let { return advance("结束活跃检查",it) }
                    return waitFor("请核对活跃进度")
                }
                if(f.get("manual")!=null) f.get("activeTab",.76f)?.let { return tap("活跃度",it) }
            }
            "mail" -> {
                if(f.get("mailbox")!=null) {
                    if(!received) f.get("claimMail",.90f)?.let {
                        return tap("领取全部邮件",it,1550) { received=true }
                    }
                    f.get("close")?.let { return advance("退出邮箱",it) }
                    return waitFor("等待邮件面板")
                }
                if(f.get("menuBar")!=null) f.get("envelope")?.let { return tap("邮件",it) }
            }
            "season" -> {
                if(f.get("seasonHome")!=null) f.get("tasksTab")?.let { return tap("环期任务",it) }
                if(f.get("seasonPage")!=null) {
                    if(!received) f.get("seasonAll")?.let { return tap("全部领取",it,1500) { received=true } }
                    f.get("close")?.let { return advance("结束环期任务",it) }
                }
            }
            "coffee" -> {
                if(f.get("cityHome")!=null) f.get("cafe")?.let { return tap("一咖舍",it,1850) }
                if(f.get("cafePage")!=null) {
                    if(!received) f.get("cash")?.let { return tap("提取收益",it,1450) { received=true } }
                    f.get("lightClose")?.let { return advance("结束营业检查",it) }
                }
                if(f.get("menuBar")!=null) f.get("cityApp")?.let { return tap("都市大亨",it,2100) }
            }
        }
        if(f.hud) {
            val key=when(task) { "mail"->"phone"; "season"->"season"; "coffee"->"city"; else->"guide" }
            val name=when(task) { "mail"->"菜单"; "season"->"环期赏令"; "coffee"->"都市大亨"; else->"任务手册" }
            (trained(name) ?: f.get(key,.79f))?.let { return tap(name,it,if(task=="coffee") 2100 else 1150) }
        }
        return null
    }

    private fun dungeon(task:String,trained:(String)->Hit?,read:(List<String>)->Map<String,Hit>):Command? {
        if(f.get("manual")!=null) {
            val list=f.get("list",.74f)!=null || f.get("huntList")!=null && f.get("hunt",.72f)!=null ||
                f.get("tourList")!=null
            if(!list) {
                val tab=trained("异象界域") ?: f.get("domainTab",.72f) ?: return waitFor("查找异象界域")
                return tap("异象界域",tab)
            }
            val active=if(task in field) f.get(task+"Page")!=null
                else if(task=="hunt") f.get("huntList")!=null && f.get("list",.74f)==null
                else f.get("tourList")!=null
            if(!active) {
                val tab=f.get(task,.76f) ?: return waitFor("等待分类 · ${r.current?.name}")
                return tap(r.current!!.name,tab)
            }
            val options=targets.getValue(task)
            val choice=r.config.choices[task] ?: options.first()
            val h=if(task in field) {
                val row=if(task=="exp") listOf("角色经验","弧盘经验","甲硬币").indexOf(choice) else options.indexOf(choice)
                if(row<0) return waitFor("未选择目标")
                f.near("go",.886f,.326f+row*.157f,22,14,.82f)
            } else {
                val target=read(listOf(choice))[choice] ?: return waitFor("请滚动到 $choice")
                f.near("go",if(task=="hunt") .839f else .883f,target.y,24,26,.76f)
            } ?: return waitFor("等待 $choice 所在行的前往按钮")
            if(f.bright(h,-30)<177) return waitFor("该行未解锁或暂不可用")
            return tap("前往 · $choice",h,1400) { aim=choice }
        }
        if(f.get("teleport",.88f)!=null && (aim.isNotEmpty() || task in field && f.get("domainMap")!=null)) {
            return tap("传送",f.get("teleport")!!,3000) { route=Route.PORTAL; strides=0 }
        }
        if(f.get("domainLabel")!=null && task in field) {
            val button=f.get("enter",.88f) ?: return waitFor("等待进入按钮")
            val values=targets.getValue(task)
            val choice=r.config.choices[task] ?: values.first()
            val rowName=when(choice) { "角色经验"->"合订本"; "弧盘经验"->"万花筒"; "甲硬币"->"硬币记"; else->choice }
            val match=if(rowName=="合订本" && f.get("titleExp0")!=null) true else {
                val label=read(listOf(rowName))[rowName]
                if(label!=null && label.x<.38f) return tap("选择 $rowName",label)
                label!=null && label.x>.58f && label.y<.28f
            }
            if(!match) return waitFor("请选中 $rowName，等待核对副本标题")
            return tap("进入 · $rowName",button,3100) { route=Route.ENTERED; strides=0 }
        }
        if(route==Route.PROMPT || route==Route.CLAIMED) return waitFor("等待领奖确认或结算")
        if(!f.hud) return waitFor("等待加载或手动进入副本")
        val inside=f.get("exit",.78f)!=null
        if(inside && task in field) {
            val victory=f.get("win",.76f)!=null
            val loot=f.get("loot",.80f)
            if(loot!=null && (victory || route==Route.LOOT))
                return tap("领取纪念品",loot,950) { route=Route.PROMPT }
            if(victory || route==Route.LOOT) {
                if(route!=Route.LOOT) { route=Route.LOOT; strides=0; turns=0; missed=0 }
                return approachReward(trained)
            }
            if(!f.enemies()) return waitFor("等待敌人或挑战结果")
            if(route!=Route.BATTLE) { route=Route.BATTLE; strides=0; attacks=0 }
            if(r.config.route && (strides<2 || strides<4 && attacks>=8* (strides-1)))
                return walk("接近敌人",if(strides==0) 1770 else 770,0f,4,trained)
            return attack(trained)
        }
        if(route==Route.ENTERED || route==Route.BATTLE || route==Route.LOOT)
            return waitFor("等待界域加载或结算")
        if(task in field) {
            val door=trained("界域交互") ?: f.get("door",.79f)
            if(door!=null) return tap("界域交互",door,1350) { route=Route.PORTAL }
        }
        if(route==Route.PORTAL) {
            if(task in bosses) return attack(trained)
            return walk("接近入口",750,0f,3,trained)
        }
        val guide=trained("任务手册") ?: f.get("guide",.77f) ?: return waitFor("等待探索指南入口")
        return tap("任务手册",guide,1200)
    }

    private fun approachReward(trained:(String)->Hit?):Command? {
        if(!r.config.route) return waitFor("请自行移动 · 靠近纪念品")
        val gem=f.souvenir()
        if(gem==null) {
            if(++missed<3) return waitFor("等待纪念品标记")
            val anchor=f.combatAnchor ?: return waitFor("等待战斗界面")
            if(turns>=5) return pause("未找到纪念品，请朝向标记后继续",anchor)
            // Turn in place, well above the action buttons. Never push the stick
            // forward when no target was found.
            val start=anchor.copy(x=anchor.x-.22f,y=anchor.y-.23f,via="视角调整")
            return Command("转动视角寻找纪念品",start,360,dragTo=start.copy(x=start.x-.21f),
                settle=550,onSent={ turns++; missed=0 })
        }
        missed=0
        val offset=((gem.x-.5f)*4.2f).coerceIn(-1.6f,1.6f)
        val duration=when {
            gem.y>.56f -> 390L
            gem.y>.53f || abs(offset)>.65f -> 650L
            else -> 1050L
        }
        return walk("靠近纪念品",duration,offset,8,trained)
    }

    private fun walk(name:String,duration:Long,offset:Float,limit:Int,trained:(String)->Hit?):Command? {
        if(!r.config.route) return waitFor("请自行移动 · $name")
        val h=trained("移动摇杆") ?: f.stick() ?: return waitFor("未找到移动摇杆")
        if(strides>=limit) return pause("没有找到目标，请手动靠近后继续",h)
        val dest=h.copy(x=h.x+offset*.205f*f.p.h/f.p.w,y=h.y-.205f)
        return Command(name,h,duration,dragTo=dest,settle=310,onSent={ strides++ })
    }
    // Also called during normal combo recovery, without advancing the combo.
    fun react(frame:MobileAtlas.Frame,time:Long,trained:(String)->Hit?):Command? {
        if(!guarding || time<reactAfter) return null
        val due=pending
        if(due!=null && time<due.start+due.delay) return null
        pending=null
        val active=due?.takeIf { time-it.start<=it.delay+145 }
        val cue=active?.cue ?: CombatWarning.locate(frame.p) ?: return null
        if(!frame.enemyVisible || frame.get("prompt",.82f)!=null || frame.get("double",.85f)!=null) return null
        val anchor=frame.combatAnchor ?: return null
        if(cue.kind==Warning.RED) {
            if(time<redAfter) return null
            val cached=!frame.hud
            val hit=if(cached) {
                // The lower icon can disappear in a flash. Never infer a new
                // button from coordinates or use the jump icon as the target.
                recentSprint?.takeIf {
                    time-it.time in 0..1250 && frame.p.w==it.width && anchor.confidence>=.86f &&
                        abs(anchor.x-it.anchor.x)<.009f && abs(anchor.y-it.anchor.y)<.012f
                }?.hit?.copy(via="遮挡 · 近期冲刺键")
            } else frame.sprint(trained("闪避"))
            if(hit==null) return null
            val basic=if(cached) frame.get("attackA",.8f) ?: frame.get("attackB",.8f)
                else trained("普攻") ?: frame.attack()
            if(basic==null) return null
            val delay=active?.delay ?: cue.delayMs(frame.p.w)
            if(active==null && delay>0) {
                pending=Pending(cue,time,delay)
                return null
            }
            val lock=if(delay>0) 1050L else 850L
            val timing=DodgeTiming(cue.x,cue.y,cue.obscured,delay,time-(active?.start ?: time),cached,lock)
            return Command("红光闪避反击",hit,hold=35,settle=135,followUp=basic,followAfterMs=96,dodgeTiming=timing,onSent={ t ->
                redAfter=t+580
                rotateAfter=t+lock
                cooldown["闪避"]=t+700
                attacks++
            })
        }
        if(!frame.hud) return null
        val basic=trained("普攻") ?: frame.attack() ?: return null
        if(!party.confirm(time) { row -> portrait(frame.p,(anchor.x*frame.p.w).roundToInt()+18,row) })
            return null
        val mate=party.choose(frame.teammates(),time) ?: return null
        return Command("黄圈切人打击",mate.hit,hold=35,settle=245,followUp=basic,followAfterMs=155,onSent={ t ->
            party.sent(mate,t)
            reactAfter=t+570
            cooldown["切换角色"]=t+2050
            attacks++
        })
    }

    private fun attack(trained:(String)->Hit?):Command? {
        if(!f.enemyVisible) return waitFor("等待敌人出现")
        val basic=trained("普攻") ?: f.attack() ?: return waitFor("等待普攻按钮")
        val anchor=f.combatAnchor
        if(guarding && anchor!=null && f.hud) {
            f.sprint(null)?.let { recentSprint=Sprint(it,anchor,f.p.w,clock) }
        }
        val skill by lazy { trained("技能") ?: f.glyph(-175,97,25,85) }
        if(rotate && anchor!=null) {
            if(!party.confirm(clock) { row -> portrait(f.p,(anchor.x*f.p.w).roundToInt()+18,row) })
                return waitFor("等待换人头像更新")
            party.observeSkill(clock,skill!=null,if(skill==null) SkillTimer.seconds(f.p,anchor) else null)
        }
        fun key(a:String)=if(rotate && (a=="技能" || a=="终结技")) "$a:${party.active}" else a
        val planned=r.config.combo[combo%r.config.combo.size]
        val ready=clock >= (cooldown[key(planned)] ?: 0L)
        val next=if(ready && planned=="切换角色" && canRotate(clock)) party.choose(f.teammates(),clock) else null
        val candidate=if(!ready) null else when(planned) {
            "切换角色" -> next?.hit
            "技能" -> skill
            "终结技" -> trained(planned) ?: f.glyph(-175,4,30,190,true) ?: f.get("ultA",.89f)
            "闪避" -> f.sprint(trained(planned))
            else -> basic
        }
        val action=if(candidate==null) "普攻" else planned
        val delay=when(action) { "切换角色"->450L; "终结技"->1650L; "技能"->390L; else->125L }
        return Command(action,candidate ?: basic,hold=if(guarding) 36 else 53,settle=delay,onSent={ time ->
            combo++; attacks++
            if(next!=null) party.sent(next,time)
            if(action=="闪避") rotateAfter=time+850
            if(action=="技能" && rotate) party.skillSent(time)
            cooldown[key(action)]=time+when(action) {
                "技能"->1600; "终结技"->5500; "闪避"->900; "切换角色"->2200; else->0
            }
        })
    }
}

