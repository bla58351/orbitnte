package dev.orbit.nte

import org.junit.Assert.*
import org.junit.Test

// Add an enemy to a neutral HUD fixture without changing the control icons.
internal fun withBoss(p:Pixels,fill:Int=160):Pixels {
    val a=p.rgb.copyOf()
    val mid=p.w/2
    for(y in 10..40) for(x in mid-185..mid+170) a[y*p.w+x]=0x181818
    for(y in 34..37) for(x in 0 until fill) a[y*p.w+mid-178+x]=0xe22947
    for(y in 15..24) for(x in mid-38..mid+20 step 3) a[y*p.w+x]=0xffffff
    return Pixels(p.w,p.h,a)
}

class EnemyDetectorTest {
    @Test fun compareCounterDigitsOnlyWhenTheFractionIsVisible() {
        val one=listOf("0110","1110","0110","0110","0110","0110")
        val four=listOf("0011","0111","1011","1111","0011","0011")
        val zero=listOf("0110","1001","1001","1001","1001","0110")
        fun read(left:List<String>,right:List<String>,slash:Boolean=true):EnemyDetector.Progress {
            val p=Pixels(1200,540,IntArray(1200*540))
            for(y in 0..11) {
                val base=(193+y)*p.w+90
                for(x in 0..7) {
                    if(left[y/2][x/2]=='1') p.rgb[base+x]=0xe45b93
                    if(right[y/2][x/2]=='1') p.rgb[base+x+19]=0xffffff
                }
                if(slash) p.rgb[base+16-y/3]=0xffffff
            }
            return EnemyDetector.progress(p,126,177)
        }
        assertEquals(EnemyDetector.Progress.UNKNOWN,read(one,one,false))
        assertEquals(EnemyDetector.Progress.ACTIVE,read(zero,four))
        assertEquals(EnemyDetector.Progress.ACTIVE,read(one,four))
        assertEquals(EnemyDetector.Progress.COMPLETE,read(one,one))
        assertEquals(EnemyDetector.Progress.COMPLETE,read(four,four))
    }

    @Test fun bossNeedsRemainingHealthAndName() {
        for(w in listOf(960,1200)) {
            val p=Pixels(w,540,IntArray(w*540))
            assertFalse(EnemyDetector.healthBar(withBoss(p,0)))
            assertTrue(EnemyDetector.healthBar(withBoss(p,10)))
            val bar=withBoss(p)
            assertTrue(EnemyDetector.healthBar(bar))
            bar.rgb.fill(0,0,w*30)
            assertFalse(EnemyDetector.healthBar(bar))
        }
    }

    @Test fun ordinaryHealthNeedsBothLevelAndGauge() {
        val p=Pixels(1200,540,IntArray(1200*540))
        fun stripe(y:Int,width:Int,c:Int) {
            for(x in 0 until width) p.rgb[y*p.w+507+x]=c
        }
        for(y in 157..159) stripe(y,58,0xda3030)
        assertFalse(EnemyDetector.healthBar(p))
        for(y in 162..164) stripe(y,55,0xbdbdbd)
        assertFalse(EnemyDetector.healthBar(p))
        for(y in 145..152) for(x in 520..552 step 3) p.rgb[y*p.w+x]=0xffffff
        assertTrue(EnemyDetector.healthBar(p))
        for(y in 162..164) stripe(y,55,0)
        assertFalse(EnemyDetector.healthBar(p))
        for(y in 162..164) stripe(y,55,0xbdbdbd)
        for(y in 157..159) stripe(y,58,0xe54d8d)
        assertFalse(EnemyDetector.healthBar(p))
    }
}
