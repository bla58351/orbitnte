package dev.orbit.nte

import kotlin.math.*

class Pixels(val w:Int,val h:Int,val rgb:IntArray) {
    val gray by lazy(LazyThreadSafetyMode.NONE) { IntArray(rgb.size) { i ->
        val c=rgb[i]
        ((c shr 16 and 255)*77+(c shr 8 and 255)*150+(c and 255)*29) shr 8
    } }
    fun at(x:Int,y:Int)=gray[y*w+x]
    fun patch(x:Int,y:Int,size:Int):Pixels? {
        val left=x-size/2
        val top=y-size/2
        if(left<0 || top<0 || left+size>w || top+size>h) return null
        return Pixels(size,size,IntArray(size*size){ rgb[(top+it/size)*w+left+it%size] })
    }
}

data class Zone(val l:Float=0f,val t:Float=0f,val r:Float=1f,val b:Float=1f) {
    fun has(x:Float,y:Float)=x in l..r && y in t..b
}
fun area(a:String)=when(a) {
    "跳过" -> Zone(0f,0f,1f,.32f)
    "关闭" -> Zone(.32f,0f,1f,.31f)
    "传送" -> Zone(.46f,.49f)
    "确认跳过" -> Zone(.28f,.36f,.87f,.88f)
    "继续对话" -> Zone(.15f,.61f)
    "抛竿","提竿" -> Zone(.45f,.39f)
    "普攻","技能","终结技","闪避" -> Zone(.44f,.28f)
    "喷泉签到","捞币" -> Zone(.41f,.29f)
    else -> Zone()
}

/** Sparse normalized correlation. Contrast pairs screen out flat regions before the full test. */
class Stamp(private val image:Pixels) {
    private val samples = buildList {
        val dx=max(1,image.w/13)
        val dy=max(1,image.h/13)
        for(y in dy/2 until image.h step dy) for(x in dx/2 until image.w step dx) {
            val i=y*image.w+x
            if((image.rgb[i] ushr 24)>150) add(i)
        }
    }.sortedBy { image.gray[it] }
    private val n=samples.size
    private val mean=samples.map { image.gray[it] }.average()
    private val centered=DoubleArray(n){image.gray[samples[it]]-mean}
    private val variance=centered.sumOf { it*it }
    val valid get() = n>=35 && variance>100*n
    fun find(frame:Pixels,zone:Zone,cutoff:Float,via:String):Hit? {
        if(!valid || image.w>frame.w || image.h>frame.h) return null
        val offset=IntArray(n){samples[it]/image.w*frame.w + samples[it]%image.w}
        val x0=max(0,(frame.w*zone.l).toInt()-image.w/2)
        val y0=max(0,(frame.h*zone.t).toInt()-image.h/2)
        val x1=min(frame.w-image.w,(frame.w*zone.r).toInt()-image.w/2)
        val y1=min(frame.h-image.h,(frame.h*zone.b).toInt()-image.h/2)
        val data=frame.gray
        var best=cutoff.toDouble()
        var result:Hit?=null
        // Search small learned regions pixel by pixel. Thin strokes can vanish at a stride of two.
        val stride=if(min(image.w,image.h)>=25 && (x1-x0)*(y1-y0)>100000) 2 else 1
        fun score(pos:Int):Double {
            var sum=0; var squares=0; var dot=0.0
            for(i in 0 until n) {
                val value=data[pos+offset[i]]
                sum+=value
                squares+=value*value
                dot+=value*centered[i]
            }
            val v=squares-sum.toDouble()*sum/n
            return if(v<n*64) 0.0 else dot/sqrt(v*variance)
        }
        for(y in y0..y1 step stride) for(x in x0..x1 step stride) {
            val pos=y*frame.w+x
            var good=0
            for(k in 0..5) {
                val i=k*n/65
                if(data[pos+offset[n-1-i]]-data[pos+offset[i]]>15) good++
                if(k-good>=1) break
            }
            if(good<5) continue
            val coarse=score(pos)
            if(coarse<best-(if(stride==1) 0.0 else 0.22)) continue
            for(yy in y..min(y+stride-1,y1)) for(xx in x..min(x+stride-1,x1)) {
                val s=if(xx==x && yy==y) coarse else score(yy*frame.w+xx)
                if(s>=best) {
                    best=s
                    result=Hit((xx+image.w*.5f)/frame.w,(yy+image.h*.5f)/frame.h,via,s.toFloat())
                    if(s>.996) return result
                }
            }
        }
        return result
    }
}

object FishingBar {
    data class Steering(val direction:String,val duration:Long)
    fun direction(p:Pixels)=read(p)?.direction
    // Search multiple rows because the mobile HUD can move vertically.
    fun read(p:Pixels):Steering? {
        // The yellow fish and cyan reel at either end use exactly the pointer
        // and target colours. Exclude their rims using the height-scaled HUD.
        val begin=max(p.w/4,p.w/2-p.h*3/8)
        val end=p.w-begin
        var last:String?=null
        for(y in p.h/25..p.h/6 step 2) {
            var first=-1; var final=-1; var green=0
            var pointer=0; var yellow=0
            for(x in begin..end) {
                val c=p.rgb[y*p.w+x]
                val r=c shr 16 and 255; val g=c shr 8 and 255; val b=c and 255
                if(g>=150 && g-r>57 && g+35>b) {
                    if(first<0) first=x
                    final=x; green++
                } else if(r>190 && g>150 && b+47<min(r,g) && abs(r-g)<92) {
                    pointer+=x; yellow++
                }
            }
            if(green<p.w/45 || final-first>p.w/4 || final-first>green*1.6 || yellow !in 2..p.w/35) continue
            val delta=pointer/yellow-(first+final)/2
            val dir=when {
                abs(delta)<=max(4,(final-first)*27/100) -> "保持"
                delta<0 -> "向右"
                else -> "向左"
            }
            // Catch up faster outside the center, but limit time before a reversal can be seen.
            if(dir==last) return Steering(dir,((abs(delta)-(final-first)/6)*8L).coerceIn(105L,450L))
            last=dir
        }
        return null
    }
}

/** Detect the large mobile attack button only with an adjacent, smaller HUD ring.
 * All dimensions are relative to the standardized 540 px high frame. */
object CombatHud {
    private val vectors=Array(24) { i -> Pair(cos(i*PI/12),sin(i*PI/12)) }
    private data class Ring(val x:Int,val y:Int,val r:Int,val confidence:Float)
    private fun ring(p:Pixels,x:Int,y:Int,r:Int):Float {
        var edges=0
        for((i,v) in vectors.withIndex()) {
            val dx=(v.first*r).roundToInt()
            val dy=(v.second*r).roundToInt()
            val ux=v.first.roundToInt()
            val uy=v.second.roundToInt()
            val cx=x+dx
            val cy=y+dy
            val rim=maxOf(p.at(cx,cy),p.at(cx+ux,cy+uy),p.at(cx-ux,cy-uy))
            val surround=maxOf(p.at(cx-5*ux,cy-5*uy),p.at(cx+5*ux,cy+5*uy))
            if(rim>146 && rim-surround>32) edges++
            if(i-edges>=3) return 0f
        }
        return edges/24f
    }
    fun attack(p:Pixels,threshold:Float):Hit? {
        val buttons=mutableListOf<Ring>()
        for(r in 18..52 step 2) {
            val margin=r+6
            for(y in max(margin,p.h*55/100) until p.h-margin step 2)
                for(x in max(margin,p.w*63/100) until p.w-margin step 2) {
                    if(maxOf(p.at(x+r-1,y),p.at(x+r,y),p.at(x+r+1,y))<146 ||
                        maxOf(p.at(x-r-1,y),p.at(x-r,y),p.at(x-r+1,y))<146) continue
                    val q=ring(p,x,y,r)
                    if(q>=max(.875f,threshold)) buttons.add(Ring(x,y,r,q))
                }
        }
        val large=buttons.maxWithOrNull(compareBy<Ring> { it.r }.thenBy { it.confidence }) ?: return null
        if(large.r<30 || large.x<p.w*.72f) return null
        val adjacent=buttons.any {
            val distance=hypot((it.x-large.x).toFloat(),(it.y-large.y).toFloat())
            it.r in (large.r/2)..(large.r-5) && distance>it.r+large.r && distance<large.r*4
        }
        if(!adjacent) return null
        var bright=0
        val half=large.r/2
        for(y in large.y-half..large.y+half) for(x in large.x-half..large.x+half)
            if(p.at(x,y)>188) bright++
        if(bright !in (large.r*large.r/20)..(large.r*large.r/2)) return null
        return Hit(large.x.toFloat()/p.w,large.y.toFloat()/p.h,"战斗按钮组",large.confidence)
    }
}

class DrumSensor {
    private val light=BooleanArray(4)
    private val last=LongArray(4)
    private val locked=arrayOfNulls<Hit>(4)
    fun read(p:Pixels,now:Long,manual:Map<String,Hit>):List<Hit> {
        val hits=mutableListOf<Hit>()
        tracks.forEachIndexed { i,a ->
            // Locate a bright strip around each candidate lane before arming its edge detector.
            val guess=(listOf(.23f,.406f,.594f,.77f)[i]*p.w).toInt()
            if(locked[i]==null && a !in manual) {
                val y=(p.h*.772f).toInt()
                var best=0
                var center=0
                for(x in guess-p.w/16..guess+p.w/16 step 3) {
                    var count=0
                    for(dx in -12..12 step 3) for(dy in -14..14 step 4)
                        if(p.at(x+dx,y+dy)>202) count++
                    if(count>best || count==best && abs(x-guess)<abs(center-guess)) { best=count; center=x }
                }
                if(best>=68) locked[i]=Hit(center.toFloat()/p.w,y.toFloat()/p.h,"鼓道")
            }
            val h=manual[a] ?: locked[i] ?: return@forEachIndexed
            val x=(h.x*p.w).toInt().coerceIn(4,p.w-5)
            val y=(h.y*p.h).toInt().coerceIn(5,p.h-6)
            var sum=0
            for(dx in -3..3) for(dy in -4..4) sum+=p.at(x+dx,y+dy)
            val gray=sum/63
            if(gray>182) light[i]=true
            if(gray<115 && light[i] && now-last[i]>85) {
                hits.add(h)
                light[i]=false
                last[i]=now
            }
        }
        return hits
    }
}

