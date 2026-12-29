package dev.orbit.nte

enum class Group(val title: String, val direct:Boolean=false) {
    Daily("日常"), Battle("副本",true), Play("闲趣",true), Watch("常驻")
}

data class Plan(
    val id: String, val name: String, val group: Group, val tip: String,
    val steps: List<String>, val combat: Boolean = false,
    val repeat: Boolean = group == Group.Battle || group == Group.Play
) {
    val watch get() = group == Group.Watch
}

val moves = listOf("普攻", "技能", "终结技", "闪避", "切换角色")
val hunters = listOf("黑之书","无首铁驭","斑蝶","塞润尼缇","囿巢鸟","海囚","音霸魔王")
val pilgrims = listOf("墨菲克斯","永不谢幕的阿拉克涅","讨债人","贵腐巢母")
val tracks = (1..4).map { "鼓道$it" }

val icons = mapOf(
    "跳过" to "skip_dialog", "传送" to "teleport", "继续对话" to "dialog_click",
    "自动消息" to "message_dialog", "活跃度" to "f1_activity", "异象界域" to "f1_domain",
    "领取奖励" to "claim_icon", "抛竿" to "fish_start", "喷泉签到" to "fountain_sign",
    "捞币" to "fountain_coin", "下一关" to "volleyball_next", "再来一局" to "volleyball_restart",
    "周赛下一场" to "volleyball_wc_next", "开始周赛" to "volleyball_wc_start",
    "撬锁" to "heist_interac_lock_pick", "篝火传送" to "bonfire_teleport",
    "九百九十九夜" to "event_999nights", "常驻活动" to "f4_permanent_events_button",
    "关闭" to "close_button"
) + (hunters + pilgrims).mapIndexed { i, s -> s to "boss$i" }.toMap()

val words = mapOf(
    "传送" to "快速传送|Teleport", "前往" to "前往挑战|前往追踪|前往任务",
    "任务手册" to "行动手册|异环手册", "菜单" to "主菜单",
    "收起奖励" to "点击空白处关闭|点击空白区域关闭|点击任意处关闭|点击屏幕关闭|点击空白处继续",
    "完成本局" to "退出玩法|结束游戏|退出比赛|离开游戏|撤离",
    "跳过" to "跳过剧情|Skip", "确认跳过" to "确定跳过|确认|确定",
    "普攻" to "攻击|普通攻击", "终结技" to "大招", "技能" to "异能",
    "继续对话" to "点击继续|点击屏幕继续", "自动消息" to "发送消息",
    "一键领取" to "全部领取|领取全部|ClaimAll", "领取奖励" to "领取|Claim",
    "领取收益" to "领取累计收益|收取收益|提取收益", "喷泉签到" to "签到",
    "经验与甲硬币" to "经验及甲硬币", "角色经验" to "合订本", "弧盘经验" to "万花筒", "甲硬币" to "硬币记",
    "开始挑战" to "进入挑战|确认挑战|挑战|开始战斗", "再次挑战" to "重新挑战|继续挑战",
    "抛竿" to "开始钓鱼|抛杆", "提竿" to "收杆|提杆|收竿|拉杆", "收鱼" to "收下|放入鱼舱",
    "向左" to "左|←", "向右" to "右|→", "拾取" to "快速拾取|捡起|全部拾取",
    "再来一局" to "重新开始|再来一次|再玩一次", "开始玩法" to "开始游戏|开始比赛",
    "进入游戏" to "点击进入游戏|点击屏幕进入|点击进入", "切换角色" to "换人",
    "完成结算" to "退出挑战|离开副本|完成挑战|退出副本", "挑战奖励" to "领取奖励|领取战利品",
    "约会" to "开始约会", "扣球" to "扣杀", "投掷" to "发射|投镖"
)
fun labels(action: String) = listOf(action) + words[action].orEmpty().split('|').filter { it.isNotEmpty() }

val plans = buildList {
    fun daily(id: String, name: String, tip: String, vararg path: String) =
        add(Plan(id,name,Group.Daily,tip,path.toList()))
    daily("mail","邮件奖励","从游戏菜单或邮箱开始","邮件","一键领取")
    daily("activity","每日活跃","打开探索指南，先收任务再领蓝色宝箱","活跃度","活跃度奖励","领取奖励")
    daily("season","环期任务","进入环期任务面板领取","环期任务","一键领取")
    daily("coffee","一咖舍","经营面板收取累计收益","一咖舍","领取收益")
    daily("fountain","喷泉签到","站在喷泉旁，打开交互选项","喷泉","喷泉签到")
    daily("coin","喷泉捞币","在喷泉交互选项中捞币","喷泉","捞币")
    daily("furniture","异象家具","在房产面板领取家具收益","房产","异象家具","领取收益")
    daily("date","影院约会","先选好角色和影片","影院","约会")
    daily("gift","羁遇赠礼","请先选好角色和礼物，最后确认由你操作","羁遇","赠礼","选择礼物")
    daily("shop","纽扣商店","定位异构单元，购买由你确认","常驻活动","九百九十九夜","纽扣商店","异构单元")
    fun dungeon(id: String, name: String, vararg path: String) = add(Plan(
        id,name,Group.Battle,when(id) {
            "exp","disc","skill","curtain" -> "指南选行、传送、摇杆进场、战斗与领奖"
            "hunt","tour" -> "识别目标所在行前往，需自行接近首领"
            else -> "从挑战页开始，需自行跑图"
        },path.toList() +
            listOf("前往","传送","开始挑战","挑战奖励","完成结算"), combat=true))
    dungeon("exp","经验与甲硬币","异象界域","经验与甲硬币","角色经验")
    dungeon("skill","异能升级材料","异象界域","异能升级材料")
    dungeon("disc","弧盘突破材料","异象界域","弧盘突破材料")
    dungeon("curtain","空幕","异象界域","空幕")
    dungeon("hunt","异象追猎","异象追猎",hunters.first())
    dungeon("tour","异象巡礼","异象巡礼",pilgrims.first())
    dungeon("wind","小旋风","小旋风")
    dungeon("night","九百九十九夜","常驻活动","九百九十九夜","篝火传送")
    fun play(id: String, name: String, tip: String, vararg actions: String) =
        add(Plan(id,name,Group.Play,tip,actions.toList()))
    play("fish","自动钓鱼","在钓点启动，沿用当前鱼竿和鱼饵","钓鱼","开始钓鱼","抛竿","提竿","向左","向右","收鱼")
    play("drum","鼓组音游","选好曲目，检测四条鼓道明暗变化","开始演奏",*tracks.toTypedArray(),"关闭")
    play("store","店长特供","配合游戏内挂机流派循环营业","店长特供","开始玩法","开始营业","结算确认","再来一局")
    play("ball","排球之星","进入比赛后辅助接球、传球和扣球","发球","接球","传球","扣球","下一关")
    play("week","排球周赛","从周赛选人完成后开始","开始周赛","发球","接球","传球","扣球","周赛下一场")
    play("dart","命中幸运星","在飞镖局内识别投掷与重开按钮","开始玩法","投掷","再来一局")
    play("heist","粉爪大劫案","局内拾取、撬锁和冲刺，需自行移动","拾取","撬锁","冲刺","撤离")
    fun watch(id:String,name:String,tip:String,vararg actions:String) =
        add(Plan(id,name,Group.Watch,tip,actions.toList()))
    watch("skip","跳过对话","识别跳过按钮，随后处理确认框","跳过","继续对话","确认跳过")
    watch("travel","快速传送","选中地图目的地后点击传送","传送")
    watch("combat","自动战斗","检测到敌人后按出招表循环，无敌人时等待",*moves.toTypedArray())
    watch("loot","快速拾取","出现拾取提示时点击","拾取")
    watch("message","自动消息","推进游戏中的对话消息","自动消息")
    watch("login","自动进入","进入游戏并领取今日凭证奖励","进入游戏","领取今日奖励")
}
val byId = plans.associateBy { it.id }
fun queueIds(ids:List<String>)=ids.filter { byId[it]?.group?.direct==false }.distinct()
val targets = mapOf("hunt" to hunters, "tour" to pilgrims, "exp" to listOf("角色经验","甲硬币","弧盘经验"),
    "skill" to listOf("小心鸽子","扑克茶会","惊喜派对"),
    "disc" to listOf("泡影罐头·苹果核","泡影罐头·螺旋乐","泡影罐头·液态梦"),
    "curtain" to listOf("钟表把戏","雕塑展馆","纬线织机"))

val fishingRoundsRange = 1..999

data class Config(
    val pkg:String = "com.hottagames.yh.laohu",
    val selected:List<String> = listOf("skip","travel"),
    val threshold:Int = 85, val interval:Int = 450, val rounds:Int = 1,
    val combo:List<String> = listOf("技能","普攻","普攻","普攻","终结技"),
    val choices:Map<String,String> = emptyMap(), val preview:Boolean = false,
    val singleReward:Boolean=false, val route:Boolean=true,
    val fishRounds:Int=1, val autoBait:Boolean=false, val autoDodge:Boolean=false
) {
    fun toggled(id:String) = if(byId[id]?.group?.direct!=false) this else copy(selected=
        if(id in selected) selected-id else selected+id)
    // A direct run is a temporary snapshot. Never add it to the saved queue.
    fun forTask(task:Plan):Config {
        require(task.group.direct)
        return copy(selected=listOf(task.id))
    }
    fun cleared()=copy(selected=emptyList())
    fun activated(group:Group)=selected.count { byId[it]?.group==group }
    fun roundsFor(id:String)=when {
        id=="fish" -> fishRounds
        byId[id]?.repeat==true -> rounds
        else -> 1
    }
    fun plan(id:String): Plan {
        val p = byId.getValue(id)
        val values = targets[id] ?: return p
        return p.copy(steps=p.steps.map { if (it==values.first()) choices[id] ?: it else it })
    }
}

data class Hit(val x:Float, val y:Float, val via:String, val confidence:Float=1f)
data class Command(val action:String, val hit:Hit, val hold:Long=53, val extra:List<Hit> = emptyList(),
    val dragTo:Hit?=null, val settle:Long?=null, val stop:String?=null,
    val observeOnly:Boolean=false, val beforeSend:((Long)->Unit)?=null, val onSent:((Long)->Unit)?=null,
    val followUp:Hit?=null, val followAfterMs:Long=0, val dodgeTiming:DodgeTiming?=null)

data class DodgeTiming(val cueX:Int,val cueY:Int,val obscured:Boolean,val plannedMs:Long,
                       val waitedMs:Long,val cachedSprint:Boolean,val swapLockMs:Long)

/** A step advances only on an acknowledged gesture. The caller serializes frames and callbacks. */
class Runner(val config: Config) {
    val directTask=config.selected.singleOrNull()?.let { byId[it] }?.takeIf { it.group.direct }
    val mobile=MobilePilot(this)
    val fishing=FishingPilot(config.autoBait)
    private val queue = config.selected.map { config.plan(it) }.filterNot { it.watch }
    private val watches = config.selected.map { config.plan(it) }.filter { it.watch }
    private var index=0
    var round=1
        private set
    private var step=0
    private var comboIndex=0
    private var skipUntil=0L
    private var previous=""
    private var previousTime=0L
    private var repeats=0
    private var fighting=false
    private var startedDrum=false
    private var returning=false
    private val entry get()=when(current?.id) {
        "mail","season","coffee","furniture","gift","shop" -> listOf("菜单")
        "activity","exp","disc","curtain","skill","hunt","tour" -> listOf("任务手册","菜单")
        else -> emptyList()
    }
    val current get()=queue.getOrNull(index)
    val done get()=current==null && watches.isEmpty()
    val roundLimit get()=current?.let { config.roundsFor(it.id) } ?: 1
    val title get()=current?.let { it.name + if (it.repeat) " $round/$roundLimit" else "" }
        ?: if(done) directTask?.let { "${it.name}已结束" } ?: "队列结束" else watches.joinToString(" · "){it.name}
    val combat get()=watches.any { it.id=="combat" } || current?.combat==true && fighting
    val fast get()=current?.id in listOf("fish","drum") || combat || current?.id in listOf("week","ball")
    val allActions get()=(current?.steps.orEmpty() + entry + watches.flatMap { it.steps } +
        if(current?.combat==true) moves+listOf("移动摇杆","界域交互") else emptyList()).distinct()

    fun next() {
        index++
        round=1
        resetRound()
    }
    private fun resetRound() {
        mobile.reset()
        fishing.reset()
        step=0
        fighting=false
        startedDrum=false
        comboIndex=0
        repeats=0
        previous=""
        returning=false
    }
    private fun finish() {
        val daily=current?.group==Group.Daily
        if (current?.repeat==true && round<roundLimit) { round++; resetRound() } else next()
        returning=daily && current!=null
    }
    fun wanted(now:Long):List<String> = buildList {
        if(now<skipUntil) add("确认跳过")
        if(returning) add("收起奖励")
        current?.let { p ->
            when {
                p.id=="drum" -> if(startedDrum) add("关闭") else add("开始演奏")
                p.id=="fish" -> addAll(p.steps.asReversed())
                p.group==Group.Play -> {
                    if(round>=roundLimit && p.id in listOf("store","dart","ball","week")) {
                        add("完成本局")
                        addAll(p.steps.dropLast(1).asReversed())
                    } else addAll(p.steps.asReversed())
                }
                p.combat && fighting -> {
                    add("挑战奖励")
                    if(round<roundLimit) add("再次挑战")
                    add("完成结算")
                    add("开始挑战")
                }
                else -> {
                    // Look ahead so a task can start inside an already opened panel.
                    val rest=p.steps.drop(step)
                    addAll(if(p.combat && step==0) rest.takeWhile { it!="前往" } + "开始挑战"
                        else rest.asReversed().filterNot { it=="完成结算" || it=="挑战奖励" })
                }
            }
        }
        if(step==0 && !fighting) addAll(entry)
        if(returning) add("关闭")
        watches.filter { it.id!="combat" }.forEach { addAll(it.steps - "确认跳过") }
        if(combat) { add("普攻"); addAll(config.combo) }
    }.distinct()

    fun choose(found:Map<String,Hit>, now:Long,enemyVisible:Boolean=false):Command? {
        for(a in wanted(now)) {
            if(a in moves || a=="再次挑战" && round>=roundLimit) continue
            val h=found[a] ?: continue
            if(a==previous && (now-previousTime < 950 || repeats>=3 && now-previousTime < 12000) &&
                a !in listOf("拾取","继续对话","投掷","接球","传球","扣球","冲刺")) continue
            return Command(a,h,if(a=="抛竿") 380 else 53)
        }
        if(combat && enemyVisible && "普攻" in found) {
            val move=config.combo[comboIndex % config.combo.size].takeIf {
                it in found && (it!="切换角色" || mobile.canRotate(now))
            } ?: "普攻"
            return Command(move,found.getValue(move))
        }
        return null
    }
    fun accepted(a:String,now:Long) {
        repeats=if(a==previous) repeats+1 else 1
        previous=a
        previousTime=now
        if(a=="跳过") skipUntil=now+3600
        if(a=="确认跳过") skipUntil=0
        if(a in moves) { comboIndex++; return }
        val p=current ?: return
        if(returning && a=="收起奖励") return
        if(returning && a=="关闭") { returning=false; return }
        if(a in p.steps || a in entry) returning=false
        when {
            a=="再次挑战" && p.combat -> { round++; fighting=true; comboIndex=0 }
            a==p.steps.last() || a=="完成本局" -> finish()
            p.id=="drum" && (a=="开始演奏" || a in tracks) -> startedDrum=true
            p.combat && a=="开始挑战" -> fighting=true
            p.combat && a=="挑战奖励" -> fighting=true
            p.group!=Group.Play && a in p.steps -> step=p.steps.indexOf(a)+1
        }
    }
}

