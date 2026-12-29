package dev.orbit.nte

import android.content.Context
import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.util.concurrent.Semaphore
import android.content.pm.ApplicationInfo
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/** Session ownership and telemetry live on the main thread, socket and file IO do not. */
internal object Diagnostics {
    data class State(val enabled:Boolean=false,val port:Int=0,val token:String="",val error:String="",val video:Boolean=false)
    val state=MutableStateFlow(State())
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val io by lazy { Executors.newSingleThreadExecutor() }
    @Volatile private var generation=0L
    private var server:DebugHttp?=null
    @Volatile private var frames:DebugFrames?=null
    private val encoder by lazy { Executors.newSingleThreadExecutor() }
    private val slots=Semaphore(2)
    private var frameSeq=0L
    private var lastSample=0L
    private var skipped=0L

    fun video(enabled:Boolean) {
        if(state.value.port==0) return
        state.value=state.value.copy(video=enabled)
        if(!enabled) clearFrames()
    }

    fun clearFrames() {
        frames?.close()
        frames=null
        lastSample=0
    }

    // Called only by ScreenService after it has checked the target window.
    fun wantsPreview(now:Long)=state.value.video && now-lastSample>=200 && slots.availablePermits()>0

    fun sample(px:Pixels,capturedMs:Long,now:Long,priority:Boolean):Long? {
        if(!state.value.video || (!priority && now-lastSample<200)) return null
        if(!slots.tryAcquire()) { skipped++; return null }
        val source=frames ?: DebugFrames().also { frames=it }
        val id=++frameSeq
        lastSample=now
        encoder.execute {
            try {
                if(source.closed) return@execute
                val bitmap=Bitmap.createBitmap(px.rgb,px.w,px.h,Bitmap.Config.ARGB_8888)
                try {
                    val out=ByteArrayOutputStream()
                    if(bitmap.compress(Bitmap.CompressFormat.JPEG,82,out))
                        source.publish(DebugFrame(id,capturedMs,px.w,px.h,out.toByteArray()))
                } finally { bitmap.recycle() }
            } catch(_:RuntimeException) {
                main.post { if(frames===source) skipped++ }
            } finally { slots.release() }
        }
        return id
    }
    private var session=""
    private var seq=0L
    private val events=ArrayDeque<JSONObject>()
    private var latest:JSONObject?=null
    private var scans=0L
    private val expire=Runnable { stop("调试会话已到期，可重新开启") }
    private var credentials:File?=null

    fun cleanup(context:Context) {
        if(!state.value.enabled) {
            val app=context.applicationContext
            io.execute { File(app.cacheDir,"orbit-debug.json").delete() }
        }
    }

    fun enable(context:Context) {
        if(state.value.enabled) return
        val app=context.applicationContext
        val id=++generation
        session=UUID.randomUUID().toString()
        val token=UUID.randomUUID().toString().replace("-","")
        state.value=State(enabled=true)
        val debug=app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE!=0
        val file=if(debug) File(app.cacheDir,"orbit-debug.json") else null
        credentials=file
        io.execute {
            var http:DebugHttp?=null
            try {
                val store=Store(app)
                http=DebugHttp(token,{ path,after ->
                    val task=FutureTask {
                        check(id==generation && state.value.port>0)
                        snapshot(path,after,store)
                    }
                    main.post(task)
                    task.get(1500,TimeUnit.MILLISECONDS).toString()
                },{
                    main.post { if(id==generation) stop("连接中断，请重新开启") }
                },{ if(id==generation) frames else null })
                file?.writeText(JSONObject().put("port",http.port).put("token",token).toString())
                main.post {
                    if(id!=generation) { io.execute { http.close() }; return@post }
                    server=http
                    state.value=State(true,http.port,token)
                    http.start()
                    main.postDelayed(expire,3600000)
                }
            } catch(e:Exception) {
                http?.close()
                main.post { if(id==generation) stop("启动失败 · ${e.javaClass.simpleName}") }
            }
        }
    }

    fun stop(reason:String="") {
        generation++
        clearFrames()
        frameSeq=0
        skipped=0
        main.removeCallbacks(expire)
        state.value=State(error=reason)
        val old=server
        server=null
        val file=credentials
        credentials=null
        io.execute { old?.close(); file?.delete() }
        events.clear()
        seq=0
        scans=0
        latest=null
        session=""
    }

    fun report(message:String,frameId:Long?=null) {
        if(state.value.port==0) return
        add(JSONObject().put("kind","log").put("message",message).put("frameId",frameId))
    }

    fun scan(cmd:Command?,ms:Long,frameId:Long?,capturedMs:Long) {
        if(state.value.port==0) return
        scans++
        val frame=JSONObject().put("timeMs",System.currentTimeMillis()).put("durationMs",ms)
        frame.put("frameId",frameId ?: JSONObject.NULL).put("capturedMs",capturedMs)
        latest=frame
        if(cmd==null) return
        frame.put("action",cmd.action).put("via",cmd.hit.via).put("confidence",cmd.hit.confidence.toDouble())
            .put("x",cmd.hit.x.toDouble()).put("y",cmd.hit.y.toDouble()).put("holdMs",cmd.hold)
            .put("observeOnly",cmd.observeOnly).put("stop",cmd.stop ?: JSONObject.NULL)
        cmd.followUp?.let {
            frame.put("followAfterMs",cmd.followAfterMs).put("followX",it.x.toDouble()).put("followY",it.y.toDouble())
        }
        cmd.dodgeTiming?.let {
            frame.put("cueX",it.cueX).put("cueY",it.cueY).put("obscured",it.obscured)
                .put("plannedMs",it.plannedMs).put("waitedMs",it.waitedMs)
                .put("cachedSprint",it.cachedSprint).put("swapLockMs",it.swapLockMs)
        }
        add(JSONObject().put("kind","candidate").put("scan",frame))
    }

    fun dispatch(age:Long) {
        if(state.value.port!=0) latest?.put("dispatchMs",age)
    }

    private fun add(event:JSONObject) {
        if(events.size>=256) events.removeFirst()
        events.addLast(event.put("seq",++seq).put("timeMs",System.currentTimeMillis()))
    }

    private fun config(c:Config)=JSONObject().put("target",c.pkg).put("selected",JSONArray(c.selected))
        .put("thresholdPercent",c.threshold).put("intervalMs",c.interval).put("preview",c.preview)
        .put("rounds",c.rounds).put("fishRounds",c.fishRounds).put("autoBait",c.autoBait)
        .put("autoDodge",c.autoDodge)
        .put("singleReward",c.singleReward).put("route",c.route).put("combo",JSONArray(c.combo))
        .put("choices",JSONObject(c.choices))

    private fun snapshot(path:String,after:Long,store:Store):JSONObject {
        val all=path=="/v1/snapshot"
        val result=JSONObject().put("apiVersion",1).put("session",session).put("timeMs",System.currentTimeMillis())
        val service=ScreenService.active
        val runner=service?.runner
        if(all || path=="/v1/status") {
            val status=JSONObject().put("running",Live.running.value).put("capture",Live.capture.value)
                .put("accessibility",Live.ready.value).put("message",Live.message.value)
                .put("taskId",runner?.current?.id ?: JSONObject.NULL).put("title",runner?.title ?: JSONObject.NULL)
                .put("round",runner?.round ?: JSONObject.NULL).put("roundLimit",runner?.roundLimit ?: JSONObject.NULL)
                .put("scans",scans).put("lastScan",latest ?: JSONObject.NULL)
            val image=frames?.get()
            status.put("videoEnabled",state.value.video).put("latestFrameId",image?.id ?: JSONObject.NULL)
                .put("latestFrameMs",image?.timeMs ?: JSONObject.NULL).put("framesSkipped",skipped)
            service?.diagnostics(status)
            result.put("status",status)
        }
        if(all || path=="/v1/config") {
            result.put("saved",config(store.load()))
            result.put("active",runner?.let { config(it.config) } ?: JSONObject.NULL)
        }
        if(all || path=="/v1/events") {
            val oldest=events.firstOrNull()?.getLong("seq") ?: (seq+1)
            result.put("cursor",seq).put("gap",after<oldest-1 || after>seq)
                .put("events",JSONArray(events.filter { it.getLong("seq")>after }))
        }
        return result
    }
}
