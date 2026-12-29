package dev.orbit.nte

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.*
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.provider.Settings
import android.view.WindowManager
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

@Suppress("DEPRECATION")
class ScreenService:Service() {
    companion object {
        var active:ScreenService?=null
            private set
    }
    private val main=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadExecutor()
    private lateinit var vision:Vision
    private lateinit var overlay:Panel
    private val store by lazy { Store(this) }
    private var projection:MediaProjection?=null
    private var display:VirtualDisplay?=null
    private var reader:ImageReader?=null
    private var combatCapture=false
    // Only accessed on the single frame worker. Debug encoding owns a separate pixel array.
    private var captureBitmap:Bitmap?=null
    private var probeBuffer=IntArray(0)
    private var size=Point()
    private var session=0
    private var busy=false
    private var nextScan=0L
    private var nextGuard=0L
    private var lastSeen=0L
    private var validSize=true
    private var sampled=false
    private var binding:String?=null
    private var stopReason="屏幕共享已结束"
    var queueConfig=Config()
        private set
    var runner=Runner(queueConfig)
        private set
    private val callback=object:MediaProjection.Callback() {
        override fun onStop(){ stopSelf() }
        override fun onCapturedContentResize(width:Int,height:Int) {
            resize()
            validSize=kotlin.math.abs(width.toFloat()/height - size.x.toFloat()/size.y)<.035f
            if(!validSize) pause("请重启共享并选择整个屏幕")
        }
    }
    override fun onBind(intent:Intent?)=null
    override fun onCreate() {
        super.onCreate()
        vision=Vision(this)
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(intent?.action=="stop" || intent==null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if(projection!=null) return START_NOT_STICKY
        try {
            val channel=NotificationChannel("screen","屏幕识别",NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
            val stop=PendingIntent.getService(this,0,Intent(this,ScreenService::class.java).setAction("stop"),PendingIntent.FLAG_IMMUTABLE)
            val open=PendingIntent.getActivity(this,1,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
            val note=Notification.Builder(this,"screen").setSmallIcon(R.drawable.orbit)
                .setContentTitle("异环助手 · 正在共享屏幕").setContentText("仅在游戏前台执行任务，可随时结束共享")
                .setContentIntent(open).setOngoing(true)
                .addAction(Notification.Action.Builder(null,"停止共享",stop).build()).build()
            if(Build.VERSION.SDK_INT>=29) startForeground(21,note,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            else startForeground(21,note)
            val permission=requireNotNull(intent.getParcelableExtra<Intent>("token"))
            projection=requireNotNull(getSystemService(MediaProjectionManager::class.java)
                .getMediaProjection(Activity.RESULT_OK,permission))
            projection!!.registerCallback(callback,main)
            overlay=Panel(this)
            resize()
            active=this
            Live.capture.value=true
            reset()
            main.post(watchdog)
        } catch(e:Exception) {
            stopReason="启动失败 · ${e.javaClass.simpleName}，请重新授权"
            stopSelf()
        }
        return START_NOT_STICKY
    }
    private val watchdog=object:Runnable {
        override fun run() {
            if(!Settings.canDrawOverlays(this@ScreenService)) { stopSelf(); return }
            checkGame()
            if(Live.running.value && now()-lastSeen>6500 && !busy) pause("未收到新画面，请检查屏幕共享")
            main.postDelayed(this,550)
        }
    }
    internal fun diagnostics(out:org.json.JSONObject) {
        out.put("busy",busy).put("width",size.x).put("height",size.y)
            .put("validSize",validSize).put("foreground",TouchService.active?.foreground(runner.config.pkg)==true)
            .put("lastFrameAgeMs",if(lastSeen>0) now()-lastSeen else org.json.JSONObject.NULL)
        if(runner.current?.id=="fish") out.put("baitStage",runner.fishing.baitStage)
    }
    fun checkGame() {
        if((Live.running.value || binding!=null) && TouchService.active?.foreground(runner.config.pkg)!=true)
            pause("已离开游戏，任务暂停")
    }
    override fun onConfigurationChanged(newConfig:Configuration) {
        super.onConfigurationChanged(newConfig)
        if(projection!=null) resize()
    }
    private fun resize(combat:Boolean=combatCapture) {
        val s=Point()
        getSystemService(WindowManager::class.java).defaultDisplay.getRealSize(s)
        if(size==s && combatCapture==combat) return
        if(display!=null && size!=s) pause("屏幕尺寸变化，请重新开始")
        combatCapture=combat
        size=s
        sampled=false
        validSize=true
        // Capture at the recognizer's native resolution for reaction mode.
        val scale=minOf(1f,(if(combat) 540f else 810f)/minOf(s.x,s.y))
        val w=(s.x*scale).roundToInt()
        val h=(s.y*scale).roundToInt()
        val dpi=resources.displayMetrics.densityDpi
        val old=reader
        val next=ImageReader.newInstance(w,h,PixelFormat.RGBA_8888,3)
        reader=next
        next.setOnImageAvailableListener({ source ->
            if(source===reader) frame(source)
        },main)
        if(display==null) {
            display=requireNotNull(projection!!.createVirtualDisplay("Orbit",w,h,dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,next.surface,null,main))
        } else {
            display!!.resize(w,h,dpi)
            display!!.surface=next.surface
        }
        old?.close()
        overlay.reposition()
    }

    fun reset() {
        pause("切到异环后，从悬浮窗开始")
        queueConfig=store.load()
        runner=Runner(queueConfig)
        sampled=false
        overlay.render()
    }
    fun pause(msg:String="任务已暂停") {
        Diagnostics.clearFrames()
        session++
        Live.running.value=false
        binding=null
        Live.report(msg,true)
        if(::overlay.isInitialized) {
            overlay.cancelMark()
            overlay.render()
        }
    }
    private fun usable(config:Config=runner.config):Boolean {
        val msg=when {
            !validSize -> "请共享整个屏幕"
            size.x<=size.y -> "请先进入横屏游戏"
            !Live.ready.value -> "请开启无障碍手势服务"
            TouchService.active?.foreground(config.pkg)!=true -> "请切到所选游戏，再启动任务"
            config.selected.isEmpty() -> "请先选择任务"
            else -> return true
        }
        Live.report(msg)
        overlay.render()
        return false
    }
    fun start(task:Plan?=null) {
        val config=task?.let { queueConfig.forTask(it) } ?: queueConfig
        if(!usable(config)) return
        if(runner.done || runner.config!=config) {
            runner=Runner(config)
            sampled=false
        }
        if(combatCapture!=runner.mobile.guarding) resize(runner.mobile.guarding)
        session++
        val pkg=runner.config.pkg
        val pilot=runner.mobile
        worker.execute { pilot.clearProbes(); vision.reset(pkg) }
        lastSeen=now()
        nextScan=now()+400
        nextGuard=nextScan
        Live.running.value=true
        Live.report("扫描中 · "+runner.title,true)
        overlay.collapse()
    }
    fun calibrate(a:String) {
        if(!usable()) return
        if(!sampled) {
            Live.report("请先开始任务并等待自动扫描")
            overlay.render()
            return
        }
        pause("准备标定 · $a")
        binding=a
        overlay.hide()
        nextScan=now()+320
        val ticket=session
        main.postDelayed({ if(session==ticket && binding!=null) pause("标定超时，请重试") },20000)
    }
    private fun frame(source:ImageReader) {
        val image=runCatching { source.acquireLatestImage() }.getOrNull() ?: return
        val time=now()
        lastSeen=time
        if(busy || (!Live.running.value && binding==null)) { image.close(); return }
        val previewFrame=time<nextScan
        val guardOnly=previewFrame && binding==null && runner.mobile.guarding && time>=nextGuard
        if(previewFrame && !guardOnly && (binding!=null || !Diagnostics.wantsPreview(time))) { image.close(); return }
        val capturedMs=System.currentTimeMillis()
        checkGame()
        if(!Live.running.value && binding==null) { image.close(); return }
        val ticket=session
        val job=runner
        val mark=binding
        val cover=overlay.cover(size)
        if(job.mobile.guarding) nextGuard=time+42
        val scratch=guardOnly && !Diagnostics.wantsPreview(time)
        busy=true
        worker.execute {
            try {
                val bmp=image.use { convert(it,cover) }
                val scaled=if(bmp.height==540) bmp else bmp.scale(bmp.width*540/bmp.height,540)
                val px=if(scratch) {
                    val w=scaled.width; val h=scaled.height
                    if(probeBuffer.size!=w*h) probeBuffer=IntArray(w*h)
                    scaled.getPixels(probeBuffer,0,w,0,0,w,h)
                    Pixels(w,h,probeBuffer)
                } else scaled.pixels()
                if(scaled!==bmp) scaled.recycle()
                val cmd=try {
                    if(mark==null && (!previewFrame || guardOnly)) vision.analyze(bmp,px,job,time,guardOnly) else null
                } finally { if(bmp!==captureBitmap) bmp.recycle() }
                main.post {
                    busy=false
                    if(ticket!=session) return@post
                    checkGame()
                    if(ticket!=session) return@post
                    if(previewFrame && cmd==null) {
                        if(!scratch) Diagnostics.sample(px,capturedMs,now(),false)
                        return@post
                    }
                    if(mark!=null) {
                        nextScan=Long.MAX_VALUE
                        overlay.mark(mark) { h ->
                            if(ticket==session) {
                                val ok=h!=null && runCatching { store.learn(job.config.pkg,mark,px,h) }.getOrDefault(false)
                                pause(when {
                                    ok -> "已保存 $mark，开始后重新匹配"
                                    h==null -> "已取消标定"
                                    else -> "图案过于单一，请点按钮图标中心"
                                })
                            }
                        }
                    } else {
                        val frameId=Diagnostics.sample(if(scratch) Pixels(px.w,px.h,px.rgb.copyOf()) else px,
                            capturedMs,now(),cmd!=null)
                        Diagnostics.scan(cmd,now()-time,frameId,capturedMs)
                        sampled=true
                        if(cmd==null) {
                            nextScan=time+when {
                                job.current?.id=="drum" -> 20
                                job.fast -> 82
                                else -> job.config.interval
                            }
                            val hint=if(job.current?.id=="fish") job.fishing.hint else job.mobile.hint
                            Live.report(hint.ifEmpty { "等待 · "+job.wanted(time).take(3).joinToString(" / ") })
                        } else if(now()-time<(if(cmd.followUp!=null) 180 else if(cmd.beforeSend!=null) 500 else 1350))
                            execute(cmd,job,ticket,frameId,time)
                        else Live.report("画面处理超时，重新扫描")
                    }
                }
            } catch(e:Exception) {
                main.post {
                    busy=false
                    if(ticket==session) pause("扫描中断 · ${e.javaClass.simpleName}")
                }
            }
        }
    }
    private fun convert(image:Image,cover:RectF?):Bitmap {
        val plane=image.planes.first()
        val stride=plane.rowStride/plane.pixelStride
        val b=if(image.height==540) {
            val old=captureBitmap
            if(old!=null && old.width==stride && old.height==image.height) old
            else createBitmap(stride,image.height).also { old?.recycle(); captureBitmap=it }
        } else createBitmap(stride,image.height)
        val buffer=plane.buffer
        if(buffer.remaining()>=b.byteCount) b.copyPixelsFromBuffer(buffer)
        else {
            // Some producers omit padding bytes after the final row.
            val padded=java.nio.ByteBuffer.allocate(b.byteCount)
            padded.put(buffer)
            padded.rewind()
            b.copyPixelsFromBuffer(padded)
        }
        // The cropped bitmap can be immutable. Mask the user interface on the mutable buffer first.
        if(cover!=null) Canvas(b).drawRect(cover.left*image.width,cover.top*image.height,
            cover.right*image.width,cover.bottom*image.height,Paint().apply { color=Color.BLACK })
        return if(stride==image.width) b else Bitmap.createBitmap(b,0,0,image.width,image.height).also {
            if(b!==captureBitmap) b.recycle()
        }
    }
    private fun execute(c:Command,job:Runner,ticket:Int,frameId:Long?,capturedAt:Long) {
        c.stop?.let { pause(it); return }
        val access=TouchService.active
        if(access==null || !access.foreground(job.config.pkg)) { pause("游戏不在前台"); return }
        val cover=overlay.cover(size)
        if((listOfNotNull(c.hit,c.dragTo,c.followUp)+c.extra).any { cover?.contains(it.x,it.y)==true }) {
            pause("按钮被遮挡，请拖动悬浮窗"); return
        }
        val info="${c.action} · ${c.hit.via} ${(c.hit.confidence*100).roundToInt()}%"
        if(job.config.preview) {
            Live.report("预览 $info  (${(c.hit.x*size.x).toInt()}, ${(c.hit.y*size.y).toInt()})",true,frameId)
            nextScan=now()+850
            return
        }
        fun complete(ok:Boolean) {
            busy=false
            if(ticket!=session) return
            if(!ok) { pause("手势被取消，已暂停"); return }
            c.onSent?.invoke(now()) ?: job.accepted(c.action,now())
            Live.report(info,true,frameId)
            nextScan=now()+(c.settle ?: when {
                c.action in tracks -> 10
                c.action=="向左" || c.action=="向右" -> 25
                c.action in moves -> maxOf(90,job.config.interval/3)
                else -> job.config.interval
            }.toLong())
            if(job.done) pause(job.title+"，请核对游戏结果")
        }
        if(c.observeOnly) { complete(true); return }
        busy=true
        c.beforeSend?.invoke(now())
        Diagnostics.dispatch(now()-capturedAt)
        access.send(c,size.x,size.y,::complete)
    }
    override fun onDestroy() {
        active=null
        Diagnostics.clearFrames()
        session++
        Live.running.value=false
        Live.capture.value=false
        main.removeCallbacksAndMessages(null)
        if(::overlay.isInitialized) overlay.dispose()
        display?.release()
        reader?.close()
        projection?.unregisterCallback(callback)
        projection?.stop()
        worker.execute { captureBitmap?.recycle(); vision.close() }
        worker.shutdown()
        Live.report(stopReason,true)
        super.onDestroy()
    }
}

