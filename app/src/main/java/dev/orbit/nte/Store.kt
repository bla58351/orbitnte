package dev.orbit.nte

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

object Live {
    val ready=MutableStateFlow(false)
    val capture=MutableStateFlow(false)
    val running=MutableStateFlow(false)
    val message=MutableStateFlow("尚未开启屏幕共享")
    val history=MutableStateFlow<List<String>>(emptyList())
    val revisions=MutableStateFlow(0)
    fun report(msg:String, record:Boolean=false,frameId:Long?=null) {
        message.value=msg
        if(record) {
            Diagnostics.report(msg,frameId)
            val time=java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.CHINA).format(java.util.Date())
            history.value=(listOf("$time   $msg")+history.value).take(40)
        }
    }
}

class Store(ctx:Context) {
    private val sp=ctx.getSharedPreferences("orbit",Context.MODE_PRIVATE)
    private val root=File(ctx.filesDir,"marks")
    // Never upgrade a quote-only preference into permission to spend 495 shells.
    private fun buyMaxBait()=sp.getBoolean("buyMaxBait",
        sp.getBoolean("autoBait",false) && sp.getBoolean("payMaxBait",false))

    fun load():Config {
        val d=Config()
        return Config(sp.getString("pkg",null) ?: d.pkg,
            sp.getString("plans",null)?.split(',')?.let(::queueIds) ?: d.selected,
            sp.getInt("score",d.threshold), sp.getInt("interval",d.interval),
            sp.getInt("rounds",1),sp.getString("combo",null)?.split(',')?.filter { it in moves }
                ?.takeIf { it.isNotEmpty() } ?: d.combo,
            targets.mapValues { (id,list) -> sp.getString(id,null)?.takeIf { it in list } ?: list.first() },
            sp.getBoolean("preview",false),sp.getBoolean("single",false),sp.getBoolean("route",true),
            sp.getInt("fishRounds",sp.getInt("rounds",1)).coerceIn(fishingRoundsRange),buyMaxBait(),
            sp.getBoolean("autoDodge",false))
    }
    fun save(c:Config) {
        sp.edit {
            putString("pkg",c.pkg).putString("plans",queueIds(c.selected).joinToString(","))
            .putInt("score",c.threshold).putInt("interval",c.interval).putInt("rounds",c.rounds)
            .putBoolean("preview",c.preview).putString("combo",c.combo.joinToString(","))
            .putBoolean("single",c.singleReward).putBoolean("route",c.route)
            .putInt("fishRounds",c.fishRounds).putBoolean("buyMaxBait",c.autoBait)
            .putBoolean("autoDodge",c.autoDodge)
            .remove("autoBait").remove("payMaxBait")
            c.choices.forEach { (id,value) -> putString(id,value) }
        }
        Live.revisions.value++
    }
    fun marks(pkg:String)=File(root,pkg).listFiles().orEmpty().map { it.nameWithoutExtension }
    fun clear(pkg:String,action:String) {
        File(File(root,pkg),"$action.png").delete()
        sp.edit { remove("$pkg:$action") }
        Live.revisions.value++
    }
    fun learn(pkg:String,a:String,p:Pixels,h:Hit):Boolean {
        val x=(p.w*h.x).toInt()
        val y=(p.h*h.y).toInt()
        val side=minOf(54,x*2,y*2,(p.w-x)*2,(p.h-y)*2)
        if(side<12) return false
        val part=p.patch(x,y,side) ?: return false
        if(a !in tracks && !Stamp(part).valid) return false
        val dir=File(root,pkg).apply { mkdirs() }
        val bmp=Bitmap.createBitmap(part.rgb,side,side,Bitmap.Config.ARGB_8888)
        File(dir,"$a.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG,100,it) }
        bmp.recycle()
        sp.edit { putString("$pkg:$a","${h.x},${h.y}") }
        Live.revisions.value++
        return true
    }
    fun read(pkg:String):Map<String,Pair<Hit,Stamp>> = marks(pkg).mapNotNull { name ->
        val coords=sp.getString("$pkg:$name",null)?.split(',') ?: return@mapNotNull null
        val bmp=BitmapFactory.decodeFile(File(File(root,pkg),"$name.png").path) ?: return@mapNotNull null
        val stamp=Stamp(bmp.pixels())
        bmp.recycle()
        name to (Hit(coords[0].toFloat(),coords[1].toFloat(),"标定匹配") to stamp)
    }.toMap()
}

fun Bitmap.pixels():Pixels {
    val data=IntArray(width*height)
    getPixels(data,0,width,0,0,width,height)
    return Pixels(width,height,data)
}
fun now()=SystemClock.elapsedRealtime()

