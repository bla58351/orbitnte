package dev.orbit.nte

import java.io.DataInputStream
import java.io.InputStream
import kotlin.math.*

/** Sparse normalized luminance descriptors. The reference center is only a search prior. */
class MobileAtlas(stream:InputStream) {
    private class Feature(val x:Int,val y:Int,val w:Int,val h:Int,raw:IntArray) {
        val dx=IntArray(192){(((it%16+.5)/16-.5)*w).roundToInt()}
        val dy=IntArray(192){(((it/16+.5)/12-.5)*h).roundToInt()}
        val order=raw.indices.sortedBy { raw[it] }
        val mean=raw.average()
        val dif=DoubleArray(192){ raw[it]-mean }
        val variance=dif.sumOf { it*it }
        val minDelta=max(5,(sqrt(variance/192)*.32).toInt())
    }
    private val features=buildMap {
        DataInputStream(stream.buffered()).use { source ->
            while(source.available()>0) {
                val key=source.readUTF()
                put(key,Feature(source.readUnsignedShort(),source.readUnsignedShort(),
                    source.readUnsignedShort(),source.readUnsignedShort(),IntArray(192){ source.readUnsignedByte() }))
            }
        }
    }

    inner class Frame(val p:Pixels,private val threshold:Float) {
        private val cache=HashMap<String,Hit?>()
        private val blurred by lazy {
            val g=p.gray
            val w=p.w
            val tmp=IntArray(g.size)
            val out=IntArray(g.size)
            for(i in 1 until g.lastIndex) tmp[i]=g[i-1]+g[i]+g[i+1]
            for(i in w until g.size-w) out[i]=(tmp[i-w]+tmp[i]+tmp[i+w])/9
            out
        }

        fun get(key:String,limit:Float=threshold):Hit? {
            if(!cache.containsKey(key)) cache[key]=search(key)
            return cache[key]?.takeIf { it.confidence>=limit }
        }
        fun near(key:String,x:Float,y:Float,rx:Int=12,ry:Int=10,limit:Float=threshold):Hit? =
            search(key,(x*p.w).roundToInt(),(y*p.h).roundToInt(),rx,ry)?.takeIf { it.confidence>=limit }

        private fun search(key:String,x:Int?=null,y:Int?=null,rx:Int=13,ry:Int=10):Hit? {
            val f=features.getValue(key)
            val delta=p.w-1200
            val centers=if(x!=null) listOf(x) else listOf(
                (f.x*p.w/1200.0).roundToInt(),
                f.x+when { f.x<400 -> 0; f.x>800 -> delta; else -> delta/2 }
            ).distinct()
            val cy=y ?: f.y
            val off=IntArray(192){ f.dy[it]*p.w+f.dx[it] }
            val g=blurred
            val marker=key.startsWith("gem")
            var best=.57
            var hit:Hit?=null
            for(cx in centers) for(yy in max(f.h/2+2,cy-ry)..min(p.h-f.h/2-3,cy+ry))
                for(xx in max(f.w/2+2,cx-rx)..min(p.w-f.w/2-3,cx+rx)) {
                    val base=yy*p.w+xx
                    if(marker && !diamond(base)) continue
                    var positive=0
                    for(k in 0..5) {
                        if(g[base+off[f.order[191-k*3]]]-g[base+off[f.order[k*3]]]>f.minDelta) positive++
                    }
                    if(positive<4) continue
                    var dot=0.0; var sum=0; var sq=0
                    for(i in off.indices) {
                        val v=g[base+off[i]]
                        sum+=v; sq+=v*v; dot+=v*f.dif[i]
                    }
                    val variance=sq-sum.toDouble()*sum/192
                    if(variance<max(192*15.0,f.variance*.09)) continue
                    val score=dot/sqrt(variance*f.variance)
                    if(score>best) {
                        best=score
                        hit=Hit(xx.toFloat()/p.w,yy.toFloat()/p.h,"手机图标",score.toFloat())
                        if(score>.994) return hit
                    }
                }
            return hit
        }

        private fun diamond(center:Int):Boolean {
            // Two highlights above the diamond's dark middle distinguish it from
            // horizontal stage lighting, even where both have a high correlation.
            val gray=p.gray
            for(dy in 1..3) {
                val row=center-dy*p.w
                val side=min(gray[row-4],gray[row+4])
                if(side>=175 && side-gray[row]>42) return true
            }
            return false
        }

        // The sprint and jump silhouettes persist across characters. Search the surrounding
        // button area for a visible glyph. Cooldown numerals occupy only the central strip.
        val dodge by lazy { get("dodge",max(.74f,threshold-.09f)) }
        val jump by lazy { get("jump",max(.74f,threshold-.09f)) }
        // Skill and portrait offsets were measured from the upper (jump) icon.
        val combatAnchor get()=jump
        fun sprint(mark:Hit?):Hit? {
            val lower=dodge ?: return null
            val upper=jump ?: return null
            if(lower.y-upper.y<.09f) return null
            return mark?.takeIf { abs(it.y-lower.y)<.045f && abs(it.x-lower.x)<.03f }
                ?: lower.copy(via="下方冲刺键")
        }
        private fun sharp(hit:Hit?):Boolean {
            if(hit==null) return false
            val cx=(hit.x*p.w).roundToInt()
            val cy=(hit.y*p.h).roundToInt()
            var bright=0
            for(y in cy-18..cy+18) for(x in cx-18..cx+18)
                if(p.at(x,y)>205) bright++
            return bright>90
        }
        val hud by lazy { sharp(dodge) && sharp(jump) }
        private val wave by lazy(LazyThreadSafetyMode.NONE) {
            val title=get("enemies",.73f) ?: get("enemiesBright",.79f)
            if(title==null) EnemyDetector.Progress.UNKNOWN
            else EnemyDetector.progress(p,(title.x*p.w).roundToInt(),(title.y*p.h).roundToInt())
        }
        // The counter can briefly stay visible after the last enemy dies.
        val enemyVisible by lazy(LazyThreadSafetyMode.NONE) {
            wave!=EnemyDetector.Progress.COMPLETE &&
                (EnemyDetector.healthBar(p) || wave==EnemyDetector.Progress.ACTIVE && get("exit",.78f)!=null) &&
                get("win",.77f)==null
        }
        fun enemies()=wave==EnemyDetector.Progress.ACTIVE
        fun souvenir():Hit? {
            // The diamond changes scale and contrast with distance. Search only the
            // play area, excluding the minimap, party portraits and skill controls.
            val rx=min(423,p.w/2-125)
            var best:Hit?=null
            for(key in listOf("gem","gemFar","gemNear")) {
                val hit=near(key,.5f,.54f,rx,101,.81f) ?: continue
                if(hit.confidence>.94f) return hit
                if(hit.confidence>(best?.confidence ?: 0f)) best=hit
            }
            return best
        }
        fun glyph(dx:Int,dy:Int,r:Int,minimum:Int,ring:Boolean=false):Hit? {
            val d=combatAnchor ?: return null
            val x=(p.w*d.x).roundToInt()+dx
            val y=(p.h*d.y).roundToInt()+dy
            if(x-r<0 || y-r<0 || x+r>=p.w || y+r>=p.h) return null
            var count=0; var minX=999; var maxX=-999; var top=999; var bottom=-999
            for(j in -r..r) for(i in -r..r) {
                val dist=i*i+j*j
                if(dist>r*r || ring && dist<(r-7)*(r-7)) continue
                if(p.at(x+i,y+j)>194) {
                    count++
                    minX=min(minX,i); maxX=max(maxX,i)
                    top=min(top,j); bottom=max(bottom,j)
                }
            }
            if(count<minimum || count>r*r*2.55 || bottom-top<r || maxX-minX<r) return null
            return Hit((x+(maxX+minX)/2f)/p.w,(y+(top+bottom)/2f)/p.h,"按键轮廓",d.confidence)
        }
        fun attack():Hit? {
            if(!hud) return null
            return get("attackA",.78f) ?: get("attackB",.78f) ?: glyph(-90,43,34,125)
        }
        fun stick():Hit? {
            if(!hud) return null
            val joystick=get("joy",.76f) ?: return null
            return joystick.takeIf { it.x<.33f && it.y>.58f }
        }
        fun team():Hit? = teammates().firstOrNull()?.hit
        internal fun teammates():List<Teammate> {
            val d=combatAnchor ?: return emptyList()
            return partyPortraits(p,(d.x*p.w).roundToInt()+18)
        }
        fun selected(h:Hit):Boolean {
            val x=(h.x*p.w).toInt()
            val y=(h.y*p.h).toInt()
            var pink=0
            for(j in -14..14 step 2) for(i in -52..52 step 3) {
                val c=p.rgb[(y+j)*p.w+x+i]
                val red=c shr 16 and 255
                if(red>154 && red>(c shr 8 and 255)+65 && (c and 255)>80) pink++
            }
            return pink>100
        }
        fun bright(h:Hit,dx:Int=0):Int {
            val x=(h.x*p.w).roundToInt()+dx
            val y=(h.y*p.h).roundToInt()
            if(x<2 || x>=p.w-2) return 0
            return (-2..2).sumOf { p.at(x+it,y) }/5
        }
    }
}

