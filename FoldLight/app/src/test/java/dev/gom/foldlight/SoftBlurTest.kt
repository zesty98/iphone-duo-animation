package dev.gom.foldlight

import org.junit.Assert.*
import org.junit.Test

class SoftBlurTest {
    private val white=0xffffffff.toInt()
    private val black=0xff000000.toInt()
    @Test fun bordersAndFlatColors() {
        for (size in listOf(1,2,11,81)) {
            val pixels=IntArray(size*size){0xff9243dc.toInt()}
            val scratch=IntArray(pixels.size)
            for (i in SoftBlur.widths.indices) {
                SoftBlur.filter(pixels,scratch,size,size,i)
                assertTrue(pixels.all{it==0xff9243dc.toInt()})
            }
        }
    }
    @Test fun noChannelLeakAndNoRimWrap() {
        val w=91
        val a=IntArray(w*19){if (it%w<23) 0xffff0000.toInt() else black}
        for (i in 1..5) SoftBlur.filter(a,IntArray(a.size),w,19,i)
        assertTrue(a.all{ (it and 65535)==0 })
        assertEquals(black,a[w-1])
        assertTrue((a[22] ushr 16 and 255) in 115..145)
        assertTrue((a[23] ushr 16 and 255) in 110..140)
    }
    @Test fun symmetricAroundOriginalCenter() {
        val w=155
        val h=101
        val a=IntArray(w*h) { if (it%w in 65..89 && it/w in 32..68) white else black }
        val tmp=IntArray(a.size)
        for (i in 1..5) {
            SoftBlur.filter(a,tmp,w,h,i)
            for (y in 0 until h) for (x in 0 until w) {
                assertEquals(a[y*w+x],a[y*w+(w-1-x)])
                assertEquals(a[y*w+x],a[(h-1-y)*w+x])
            }
        }
    }
    @Test fun progressiveEdgeSoftness() {
        val w=256
        val a=IntArray(w*24) { if(it%w<128) black else white }
        var previous=256
        for (i in 1..5) {
            SoftBlur.filter(a,IntArray(a.size),w,24,i)
            val peak=(1 until w).maxOf { (a[it] and 255)-(a[it-1] and 255) }
            assertTrue(peak<previous)
            previous=peak
        }
        assertTrue(previous<=18)
    }
    @Test fun stableOutputAndOrder() {
        assertEquals(6,SoftBlur.widths.size)
        assertTrue(SoftBlur.widths.toList().zipWithNext().all{it.second>it.first})
        val data=IntArray(233*257) { black or (it*7919 and 0xffffff) }
        val copy=data.copyOf()
        val tmp=IntArray(data.size)
        for (i in 1..5) {
            SoftBlur.filter(data,tmp,233,257,i)
            SoftBlur.filter(copy,tmp,233,257,i)
            assertArrayEquals(data,copy)
        }
    }
}
