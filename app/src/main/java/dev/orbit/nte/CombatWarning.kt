package dev.orbit.nte

import kotlin.math.*

internal enum class Warning { RED, GOLD }
internal data class Cue(val kind:Warning,val x:Int,val y:Int,val obscured:Boolean=false) {
    // The game doesn't publish range. Project the cue against the usual
    // player position. Avoid delaying close, airborne or unlocated attacks.
    fun delayMs(width:Int):Long {
        if(kind!=Warning.RED || obscured || y !in 175..365) return 0
        val gap=hypot((x-width/2).toDouble(),(y-320).toDouble())
        return if(gap<130) 0 else ((gap-100)*2.6).toLong().coerceIn(75,180)
    }
}

/** Attack telegraphs on the 540-high combat image. Exclude the team, buttons,
 * boss health bar and mini-map. A colored projectile alone is not a warning. */
internal object CombatWarning {
    private fun red(c:Int):Boolean {
        val r=c shr 16 and 255
        val g=c shr 8 and 255
        val b=c and 255
        return r>=168 && r-g>104 && r-b>83 && b<g+72
    }
    private fun gold(c:Int):Boolean {
        val r=c shr 16 and 255
        val g=c shr 8 and 255
        val b=c and 255
        return r>=225 && g in 132..228 && r-g>=22 && g-b>85
    }
    private fun rim(c:Int):Boolean {
        val r=c shr 16 and 255
        val g=c shr 8 and 255
        val b=c and 255
        return r>=237 && g>=183 && r>=g && g-b>=19 && r-b>=32
    }
    private val dx=DoubleArray(24) { cos(it*PI/12) }
    private val dy=DoubleArray(24) { sin(it*PI/12) }

    private fun ring(p:Pixels,x:Int,y:Int,fading:Boolean):Boolean {
        for(radius in 106..238 step 12) {
            val required=if(fading && radius>=178) 10 else 14
            var hits=0
            var quadrants=0
            var separated=0
            for(i in 0..23) {
                for(r in radius-24..radius+24 step 4) {
                    val u=x+(dx[i]*r).roundToInt()
                    val v=y+(dy[i]*r).roundToInt()
                    if(u in 0 until p.w && v in 0 until p.h && rim(p.rgb[v*p.w+u])) {
                        hits++
                        quadrants=quadrants or (1 shl (i/6))
                        val innerX=x+(dx[i]*(r-45)).roundToInt()
                        val innerY=y+(dy[i]*(r-45)).roundToInt()
                        if(!rim(p.rgb[innerY*p.w+innerX])) separated++
                        break
                    }
                }
                if(i+1-hits>24-required) break
            }
            if(hits>=required && quadrants==15 && separated>=hits*2/3) return true
        }
        return false
    }

    private fun star(p:Pixels,x:Int,y:Int):Boolean {
        // A compact white core surrounded by a saturated red halo and bright axes.
        var halo=0
        for(i in 0 until 24 step 2) {
            val c=p.rgb[(y+(dy[i]*12).roundToInt())*p.w+x+(dx[i]*12).roundToInt()]
            if(red(c) && (c shr 8 and 255)<60) halo++
        }
        if(halo<9) return false
        var rays=0
        for(step in intArrayOf(1,-1,p.w,-p.w)) {
            val side=if(abs(step)==1) p.w else 1
            val center=y*p.w+x+step*17
            if((-2..2).any { j ->
                val k=center+j*side
                val c=p.rgb[k]
                (c shr 16 and 255)>225 && (c shr 8 and 255)<170 &&
                    p.at(k%p.w,k/p.w)>max(p.gray[k-7*side],p.gray[k+7*side])+18
            }) rays++
        }
        return rays>=2
    }

    // A bright effect may wash out the intersection. Require a thin beam
    // continuing at the same height on both sides of a bright pink area.
    private fun splitBeam(p:Pixels,y:Int):Boolean {
        if(y !in 100..370) return false
        val w=p.w
        val k=y*w
        var left=0; var right=0; var glare=0
        for(x in 0 until w step 2) {
            val c=p.rgb[k+x]
            if(x in w/3..2*w/3 && (c shr 16 and 255)>218 &&
                (c and 255)>190 && (c shr 8 and 255)>135) glare++
            if(!red(c) || red(p.rgb[k+x-9*w]) || red(p.rgb[k+x+9*w])) continue
            if(x<w/3) left++ else if(x>2*w/3) right++
        }
        return left>=w/48 && right>=w/48 && left+right>=w/10 && glare>=w/24
    }

    fun detect(p:Pixels):Warning?=locate(p)?.kind

    fun locate(p:Pixels):Cue? {
        if(p.h!=540 || p.w<720) return null
        val left=p.w/5
        val right=p.w*4/5
        var seenGold=0
        var seenRed=0
        var warm=0
        var highlights=0
        // Reject ordinary frames on a sparse grid before looking for one-pixel rays.
        for(y in 52..420 step 3) {
            for(x in left..right step 3) {
                val c=p.rgb[y*p.w+x]
                if((c shr 16 and 255)<168) continue
                if(red(c)) seenRed++ else {
                    if(gold(c)) seenGold++
                    if(rim(c)) {
                        warm++
                        if((c shr 8 and 255)>220 && (c and 255)>140) highlights++
                    }
                }
            }
        }
        if(seenRed>=12) {
            var horizontal=0
            var vertical=0
            var cx=0; var cy=0
            val columns=IntArray(p.w)
            for(y in 52..420) {
                var count=0
                for(x in left..right) {
                    if(red(p.rgb[y*p.w+x])) {
                        count++
                        if(++columns[x]>vertical) { vertical=columns[x]; cx=x }
                    }
                }
                if(count>horizontal) { horizontal=count; cy=y }
            }
            // Reject thick rails and scenery. Faded or partly covered axes
            // still have to form narrow peaks at the same x and y.
            if(horizontal>p.w/13 && vertical>=30 && seenRed<=1050) {
                fun faded(i:Int):Boolean {
                    val c=p.rgb[i]
                    val r=c shr 16 and 255
                    return r>=135 && r-(c shr 8 and 255)>76 && r-(c and 255)>59
                }
                fun thin(i:Int,stride:Int)=faded(i) && !faded(i-stride*8) && !faded(i+stride*8)
                if((left..right).count { thin(cy*p.w+it,p.w) }>p.w/7) {
                    // A broad weapon trail can win the raw column vote.
                    // Test other strong columns before discarding the cross.
                    var rows=(52..420).count { thin(it*p.w+cx,1) }
                    if(rows<48) for(x in left..right) {
                        if(columns[x]<30) continue
                        val narrow=(52..420).count { thin(it*p.w+x,1) }
                        if(narrow>rows) { rows=narrow; cx=x }
                    }
                    if(rows>=48) return Cue(Warning.RED,cx,cy)
                }
            }
            if(horizontal>p.w/7 && splitBeam(p,cy)) return Cue(Warning.RED,p.w/2,cy,true)
        }
        if(seenRed in 23..1050) {
            for(y in 52..410 step 3) for(x in left..right step 3) {
                val k=y*p.w+x
                if(p.gray[k]>220 && (p.rgb[k] shr 16 and 255)>234 &&
                    red(p.rgb[k+12]) && star(p,x,y)) return Cue(Warning.RED,x,y)
            }
        }
        // A teammate's red explosion can leave a few yellow streaks. A real
        // cue has a distinct yellow rim, not a predominantly red background.
        // Gold weapons and chains have saturated orange surfaces. The warning
        // circle has a much larger fraction of near-white highlights.
        if(seenGold in 40..2000 && warm>615 && seenRed<warm*2 && highlights*3>warm) {
            // The core may be partially hidden by damage numbers.
            for(y in 70..390 step 12) for(x in left..right step 12) {
                var core=0
                for(j in -12..12 step 4) for(i in -12..12 step 4) {
                    val c=p.rgb[(y+j)*p.w+x+i]
                    if(gold(c) || rim(c)) core++
                }
                if(core>=7 && ring(p,x,y,seenGold<167)) return Cue(Warning.GOLD,x,y)
            }
        }
        return null
    }
}
