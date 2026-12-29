package dev.orbit.nte

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlin.math.*

private val ink=Color(0xff14223e)
private val accent=Color(0xff465bd8)
private val mint=Color(0xff75f1c6)
private val dim=Color(0xff65728c)
private val canvas=Color(0xfff2f5fa)
private val green=Color(0xff097859)
private val radius=RoundedCornerShape(22.dp)
private val strong=FontWeight.SemiBold
private val tabs=listOf("首页","任务选择","设置")
private val symbols=listOf(Icons.Default.Home,Icons.AutoMirrored.Filled.List,Icons.Default.Settings)

@Composable
fun Orbit(c:Config,games:Map<String,String>,floating:Boolean,marks:List<String>,
          save:(Config)->Unit,remove:(String)->Unit,onAction:(String)->Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    val ready by Live.ready.collectAsState()
    val shared by Live.capture.collectAsState()
    val logs by Live.history.collectAsState()
    val note by Live.message.collectAsState()
    val running by Live.running.collectAsState()
    val checks=listOf(c.pkg in games,ready,floating,shared)
    val count=checks.count { it }
    var modal by rememberSaveable { mutableStateOf("") }
    val scrolls=List(3) { rememberScrollState() }
    MaterialTheme(colorScheme=lightColorScheme(primary=accent,background=canvas,surface=Color.White,
        onSurface=ink,onBackground=ink,secondaryContainer=Color(0xffe8edff),onSecondaryContainer=accent)) {
        BackHandler(page!=0) { page=0 }
        Scaffold(bottomBar={
            NavigationBar(containerColor=Color.White,tonalElevation=0.dp) {
                tabs.forEachIndexed { i,label ->
                    NavigationBarItem(selected=page==i,onClick={page=i},icon={
                        Icon(symbols[i],null,Modifier.size(23.dp))
                    },label={Text(label,fontSize=12.sp,fontWeight=strong)})
                }
            }
        }) { pad ->
            Box(Modifier.padding(pad).fillMaxSize(),contentAlignment=Alignment.TopCenter) {
                Column(Modifier.widthIn(max=660.dp).fillMaxHeight().verticalScroll(scrolls[page])
                    .padding(horizontal=19.dp).padding(top=15.dp,bottom=22.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text(listOf("ORBIT   /   NTE","WORKFLOW","PREFERENCES")[page],color=accent,
                                fontWeight=FontWeight.Bold,fontSize=11.sp,letterSpacing=1.8.sp)
                            Text(if(page==0) "异环助手" else tabs[page],fontWeight=FontWeight.Bold,fontSize=27.sp)
                        }
                        when(page) {
                            0 -> Chip(if(running) "执行中" else if(shared) "已连接" else "待连接",shared)
                            1 -> Chip("日常及常驻 ${c.selected.size} 项")
                            else -> Chip("v 0.3.4")
                        }
                    }
                    when(page) {
                        0 -> {
                            Surface(color=ink,shape=radius) {
                                Box(Modifier.fillMaxWidth()) {
                                    OrbitArt(Modifier.matchParentSize())
                                    Column(Modifier.padding(21.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                        Text(if(c.preview) "仅识别预览" else "运行控制",color=mint,fontSize=13.sp,fontWeight=strong)
                                        Text(when {
                                            running -> "正在执行"
                                            count==4 -> "准备就绪"
                                            else -> "自检通过  $count / 4"
                                        },color=Color.White,fontWeight=FontWeight.Bold,fontSize=25.sp)
                                        Text("日常及常驻 ${c.selected.size} 项  ·  副本和闲趣点按即启",color=Color(0xffc4cfea),fontSize=13.sp)
                                        Spacer(Modifier.height(3.dp))
                                        Button(onClick={
                                            when {
                                                c.pkg !in games -> page=2
                                                !ready -> modal="access"
                                                !floating -> onAction("float")
                                                !shared -> modal="share"
                                                running -> onAction("pause")
                                                else -> onAction("game")
                                            }
                                        },colors=ButtonDefaults.buttonColors(containerColor=mint,contentColor=ink),
                                            shape=RoundedCornerShape(14.dp),modifier=Modifier.height(46.dp)) {
                                            Text(when {
                                                c.pkg !in games -> "选择游戏"
                                                !ready -> "开启手势服务"
                                                !floating -> "允许悬浮窗"
                                                !shared -> "开启屏幕共享"
                                                running -> "暂停任务"
                                                else -> "打开异环"
                                            },fontWeight=FontWeight.Bold)
                                            Spacer(Modifier.width(10.dp))
                                            Icon(Icons.AutoMirrored.Filled.ArrowForward,null,Modifier.size(17.dp))
                                        }
                                    }
                                }
                            }
                            Section("使用前自检")
                            Sheet {
                                val labels=listOf("游戏版本","无障碍手势","悬浮窗","屏幕共享")
                                val notes=listOf(if(checks[0]) games[c.pkg]!! else "未找到异环，请检查版本",
                                    "仅向前台游戏发送触摸","在游戏内开始、暂停和标定","每次使用需通过系统授权")
                                val icons=listOf(Icons.Default.PlayArrow,Icons.Default.Person,Icons.Default.Menu,Icons.Default.Search)
                                labels.forEachIndexed { i,title ->
                                    Item(icons[i],title,notes[i],onClick={
                                        when(i) {
                                            0 -> page=2
                                            1 -> modal="access"
                                            2 -> onAction("float")
                                            3 -> if(shared) onAction("stop") else if(!floating) onAction("float") else modal="share"
                                        }
                                    }) { Chip(if(i==3 && shared) "结束共享" else if(checks[i]) "通过" else if(i==0) "检查" else "去开启",checks[i]) }
                                }
                            }
                            Sheet {
                                Item(Icons.AutoMirrored.Filled.List,"日常及常驻",c.selected.mapNotNull { byId[it]?.name }.joinToString("、").ifBlank { "在任务选择或游戏悬浮窗中激活" },
                                    onClick={page=1}) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null,tint=dim) }
                                Item(Icons.Default.Info,"运行记录",note,onClick={modal="log"}) { Text("查看",color=accent,fontSize=13.sp) }
                            }
                            if(shared) Button(onClick={onAction("stop")},modifier=Modifier.fillMaxWidth(),
                                colors=ButtonDefaults.buttonColors(containerColor=ink)) { Text("停止任务并结束屏幕共享") }
                            Hint("打开异环后，点浮球 → 任务。副本和闲趣点按即运行，日常和常驻可多选后运行。切换应用会暂停。使用自动化脚本可能违反游戏规则并导致封号，请自行评估。")
                        }
                        1 -> TaskPage(c,save)
                        else -> {
                            Section("游戏与识别")
                            Sheet {
                                Item(Icons.Default.PlayArrow,"目标应用",c.pkg,onClick={modal="pkg"}) { Text("选择",color=accent) }
                                Item(Icons.Default.Search,"仅识别预览","在记录中查看坐标，不发送手势") {
                                    Switch(c.preview,{save(c.copy(preview=it))})
                                }
                                Range("图标匹配阈值",c.threshold,75,97,1,"%") { save(c.copy(threshold=it)) }
                                Range("常规扫描间隔",c.interval,200,1200,50," ms") { save(c.copy(interval=it)) }
                            }
                            DebugSettings()
                            Section("任务参数")
                            Sheet {
                                Range("副本及其他闲趣（不含钓鱼）",c.rounds,1,20,1," 轮") { save(c.copy(rounds=it)) }
                                Item(Icons.Default.PlayArrow,"界域自动跑图","识别摇杆后分段进场，通关后追踪纪念品") {
                                    Switch(c.route,{save(c.copy(route=it))})
                                }
                                Item(Icons.Default.Star,"单倍自动领取","仅界域 40 点，每轮一次。不补充体力，默认手动确认") {
                                    Switch(c.singleReward,{save(c.copy(singleReward=it))})
                                }
                                targets.forEach { (id,values) ->
                                    Item(Icons.Default.Star,byId.getValue(id).name,c.choices[id] ?: values.first(),onClick={modal=id}) {
                                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null,tint=dim)
                                    }
                                }
                                Item(Icons.Default.Edit,"战斗出招表",c.combo.joinToString(" → "),onClick={modal="combo"}) {
                                    Text("编辑",color=accent)
                                }
                            }
                            Section("本机标定  ·  ${marks.size}")
                            Sheet {
                                if(marks.isEmpty()) Item(Icons.Default.Add,"暂无标定","自动扫描后，在游戏悬浮窗选择标定")
                                marks.sorted().forEach { name ->
                                    Item(Icons.Default.Check,name,"仅保存在本机") {
                                        TextButton(onClick={remove(name)}) { Text("移除") }
                                    }
                                }
                            }
                            Sheet {
                                Item(Icons.Default.Info,"说明与开源许可","参考 ok-nte · GPL v3",onClick={modal="about"})
                            }
                            Hint("参数变更会重置队列。缩放或更换游戏布局后，请移除失效的标定。")
                        }
                    }
                }
            }
        }
        if(modal!="") {
            val close={modal=""}
            when(modal) {
                "share","access" -> {
                    val access=modal=="access"
                    AlertDialog(onDismissRequest=close,title={Text(if(access) "开启无障碍手势" else "共享整个屏幕")},
                        text={Text(if(access) "请在系统无障碍设置的已安装服务中开启「异环助手 · 手势服务」。助手读取前台窗口包名，只在你开始任务后向所选游戏发送手势。可随时在系统中关闭。"
                        else "请在系统授权框中选择整个屏幕。助手在本机处理画面，不保存完整截图。手动标定时会保存按钮附近的小图。可从通知或主页停止共享。")},
                        confirmButton={TextButton(onClick={onAction(modal); close()}) {Text("继续")}},
                        dismissButton={TextButton(onClick=close) {Text("取消")}})
                }
                "combo" -> {
                    var temp by remember { mutableStateOf(c.combo) }
                    AlertDialog(onDismissRequest=close,title={Text("编辑出招顺序")},text={
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            Text(temp.joinToString(" → ").ifEmpty { "依次添加动作" })
                            moves.forEach { a -> TextButton({if(temp.size<24) temp=temp+a}) {Text("＋  $a")} }
                            TextButton({temp=temp.dropLast(1)}) { Text("撤销末项") }
                        }
                    },confirmButton={TextButton({save(c.copy(combo=temp));close()},enabled=temp.isNotEmpty()){Text("保存")}},
                        dismissButton={TextButton(close){Text("取消")}})
                }
                else -> AlertDialog(onDismissRequest=close,title={Text(when(modal) {
                    "log" -> "最近运行记录"
                    "about" -> "说明与开源许可"
                    "pkg" -> "选择游戏版本"
                    else -> byId.getValue(modal).name
                })},text={
                    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        when(modal) {
                            "log" -> (logs.ifEmpty { listOf("还没有操作记录") }).forEach { Text(it,fontSize=13.sp) }
                            "about" -> {
                                Text("由 Android 系统提供画面和手势。任务需要前台横屏，部分步骤需手动进入对应页面。图标素材来自 BnanZ0/ok-nte，游戏素材权利归原权利人。")
                                Text("https://github.com/BnanZ0/ok-nte")
                                val assets=LocalContext.current.assets
                                Text(remember { assets.open("LICENSE.txt").bufferedReader().use { it.readText() } },fontSize=11.sp,lineHeight=15.sp)
                            }
                            "pkg" -> {
                                if(games.isEmpty()) Text("未检测到已安装的异环客户端，请安装后返回。")
                                games.forEach { (pkg,label) -> TextButton({save(c.copy(pkg=pkg));close()}) {Text("$label\n$pkg")} }
                            }
                            else -> targets[modal].orEmpty().forEach { a ->
                                TextButton({save(c.copy(choices=c.choices+(modal to a)));close()}) {Text(a)}
                            }
                        }
                    }
                },confirmButton={TextButton(close){Text("关闭")}})
            }
        }
    }
}

@Composable private fun TaskPage(c:Config,save:(Config)->Unit) {
    var group by rememberSaveable { mutableIntStateOf(0) }
    val selected=c.selected.filter { byId[it]?.watch==false }
    var expanded by rememberSaveable { mutableStateOf(false) }
    Sheet {
        Item(Icons.AutoMirrored.Filled.List,"日常队列  ·  ${selected.size} 项","另有 ${c.selected.size-selected.size} 个常驻功能，持续到手动暂停",
            onClick={expanded=!expanded}) { Text(if(expanded) "收起" else "排序",color=accent,fontSize=13.sp) }
        if(expanded) selected.forEachIndexed { i,id ->
            Item(Icons.Default.PlayArrow,byId.getValue(id).name,"第 ${i+1} 项  ·  ${c.roundsFor(id)} 轮") {
                if(i>0) TextButton(onClick={
                    val order=c.selected.toMutableList()
                    java.util.Collections.swap(order,order.indexOf(id),order.indexOf(selected[i-1]))
                    save(c.copy(selected=order))
                }) { Text("上移") }
            }
        }
    }
    Row(Modifier.fillMaxWidth().background(Color(0xffe6ebf4),RoundedCornerShape(17.dp)).padding(4.dp)) {
        Group.entries.forEachIndexed { i,g ->
            Box(Modifier.weight(1f).height(39.dp).clip(RoundedCornerShape(13.dp))
                .background(if(group==i) Color.White else Color.Transparent)
                .clickable { group=i },contentAlignment=Alignment.Center) {
                Text(g.title,color=if(group==i) accent else dim,fontWeight=strong,fontSize=14.sp)
            }
        }
    }
    val visible=plans.filter { it.group.ordinal==group }
    Row(verticalAlignment=Alignment.CenterVertically) {
        Section("${Group.entries[group].title}任务  ·  ${visible.size}")
        Spacer(Modifier.weight(1f))
        if(group==0) Text("一键日常",Modifier.clickable {
            save(c.copy(selected=(c.selected+listOf("mail","activity","season","coffee","fountain","furniture")).distinct()))
        }.padding(6.dp),color=accent,fontWeight=strong,fontSize=13.sp)
    }
    val inOverlay=Group.entries[group].direct
    if(inOverlay) {
        Row(Modifier.fillMaxWidth().background(Color(0xffe8edff),RoundedCornerShape(14.dp))
            .padding(horizontal=14.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("在游戏悬浮窗点按即运行",color=accent,fontWeight=strong,fontSize=14.sp)
                Text("单独运行所点任务，不执行日常和常驻。",
                    color=dim,fontSize=12.sp,lineHeight=18.sp)
            }
            Icon(Icons.Default.Menu,null,tint=accent,modifier=Modifier.size(23.dp))
        }
    }
    Sheet {
        visible.forEach { p ->
            val on=p.id in c.selected
            val toggle={save(c.toggled(p.id))}
            Item(listOf(Icons.Default.DateRange,Icons.Default.Star,Icons.Default.Favorite,Icons.Default.PlayArrow)[group],
                p.name,p.tip,onClick=if(inOverlay) null else toggle,active=on) {
                if(inOverlay) Text("${c.roundsFor(p.id)} 轮",color=dim,fontSize=12.sp)
                else Switch(on,{toggle()})
            }
            if(p.id=="fish") FishingOptions(c,save)
            if(p.id=="combat") {
                Item(Icons.Default.PlayArrow,"自动闪避","红光冲刺后普攻，黄圈切人后普攻。随自动战斗生效。",
                    onClick={save(c.copy(autoDodge=!c.autoDodge))},active=c.autoDodge) {
                    Switch(c.autoDodge,{save(c.copy(autoDodge=it))})
                }
            }
        }
    }
    Hint(if(inOverlay) "展开悬浮球 → 任务 → ${Group.entries[group].title}，点击任务名称即可启动。切换任务会重置进度。"
        else "按队列顺序寻找画面上的按钮。遇到跑图、选人或找不到入口时，请手动进入下一步。")
}

@Composable private fun FishingOptions(c:Config,save:(Config)->Unit) {
    val n=c.fishRounds
    var editing by rememberSaveable { mutableStateOf(false) }
    fun update(value:Int) {
        editing=false
        if(value in fishingRoundsRange && value!=n) save(c.copy(fishRounds=value))
    }
    if(editing) {
        val focus=remember { FocusRequester() }
        var draft by rememberSaveable(stateSaver=TextFieldValue.Saver) {
            val initial=n.toString()
            mutableStateOf(TextFieldValue(initial,TextRange(0,initial.length)))
        }
        val value=draft.text.toIntOrNull()?.takeIf { it in fishingRoundsRange }
        AlertDialog(onDismissRequest={editing=false},title={Text("钓鱼轮数")},text={
            OutlinedTextField(value=draft,onValueChange={ input ->
                if(input.text.length<=3 && input.text.all { it in '0'..'9' }) draft=input
            },singleLine=true,modifier=Modifier.fillMaxWidth().focusRequester(focus),
                label={Text("请输入 ${fishingRoundsRange.first}–${fishingRoundsRange.last} 轮")},isError=value==null && draft.text.isNotEmpty(),
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number,imeAction=ImeAction.Done),
                keyboardActions=KeyboardActions(onDone={value?.let { update(it) }}))
            LaunchedEffect(Unit) { focus.requestFocus() }
        },confirmButton={TextButton(onClick={value?.let { update(it) }},enabled=value!=null) { Text("确定") }},
            dismissButton={TextButton(onClick={editing=false}) { Text("取消") }})
    }
    Column(Modifier.fillMaxWidth().padding(horizontal=13.dp,vertical=4.dp)
        .background(Color(0xfff0f3ff),RoundedCornerShape(18.dp)).padding(horizontal=14.dp,vertical=10.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("钓鱼轮数",fontWeight=strong,fontSize=14.sp,modifier=Modifier.weight(1f))
            IconButton({update(n-1)},enabled=n>fishingRoundsRange.first) { Text("−",fontSize=24.sp) }
            OutlinedButton(onClick={editing=true},shape=RoundedCornerShape(12.dp),
                contentPadding=PaddingValues(horizontal=10.dp)) {
                Text("$n 轮",fontWeight=FontWeight.Bold)
                Spacer(Modifier.width(5.dp))
                Icon(Icons.Default.Edit,"输入钓鱼轮数",Modifier.size(15.dp))
            }
            IconButton({update(n+1)},enabled=n<fishingRoundsRange.last) { Text("＋",fontSize=20.sp) }
        }
        HorizontalDivider(color=Color(0xffdce2f4))
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("缺饵时自动买满万能鱼饵",fontWeight=strong,fontSize=14.sp,modifier=Modifier.weight(1.3f))
            Switch(c.autoBait,{save(c.copy(autoBait=it))})
        }
        Text("收到缺饵提示并确认库存为零后，自动购买 99 份，扣除 495 个蓝色贝壳。后续轮次耗尽可再次购买。",
            color=if(c.autoBait) Color(0xffa43a25) else dim,fontWeight=strong,fontSize=12.sp,lineHeight=18.sp)
    }
}

@Composable private fun Sheet(content:@Composable ColumnScope.()->Unit) {
    Surface(Modifier.fillMaxWidth(),shape=radius,color=Color.White) {
        Column(Modifier.padding(vertical=6.dp),content=content)
    }
}
@Composable private fun DebugSettings() {
    val context=LocalContext.current
    val state by Diagnostics.state.collectAsState()
    var reveal by remember(state.port) { mutableStateOf(false) }
    Section("开发与调试")
    Sheet {
        Item(Icons.Default.Info,"调试服务","仅限本机及 ADB 转发 · 只读 · 1 小时后关闭") {
            Switch(state.enabled,{ if(it) Diagnostics.enable(context) else Diagnostics.stop() })
        }
        if(state.enabled && state.port==0) Text("正在启动…",Modifier.padding(16.dp),color=dim)
        if(state.error.isNotEmpty()) Text(state.error,Modifier.padding(16.dp),color=accent)
        if(state.port>0) {
            HorizontalDivider(color=Color(0xffe8edff))
            Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("已开启  ·  127.0.0.1  ·  端口 ${state.port}",color=green,fontWeight=strong)
                Text("已配对的电脑可通过 ADB 读取任务、配置与运行记录。调试完成后请关闭。",fontSize=13.sp,color=dim)
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        Text("adb forward tcp:18765 tcp:${state.port}",fontSize=13.sp,color=ink)
                        Text("http://127.0.0.1:18765/v1/snapshot",fontSize=13.sp,color=ink)
                        if(reveal) Text("Bearer ${state.token}",fontSize=13.sp,color=ink)
                    }
                }
                Item(Icons.Default.PlayArrow,"实时画面","仅任务运行时传输游戏画面，可能包含 UID、聊天和通知。手机不存图。") {
                    Switch(state.video,{ Diagnostics.video(it) })
                }
                if(state.video) Text("已允许读取画面 · 暂停或离开游戏时断流。请勿分享令牌。",fontSize=12.sp,color=green)
                TextButton(onClick={reveal=!reveal}) { Text(if(reveal) "隐藏访问令牌" else "显示访问令牌") }
            }
        }
    }
}

@Composable private fun Section(name:String) { Text(name,fontSize=17.sp,fontWeight=strong) }
@Composable private fun Hint(s:String) { Text(s,color=dim,fontSize=13.sp,lineHeight=21.sp,modifier=Modifier.padding(horizontal=4.dp)) }
@Composable private fun Chip(s:String,on:Boolean=false) {
    Text(s,Modifier.background(if(on) Color(0xffdcf7ec) else Color(0xffe9edfc),CircleShape)
        .padding(horizontal=11.dp,vertical=6.dp),color=if(on) green else accent,fontWeight=strong,fontSize=12.sp)
}
@Composable private fun Item(icon:ImageVector,title:String,tip:String,onClick:(()->Unit)?=null,
                             active:Boolean=false,trail:@Composable ()->Unit={}) {
    Row(Modifier.fillMaxWidth().then(if(onClick==null) Modifier else Modifier.clickable(onClick=onClick))
        .padding(horizontal=15.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(11.dp)) {
        Box(Modifier.size(37.dp).background(if(active) accent else canvas,RoundedCornerShape(13.dp)),contentAlignment=Alignment.Center) {
            Icon(icon,null,Modifier.size(20.dp),tint=if(active) Color.White else accent)
        }
        Column(Modifier.weight(1f)) {
            Text(title,fontWeight=strong,fontSize=15.sp)
            Text(tip,color=dim,fontSize=12.sp,lineHeight=18.sp,maxLines=3,overflow=TextOverflow.Ellipsis)
        }
        trail()
    }
}
@Composable private fun Range(label:String,value:Int,min:Int,max:Int,step:Int,suffix:String,set:(Int)->Unit) {
    var v by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Column(Modifier.padding(horizontal=18.dp,vertical=6.dp)) {
        Row { Text(label,Modifier.weight(1f),fontSize=14.sp,fontWeight=strong); Text("${v.roundToInt()}$suffix",color=accent) }
        Slider(value=v,onValueChange={v=it},valueRange=min.toFloat()..max.toFloat(),steps=(max-min)/step-1,
            onValueChangeFinished={set(v.roundToInt())})
    }
}

@Composable private fun OrbitArt(modifier:Modifier) {
    Canvas(modifier) {
        val w=size.width
        val h=size.height
        val c=Offset(w*.807f,h*.49f)
        val r=min(w*.145f,h*.315f)
        drawRect(Brush.linearGradient(listOf(ink,Color(0xff202f58),Color(0xff354d92))))
        repeat(38) { i ->
            val x=w*(.51f+.49f*((i*37)%97)/97)
            val y=h*((i*67)%89)/89
            drawCircle(Color.White.copy(alpha=.22f+i%4*.1f),if(i%6==0) 1.4.dp.toPx() else .6.dp.toPx(),Offset(x,y))
        }
        drawCircle(Brush.radialGradient(listOf(Color(0x504c95ff),Color.Transparent),c,r*1.65f),r*1.65f,c)
        for(i in 1..3) drawCircle(Color(0x4459cbfe),r*(1+i*.23f),c,style=Stroke(1.dp.toPx()))
        drawCircle(Brush.linearGradient(listOf(mint,Color(0xff6d83ff),Color(0xff364994)),c-Offset(r,r),c+Offset(r,r)),r,c)
        rotate(-32f,c) {
            drawOval(Color(0x99a4cbff),c-Offset(r*1.73f,r*.32f),Size(r*3.46f,r*.64f),style=Stroke(1.6.dp.toPx()))
            drawCircle(mint,r*.10f,c+Offset(-r*1.73f,0f))
            drawArc(Color.White,-2f,185f,false,c-Offset(r*1.73f,r*.32f),Size(r*3.46f,r*.64f),style=Stroke(2.dp.toPx()))
        }
        val path=Path()
        repeat(8) { i ->
            val angle=i*PI/4
            val len=if(i%2==0) r*.48f else r*.14f
            val x=c.x+cos(angle).toFloat()*len; val y=c.y+sin(angle).toFloat()*len
            if(i==0) path.moveTo(x,y) else path.lineTo(x,y)
        }
        path.close()
        drawPath(path,Color.White)
    }
}


