package dev.orbit.nte

import kotlin.math.roundToInt

/** Read only whole seconds from the small white "N.n" or "NN.n" skill overlay.
 * The fractional digit is deliberately rounded up by the caller for off-field use.
 */
internal object SkillTimer {
    private val digits=arrayOf(
        intArrayOf(14,17,17,17,17,17,14), intArrayOf(4,12,4,4,4,4,4),
        intArrayOf(14,17,1,2,4,8,31), intArrayOf(31,2,4,14,1,17,14),
        intArrayOf(2,6,10,18,31,2,2), intArrayOf(31,16,16,30,1,17,14),
        intArrayOf(6,8,16,30,17,17,14), intArrayOf(31,1,2,4,4,8,8),
        intArrayOf(14,17,17,14,17,17,14), intArrayOf(14,17,17,15,1,2,12)
    )
    fun seconds(p:Pixels,anchor:Hit):Int? {
        val cx=(p.w*anchor.x).roundToInt()-175
        val cy=(p.h*anchor.y).roundToInt()+97
        if(cx<23 || cy<11 || cx+23>=p.w || cy+11>=p.h) return null
        fun lit(x:Int,y:Int)=p.at(cx+x,cy+y)>=183
        // Project the central strip onto x and separate the tiny decimal point.
        val runs=mutableListOf<IntRange>()
        var start:Int?=null
        for(x in -21..22) {
            if(x<22 && (-8..8).any { lit(x,it) }) {
                if(start==null) start=x
            } else if(start!=null) {
                runs.add(start until x)
                start=null
            }
        }
        val dot=runs.indexOfFirst { r ->
            r.first in -2..6 && r.count() in 1..4 &&
                r.none { x -> (-8..1).any { lit(x,it) } } && r.any { x -> (2..8).any { lit(x,it) } }
        }
        if(dot<1 || dot==runs.lastIndex) return null
        fun digit(r:IntRange):Int? {
            if(r.count() !in 3..10) return null
            val ys=(-9..9).filter { y -> r.any { lit(it,y) } }
            if(ys.isEmpty() || ys.last()-ys.first() !in 9..14) return null
            if(r.count()<=5) return 1
            val bits=IntArray(7)
            for(y in 0..6) for(x in 0..4) {
                val px=r.first+(x*(r.count()-1)/4.0).roundToInt()
                val py=ys.first()+(y*(ys.last()-ys.first())/6.0).roundToInt()
                if(lit(px,py)) bits[y]=bits[y] or (16 shr x)
            }
            fun error(i:Int)=bits.indices.sumOf { (bits[it] xor digits[i][it]).countOneBits() }
            val best=digits.indices.minBy { error(it) }
            return best.takeIf { error(it)<=12 }
        }
        if(digit(runs[dot+1])==null) return null
        val ones=digit(runs[dot-1]) ?: return null
        if(runs[dot].first<=1) return ones
        if(dot<2) return null
        val tens=digit(runs[dot-2]) ?: return null
        return (10*tens+ones).takeIf { it in 10..59 }
    }
}
