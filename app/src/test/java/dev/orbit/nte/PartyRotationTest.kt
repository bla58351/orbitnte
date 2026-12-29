package dev.orbit.nte

import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class PartyRotationTest {
    private val portraits=(0..2).map { r -> IntArray(81) { if(it and (1 shl r)==0) 20 else 160 } }
    private val changed=IntArray(81) { if(it and 8==0) 20 else 160 }
    private val all=(0..2).map { Teammate(it,Hit(.89f,.2f+it*.15f,"test"),portraits) }
    private val party=PartyRotation()

    private fun swap(now:Long,available:List<Teammate> = all):Int {
        val t=party.choose(available,now)!!
        party.sent(t,now)
        assertTrue(party.confirm(now+500) { if(it==t.row) changed else portraits[it] })
        return party.active
    }

    @Test fun swapsTrackTheOutgoingPlayerAndRotate() {
        assertEquals(listOf(1,2,3,0,1,2,3,0), (1L..8L).map { swap(it*3000) })
    }

    @Test fun readinessReordersTheNextCycleWithoutStarvingAnyone() {
        party.observeSkill(2500,false,15)
        assertEquals(1,swap(3000))
        party.observeSkill(4000,true,null)
        assertEquals(2,swap(6000))
        party.observeSkill(7000,false,9)
        assertEquals(3,swap(9000))
        assertEquals(1,swap(12000))
        assertEquals(3,swap(15000))
        assertEquals(2,swap(18000))
        assertEquals(0,swap(21000))
    }

    @Test fun dimmedUnchangedPortraitDoesNotAdvance() {
        val choice=party.choose(all,3000)!!
        party.sent(choice,3000)
        assertFalse(party.confirm(3600) { r -> IntArray(81) { portraits[r][it]/2 } })
        assertNull(party.choose(all,3700))
        assertTrue(party.confirm(4400) { portraits[it] })
        assertEquals(0,party.active)
        assertEquals(1,swap(6000))
    }

    @Test fun absentRowsAreSkippedButCanRejoin() {
        assertNull(party.choose(emptyList(),0))
        assertEquals(3,swap(3000,all.takeLast(1)))
        assertNull(party.choose(all.takeLast(1),6000))
        assertEquals(0,swap(9000,all.takeLast(1)))
        assertEquals(1,swap(12000))
    }

    @Test fun selectedRowMayBeReplacedByAnotherBenchedCharacter() {
        party.sent(all[1],0)
        val after=listOf(changed,portraits[0],portraits[2])
        assertTrue(party.confirm(600) { after[it] })
        assertEquals(2,party.active)
        assertEquals(1,party.choose(all,3000)!!.row)
    }

    private val local=File("../.tools/screens")
    private val atlas=MobileAtlas(File("src/main/assets/mobile.dat").inputStream())
    private fun frame(n:Int):MobileAtlas.Frame {
        val data=File(local,"switch$n.gray").readBytes()
        return atlas.Frame(Pixels(1200,540,IntArray(data.size){ (data[it].toInt() and 255)*0x10101 }),.85f)
    }

    @Test fun recordedBossFightPreservesIdentityAcrossTenSwitches() {
        assumeTrue("Optional local battle capture",File(local,"switch237.gray").exists())
        val frames=listOf(112,125,137,151,164,176,188,202,215,229)
        val rows=listOf(0,1,2,0,2,0,1,2,1,0)
        val expected=listOf(1,2,3,1,3,1,2,3,0,1)
        for((i,n) in frames.withIndex()) {
            val target=frame(n).teammates().first { it.row==rows[i] }
            party.sent(target,n*220L)
            val next=frame(n+3)
            assertTrue("confirm $n",party.confirm(n*220L+550) { portrait(next.p,1076,it) })
            assertEquals("identity $n",expected[i],party.active)
        }
    }

    @Test fun recordedSwapsAndCooldowns() {
        assumeTrue("Optional local battle capture",File(local,"switch81.gray").exists())
        assertEquals(listOf(0,1,2),frame(3).teammates().map { it.row })
        assertTrue(frame(17).teammates().any { it.row==1 })
        assertTrue(frame(24).teammates().isEmpty())
        for((n,seconds) in mapOf(3 to null,17 to 15,38 to 10,51 to 1,62 to 5,73 to 10)) {
            val f=frame(n)
            assertEquals("timer at $n",seconds,SkillTimer.seconds(f.p,f.combatAnchor!!))
        }
        for((n,row) in listOf(3 to 1,17 to 2,31 to 2,43 to 2,56 to 2,68 to 2)) {
            val t=frame(n).teammates().first { it.row==row }
            val rotation=PartyRotation()
            rotation.sent(t,0)
            val next=frame(n+3)
            assertTrue("swap at $n",rotation.confirm(550) { portrait(next.p,(next.combatAnchor!!.x*1200).toInt()+18,it) })
            assertEquals(row+1,rotation.active)
        }
    }
}
