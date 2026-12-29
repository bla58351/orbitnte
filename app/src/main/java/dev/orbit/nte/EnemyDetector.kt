package dev.orbit.nte

/** The capture pipeline normalizes landscape frames to 540 px high. */
object EnemyDetector {
    enum class Progress { UNKNOWN, ACTIVE, COMPLETE }

    // At 540p the single-digit progress line starts 36px left and 16px
    // below the title center. The current digit is pink, the total white.
    // Compare their strokes directly so 1/1 and 4/4 both stop the fight
    // even while the victory banner is still scaling into view.
    fun progress(p:Pixels,titleX:Int,titleY:Int):Progress {
        val x=titleX-36
        val y=titleY+16
        if(x<0 || x+31>=p.w || y<0 || y+11>=p.h) return Progress.UNKNOWN
        val current=IntArray(12)
        val total=IntArray(12)
        var ink=0
        var slashRows=0
        var whiteInk=0
        var narrowPair=0
        for(row in 0..11) {
            val start=(y+row)*p.w+x
            for(col in 0..10) {
                val c=p.rgb[start+col]
                val r=c ushr 16 and 255
                val g=c ushr 8 and 255
                if(r>=150 && r-g>=58 && (c and 255)>g+12) {
                    current[row]=current[row] or (1 shl col)
                    ink++
                }
            }
            var inSlash=false
            for(col in 10..31) {
                val c=p.rgb[start+col]
                if(minOf(c ushr 16 and 255,c ushr 8 and 255,c and 255)<=158) {
                    inSlash=false
                    continue
                }
                if(inSlash) continue
                if(col<=17) {
                    slashRows++
                    inSlash=true
                    continue
                }
                total[row]=total[row] or (1 shl col)
                whiteInk++
            }
            // During the first fade-out frame the pink 1 loses its edges
            // before the white 1 does. Compare the two narrow stems as well.
            if(row in 4..10) {
                val left=current[row]
                val right=total[row]
                if(left and 0x78!=0 && left and 0x78==left &&
                    right and (15 shl 19)!=0 && right and (15 shl 19)==right) narrowPair++
            }
        }
        if(slashRows>=8 && narrowPair>=6) return Progress.COMPLETE
        if(ink<15 || slashRows<8 || whiteInk<15) return Progress.UNKNOWN
        // A 1 can fit entirely inside a 4. Check for the extra crossbar
        // before comparing overlaps so 1/4 remains an active objective.
        for(row in 0..11) {
            if(kotlin.math.abs(Integer.bitCount(current[row])-Integer.bitCount(total[row]))>=4)
                return Progress.ACTIVE
        }
        // Narrow digits use less horizontal space than round digits.
        for(dx in 15..21) {
            var overlap=0
            for(row in 0..11) {
                overlap+=Integer.bitCount(current[row] and (total[row] ushr dx))
            }
            if(200*overlap>=76*(ink+whiteInk)) return Progress.COMPLETE
        }
        return Progress.ACTIVE
    }

    private fun red(c:Int):Boolean {
        val r=c ushr 16 and 255
        return r>=145 && r-(c ushr 8 and 255)>=76 && r-(c and 255)>=63
    }

    private fun white(c:Int)= (c ushr 16 and 255)>180 && (c ushr 8 and 255)>180 && (c and 255)>180

    private fun label(p:Pixels,x:Int,y:Int,width:Int,minimum:Int):Boolean {
        var bright=0
        var dark=0
        for(row in y-14..y-4) for(col in x until x+width) {
            val c=p.rgb[row*p.w+col]
            if(white(c)) bright++
            if((c ushr 8 and 255)<130) dark++
        }
        return bright>=minimum && dark>=minimum/3
    }

    private fun boss(p:Pixels):Boolean {
        // The fill shrinks to the left. Check the leading edge, black track
        // and centered name independently, including at low health.
        val mid=p.w/2
        for(y in 33..38) {
            val i=y*p.w+mid-176
            // The last few HP may occupy only the rounded cap. The moving
            // white damage marker on its own is never a live bar.
            val sliver=red(p.rgb[i-2]) && (red(p.rgb[i-3]) || red(p.rgb[i-1]))
            if(!sliver && (!red(p.rgb[i]) || !red(p.rgb[i+3]))) continue
            var outline=0
            for(x in 0..320 step 16) {
                if((p.rgb[i+x-3*p.w] ushr 16 and 255)<125 &&
                    (p.rgb[i+x+3*p.w] ushr 16 and 255)<125) outline++
            }
            if(outline>=16 && label(p,mid-52,y-5,104,65)) return true
        }
        return false
    }

    // A pale secondary gauge runs beneath an ordinary health bar. This
    // rejects short pieces of red scenery and pink attack effects.
    private fun gauge(p:Pixels,start:Int,length:Int):Boolean {
        val minimum=if(length>=48) 6 else 12
        for(dy in 4..6) {
            val i=start+dy*p.w
            var pale=0
            for(j in i until i+52 step 2) {
                val c=p.rgb[j]
                val r=c ushr 16 and 255
                val g=c ushr 8 and 255
                val b=c and 255
                val low=minOf(r,g,b)
                if(low>108 && maxOf(r,g,b)-low<45) pale++
            }
            if(pale>=minimum) return true
        }
        return false
    }

    fun healthBar(p:Pixels):Boolean {
        if(p.h!=540 || p.w<540) return false
        if(boss(p)) return true
        // Sample within a thin red strip, then verify both borders and
        // the level text above the full track, not above the remaining fill.
        val w=p.w
        val a=p.rgb
        for(y in 42..423 step 2) {
            val base=y*w
            var x=58
            while(x<w-112) {
                val i=base+x
                x+=4
                if(!red(a[i]) || !red(a[i+3])) continue
                var start=i
                while(start>base+48 && red(a[start-1])) start--
                var end=i+4
                while(end<base+w-72 && red(a[end])) end++
                x=end-base+1
                val length=end-start
                if(length !in 7..68 || start-base<230 && y<164) continue
                var thin=0
                for(j in start until end) {
                    val g=a[j] ushr 8 and 255
                    val b=a[j] and 255
                    if(g>96 || b>96 || kotlin.math.abs(g-b)>30) continue
                    if(!red(a[j-3*w]) && !red(a[j+3*w]) &&
                        (red(a[j-w]) || red(a[j+w]))) thin++
                }
                if(thin*3>=length*2 && gauge(p,start,length) && label(p,start-base+10,y,40,21)) return true
            }
        }
        return false
    }
}
