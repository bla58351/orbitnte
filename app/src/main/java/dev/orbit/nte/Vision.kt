package dev.orbit.nte

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.scale
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlin.math.roundToInt

class Vision(private val context:Context) {
    private val mobile=MobileAtlas(context.assets.open("mobile.dat"))
    private val ocr=TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    private val cache=mutableMapOf<String,List<Stamp>>()
    private var learned=emptyMap<String,Pair<Hit,Stamp>>()
    private var drums=DrumSensor()
    private var lastBaitText=-5000L
    private var lastText=-5000L
    private var lastSlow=-5000L
    fun reset(pkg:String) {
        learned=Store(context).read(pkg)
        lastBaitText=-5000L
        lastText=-5000L
        lastSlow=-5000L
        drums=DrumSensor()
    }
    fun close()=ocr.close()
    private fun variants(name:String):List<Stamp> = cache.getOrPut(name) {
        val original=context.assets.open("buttons/$name.png").use { BitmapFactory.decodeStream(it) }
        val sizes=if(name.startsWith("boss")) listOf(.22,.32,.42)
            else if(name.startsWith("event_") || name.startsWith("f4_")) listOf(.50,.4,.61)
            else listOf(.375,.30,.47,.56)
        val result=sizes.map { scale ->
            val b=original.scale((original.width*scale).roundToInt(),(original.height*scale).roundToInt())
            val stamp=Stamp(b.pixels())
            b.recycle()
            stamp
        }.filter { it.valid }
        original.recycle()
        result
    }
    private fun picture(a:String,p:Pixels,min:Float):Hit? {
        val trained=learned[a]
        if(trained!=null) {
            val (center,stamp)=trained
            val zone=Zone(center.x-.09f,center.y-.13f,center.x+.09f,center.y+.13f)
            stamp.find(p,zone,min,"标定匹配")?.let { return it }
        }
        val name=icons[a] ?: return null
        val limit=if(a in listOf("继续对话","关闭","跳过","捞币","喷泉签到")) maxOf(min,.925f) else min
        for(stamp in variants(name)) stamp.find(p,area(a),limit,"图标")?.let { return it }
        return null
    }
    private fun normalize(s:String)=s.filter { it.isLetterOrDigit() || it=='←' || it=='→' }.lowercase()
    private fun readText(bmp:Bitmap,wanted:List<String>,found:MutableMap<String,Hit>) {
        val result=Tasks.await(ocr.process(InputImage.fromBitmap(bmp,0)))
        val lines=result.textBlocks.flatMap { it.lines }
        for(a in wanted) {
            if(a in found) continue
            val keys=labels(a).map { normalize(it) }
            val candidates=lines.mapNotNull { line ->
                val r=line.boundingBox ?: return@mapNotNull null
                val text=normalize(line.text)
                if(text !in keys) return@mapNotNull null
                val x=r.exactCenterX()/bmp.width; val y=r.exactCenterY()/bmp.height
                if(!area(a).has(x,y)) return@mapNotNull null
                Hit(x,y,"文字")
            }
            if(candidates.size==1) found[a]=candidates.first()
        }
    }

    fun analyze(bmp:Bitmap,p:Pixels,runner:Runner,time:Long,guardOnly:Boolean=false):Command? {
        val id=runner.current?.id
        val threshold=runner.config.threshold/100f
        fun trained(action:String):Hit? {
            val (center,stamp)=learned[action] ?: return null
            return stamp.find(p,Zone(center.x-.08f,center.y-.11f,center.x+.08f,center.y+.11f),
                threshold,"标定匹配")
        }
        val frame=mobile.Frame(p,threshold)
        if(runner.mobile.guarding) {
            runner.mobile.react(frame,time,::trained)?.let { return it }
            if(runner.mobile.waitingDodge) return null
        }
        if(guardOnly) return null
        if(id=="fish") {
            return runner.fishing.observe(frame,time,{
                if(frame.noBaitBanner()) true else if(time-lastBaitText<220) false else {
                    lastBaitText=time
                    val result=Tasks.await(ocr.process(InputImage.fromBitmap(bmp,0)))
                    result.textBlocks.any { block -> block.lines.any { line ->
                        val box=line.boundingBox
                        box!=null && box.exactCenterX()/bmp.width in 0.2f..0.8f && isBaitShortage(line.text)
                    } }
                }
            },::trained)
        }
        if(id!="drum") {
            runner.mobile.observe(frame,time,::trained) { wanted ->
                val matches=mutableMapOf<String,Hit>()
                readText(bmp,wanted,matches)
                matches
            }?.let { return it }
            if(runner.mobile.handled) return null
        }
        if(id=="drum") {
            val points=drums.read(p,time,learned.filterKeys { it in tracks }.mapValues { it.value.first })
            if(points.isNotEmpty()) return Command(tracks.first(),points.first(),24,points.drop(1))
            if(time-lastSlow<1500) return null
        }
        val slow=!runner.fast || time-lastSlow>=if(id=="drum") 1500 else 700
        if(slow) lastSlow=time
        // OCR can block the next warning probe for hundreds of milliseconds
        // when the controls are washed out. Let the reaction path handle it.
        val enemyVisible=runner.combat && (!runner.mobile.guarding || frame.hud) && frame.enemyVisible
        val actions=runner.wanted(time).filter { if(it in moves) enemyVisible else slow || it in learned }
        val found=mutableMapOf<String,Hit>()
        val min=runner.config.threshold/100f
        for(a in actions) {
            picture(a,p,min)?.let { found[a]=it }
        }
        if("普攻" in actions && "普攻" !in found && "普攻" !in learned) {
            CombatHud.attack(p,min)?.let { found["普攻"]=it }
        }
        if(slow && time-lastText>=if(runner.fast) 1200L else 350L) {
            val remaining=actions.filter { it !in found }
            if(remaining.isNotEmpty() && (found.isEmpty() || runner.combat || runner.choose(found,time)==null)) {
                readText(bmp,remaining,found)
                lastText=time
            }
        }
        return runner.choose(found,time,enemyVisible)
    }
}

