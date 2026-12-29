package dev.orbit.nte

import kotlin.math.*

internal data class Teammate(val row:Int, val hit:Hit, val before:List<IntArray>)

// The HUD can reorder all three rows after switching. Compare the
// interior only, excluding the HP arc, element badge and transient highlights.
internal fun portrait(p:Pixels,x:Int,row:Int):IntArray {
    val y=102+row*83
    return IntArray(81) { i ->
        val cx=x+(i%9-4)*4
        val cy=y+(i/9-4)*4
        (p.at(cx,cy)+p.at(cx-1,cy)+p.at(cx+1,cy)+p.at(cx,cy-1)+p.at(cx,cy+1))/5
    }
}

internal fun partyPortraits(p:Pixels,center:Int):List<Teammate> {
    if(center<40 || center+40>=p.w || p.h<300) return emptyList()
    val before=(0..2).map { portrait(p,center,it) }
    return (0..2).mapNotNull { row ->
        val y=102+row*83
        var best=0
        var x=center
        // HP drains from the right. Check for a narrow, high-contrast arc
        // near the left end, including teammates with a partially filled bar.
        for(offset in listOf(0,-2,2,-4,4,-6,6,-8,8)) {
            var white=0
            for(i in 0..11) {
                val a=(.62+.32*i/11)*PI
                val dx=cos(a); val dy=sin(a)
                fun sample(r:Int)=p.at(center+offset+(dx*r).roundToInt(),y+(dy*r).roundToInt())
                val peak=(23..30).maxOf { sample(it) }
                if(peak>190 && peak-sample(21)>60 && peak-sample(32)>40) white++
            }
            if(white>best) { best=white; x=center+offset }
            if(best==12) break
        }
        if(best<9) return@mapNotNull null
        val patch=before[row]
        if(patch.max()-patch.min()<45) return@mapNotNull null
        Teammate(row,Hit(x.toFloat()/p.w,y.toFloat()/p.h,"队友血条",best/12f),before)
    }
}

internal class PartyRotation {
    // Identity 0 is the initial active character, 1..3 are initially top to bottom.
    private val rows=intArrayOf(1,2,3)
    var active=0
        private set
    private val last=longArrayOf(0,-1,-1,-1)
    private val readyAt=arrayOfNulls<Long>(4)
    private val castAt=LongArray(4) { -100000L }
    private var visited=1
    private var missingSince:Long?=null
    private var pending:Teammate?=null
    private var sentAt=0L
    private var retryAfter=0L

    fun skillSent(now:Long) {
        castAt[active]=now
        readyAt[active]=null
    }

    fun observeSkill(now:Long,ready:Boolean,seconds:Int?) {
        if(seconds!=null) readyAt[active]=now+(seconds+1)*1000L
        else if(ready && now-castAt[active]>=600) readyAt[active]=now
    }

    private fun priority(id:Int,time:Long)=when {
        readyAt[id]==null -> 1
        readyAt[id]!!<=time -> 0
        else -> 2
    }

    fun choose(candidates:List<Teammate>,now:Long):Teammate? {
        if(pending!=null || now<retryAfter || candidates.isEmpty()) return null
        val fresh=candidates.filter { visited==15 || (visited and (1 shl rows[it.row]))==0 }
        // Don't break a cycle for a brief flash or a dimmed portrait. A smaller
        // team or a downed teammate must not permanently block the remaining rows.
        if(fresh.isEmpty()) {
            if(missingSince==null) missingSince=now
            if(now-missingSince!!<2400) return null
        } else missingSince=null
        val options=fresh.ifEmpty { candidates }
        val next=options.minWith(compareBy<Teammate> { priority(rows[it.row],now) }
            .thenBy { last[rows[it.row]] }.thenBy { rows[it.row] })
        val id=rows[next.row]
        val state=when(priority(id,now)) { 0->"预计就绪"; 1->"待核实"; else->"冷却中" }
        return next.copy(hit=next.hit.copy(via="队友血条 · 第${next.row+1}行 → 角色${id+1} · $state"))
    }

    fun sent(target:Teammate,now:Long) {
        pending=target
        sentAt=now
    }

    private fun similarity(a:IntArray,b:IntArray):Double {
        val ma=a.average()
        val mb=b.average()
        var aa=0.0; var bb=0.0; var ab=0.0
        for(i in a.indices) {
            val x=a[i]-ma; val y=b[i]-mb
            aa+=x*x; bb+=y*y; ab+=x*y
        }
        return if(min(aa,bb)>a.size*36) ab/sqrt(aa*bb) else 0.0
    }

    // The two other teammates retain their relative order. Match them before
    // inserting the outgoing player's identity at the unmatched row.
    fun confirm(now:Long,read:(Int)->IntArray):Boolean {
        val target=pending ?: return true
        val after=rows.indices.map(read)
        val keep=rows.indices.filter { it!=target.row }
        val scores=rows.indices.map { old -> after.map { similarity(target.before[old],it) } }
        val insertion=rows.indices.maxBy { skip ->
            val remaining=rows.indices.filter { it!=skip }
            keep.indices.sumOf { scores[keep[it]][remaining[it]] }
        }
        val survivors=rows.indices.filter { it!=insertion }
        val matches=keep.indices.map { scores[keep[it]][survivors[it]] }
        if(scores[target.row].max()<.80 && matches.min()>.60 && matches.average()>.69) {
            val incoming=rows[target.row]
            val old=rows.copyOf()
            for(i in keep.indices) rows[survivors[i]]=old[keep[i]]
            rows[insertion]=active
            active=incoming
            last[active]=now
            val bit=1 shl active
            if(visited==15 || (visited and bit)!=0) visited=0
            visited=visited or bit
            missingSince=null
            pending=null
            return true
        }
        if(now-sentAt<1200) return false
        pending=null
        retryAfter=now+1000
        return true
    }
}
