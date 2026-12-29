package dev.orbit.nte

import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.*
import android.view.WindowManager.LayoutParams
import android.widget.*
import kotlin.math.abs

@Suppress("DEPRECATION","ClickableViewAccessibility")
class Panel(private val s:ScreenService) {
    private val wm=s.getSystemService(WindowManager::class.java)
    private val dp=s.resources.displayMetrics.density
    private fun px(v:Int)=(v*dp).toInt()
    private val mint=Color.rgb(115,245,207)
    private val ink=Color.rgb(20,33,56)
    private val soft=Color.rgb(49,66,96)
    private val white=Color.WHITE
    private val root=LinearLayout(s).apply { orientation=LinearLayout.VERTICAL }
    private val params=layout(px(50),px(50))
    private var open=false
    private var screen=0
    private var group=Group.Battle
    private var taskOffset=0
    private var block:FrameLayout?=null
    private fun layout(w:Int,h:Int)=LayoutParams(w,h,LayoutParams.TYPE_APPLICATION_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT).apply {
        gravity=Gravity.TOP or Gravity.START
        layoutInDisplayCutoutMode=LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }
    private fun bg(c:Int,r:Int)=GradientDrawable().apply { setColor(c); cornerRadius=px(r).toFloat() }
    init { wm.addView(root,params) }
    private fun dimensions()=Point().also { wm.defaultDisplay.getRealSize(it) }
    fun reposition() {
        params.x=px(3)
        params.y=(dimensions().y*.42f).toInt()
        collapse()
    }
    private fun move() {
        val size=dimensions()
        params.x=params.x.coerceIn(0,maxOf(0,size.x-params.width))
        params.y=params.y.coerceIn(0,maxOf(0,size.y-params.height-px(12)))
        if(root.isAttachedToWindow) wm.updateViewLayout(root,params)
    }
    fun cover(size:Point):RectF? {
        if(root.visibility!=View.VISIBLE) return null
        val p=IntArray(2)
        root.getLocationOnScreen(p)
        return RectF((p[0]-8f)/size.x,(p[1]-8f)/size.y,
            (p[0]+root.width+8f)/size.x,(p[1]+root.height+8f)/size.y)
    }
    private fun drag(v:View,onTap:()->Unit) {
        var x=0f; var y=0f; var l=0; var t=0; var moved=false
        v.setOnTouchListener { _,e ->
            when(e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x=e.rawX; y=e.rawY; l=params.x; t=params.y; moved=false
                }
                MotionEvent.ACTION_MOVE -> {
                    if(abs(e.rawX-x)+abs(e.rawY-y)>px(6)) moved=true
                    if(moved) {
                        params.x=l+(e.rawX-x).toInt()
                        params.y=t+(e.rawY-y).toInt()
                        move()
                    }
                }
                MotionEvent.ACTION_UP -> if(!moved) onTap()
            }
            true
        }
    }
    private fun text(label:String,fg:Int=white,sz:Int=13)=TextView(s).apply {
        text=label
        textSize=sz.toFloat()
        setTextColor(fg)
        gravity=Gravity.CENTER
    }
    private fun LinearLayout.row(vararg items:Pair<String,()->Unit>) {
        val line=LinearLayout(s)
        items.forEachIndexed { i,(label,action) ->
            line.addView(text(label,if(i==0) ink else white).apply {
                background=bg(if(i==0) mint else soft,11)
                setOnClickListener { action() }
            },LinearLayout.LayoutParams(0,px(40),1f).apply { setMargins(px(3),px(3),px(3),px(3)) })
        }
        addView(line)
    }
    fun collapse() { open=false; screen=0; render() }
    fun hide() { root.visibility=View.INVISIBLE }
    fun render() {
        if(!Settings.canDrawOverlays(s)) return
        root.visibility=View.VISIBLE
        root.removeAllViews()
        root.background=bg(ink,if(open) 20 else 25)
        root.setPadding(0,0,0,0)
        if(!open) {
            params.width=px(50); params.height=px(50)
            val running=Live.running.value
            val icon=text(if(running) "Ⅱ" else "✦",mint,24)
            icon.contentDescription=if(running) "暂停并展开" else "展开异环助手"
            root.addView(icon,-1,-1)
            drag(icon) {
                open=true
                if(running) s.pause("已暂停 · "+Live.message.value) else render()
            }
        } else {
            params.width=minOf(px(292),dimensions().x-px(12))
            params.height=minOf(px(if(screen==0) 216 else 284),dimensions().y-px(34))
            root.setPadding(px(9),px(5),px(9),px(10))
            val cfg=s.queueConfig
            val top=text(when(screen) {
                1 -> "标定按钮      ·      返回"
                2 -> "选择任务      ·      返回"
                else -> "✦  异环助手       拖动 / 收起"
            },mint,14)
            root.addView(top,-1,px(37))
            drag(top) { if(screen!=0) { screen=0; render() } else collapse() }
            val scroll=ScrollView(s)
            val body=LinearLayout(s).apply { orientation=LinearLayout.VERTICAL }
            fun saveQueue(c:Config) { Store(s).save(c); s.reset() }
            fun tasks() { screen=2; taskOffset=0; render() }
            if(screen==2) {
                val tabs=LinearLayout(s)
                for(g in listOf(Group.Battle,Group.Play,Group.Daily,Group.Watch)) {
                    val n=cfg.activated(g)
                    tabs.addView(text(g.title+if(n>0) " $n" else "",if(g==group) ink else white,12).apply {
                        background=bg(if(g==group) mint else soft,10)
                        setOnClickListener { group=g; tasks() }
                    },LinearLayout.LayoutParams(0,px(34),1f).apply { setMargins(px(2),0,px(2),0) })
                }
                root.addView(tabs)
                root.addView(text(when {
                    !group.direct -> "日常和常驻可多选，修改会重置进度"
                    cfg.preview -> "点击单项立即预览，不发送手势"
                    else -> "点击立即运行单项，切换任务会重置进度"
                },mint,11),-1,px(24))
            }
            root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
            scroll.addView(body)
            with(body) {
                when(screen) {
                    1 -> {
                        addView(text("暂停后点选图标中心，标定不会触发游戏操作",mint,11))
                        val keys=(s.runner.wanted(now())+s.runner.allActions).distinct()
                        keys.chunked(3).forEach { part ->
                            row(*part.map { a -> a to { screen=0; s.calibrate(a) } }.toTypedArray())
                        }
                    }
                    2 -> {
                        plans.filter { it.group==group }.forEach { p ->
                            val on=p.id in cfg.selected
                            val rounds=if(p.repeat) "   ·   ${cfg.roundsFor(p.id)} 轮" else ""
                            addView(text((if(p.group.direct) "▶  " else if(on) "✓  " else "＋  ")+p.name+rounds,
                                if(on) mint else white).apply {
                                gravity=Gravity.CENTER_VERTICAL or Gravity.START
                                setPadding(px(12),0,px(6),0)
                                background=bg(if(on) Color.rgb(27,78,79) else soft,10)
                                contentDescription=when {
                                    p.group.direct -> (if(cfg.preview) "预览" else "运行")+p.name+rounds
                                    on -> "停用${p.name}"
                                    else -> "激活${p.name}"
                                }
                                setOnClickListener {
                                    if(p.group.direct) {
                                        screen=0
                                        s.start(p)
                                    } else {
                                        taskOffset=scroll.scrollY
                                        saveQueue(cfg.toggled(p.id))
                                    }
                                }
                            },LinearLayout.LayoutParams(-1,px(38)).apply {
                                setMargins(px(2),px(2),px(2),px(2))
                            })
                            if(p.id=="combat") {
                                addView(android.widget.Switch(s).apply {
                                    text="    自动闪避"
                                    setTextColor(white)
                                    isChecked=cfg.autoDodge
                                    setOnCheckedChangeListener { _,value ->
                                        taskOffset=scroll.scrollY
                                        saveQueue(cfg.copy(autoDodge=value))
                                    }
                                },LinearLayout.LayoutParams(-1,px(38)))
                            }
                        }
                        scroll.post { scroll.scrollTo(0,taskOffset) }
                        if(group.direct) return@with
                        val action=when {
                            cfg.selected.isEmpty() -> "请先选任务"
                            cfg.preview -> "开始预览"
                            else -> "运行任务"
                        }
                        root.row(action to {
                            if(cfg.selected.isNotEmpty()) { screen=0; s.start() }
                        }, "清空队列" to { saveQueue(cfg.cleared()) }, "返回" to { screen=0; render() })
                    }
                    else -> {
                        val direct=s.runner.directTask
                        val pick=if(direct!=null) s.runner.done else cfg.selected.isEmpty()
                        val title=if(direct==null && pick) "请选择任务" else s.runner.title
                        addView(text(title,mint,14).apply { maxLines=1 },-1,px(26))
                        addView(text(Live.message.value,white,12).apply { maxLines=2 },-1,px(40))
                        val action=when {
                            cfg.preview -> "开始预览"
                            direct!=null -> "继续任务"
                            else -> "开始队列"
                        }
                        val choose="任务" to { tasks() }
                        val mark="标定" to { screen=1; render() }
                        if(pick) row(choose,mark)
                        else row(action to { s.start(direct) },choose,mark)
                        row("重置" to { s.reset() }, "主页" to {
                            collapse()
                            s.startActivity(Intent(s,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }, "收起" to { collapse() })
                    }
                }
            }
        }
        move()
    }
    fun mark(action:String,done:(Hit?)->Unit) {
        val layer=FrameLayout(s)
        block=layer
        val prompt=text("点击「$action」中心   ·   点这里取消",mint,14).apply {
            background=bg(ink,18)
            setPadding(px(16),0,px(16),0)
            setOnClickListener { done(null) }
        }
        layer.addView(prompt,FrameLayout.LayoutParams(-2,px(42),Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin=px(18)
        })
        layer.setOnTouchListener { _,e ->
            if(e.actionMasked==MotionEvent.ACTION_UP) {
                val d=dimensions()
                done(Hit(e.rawX/d.x,e.rawY/d.y,"手动"))
            }
            true
        }
        wm.addView(layer,layout(-1,-1))
    }
    fun cancelMark() {
        block?.let { runCatching { wm.removeViewImmediate(it) } }
        block=null
    }
    fun dispose() {
        cancelMark()
        runCatching { wm.removeViewImmediate(root) }
    }
}

