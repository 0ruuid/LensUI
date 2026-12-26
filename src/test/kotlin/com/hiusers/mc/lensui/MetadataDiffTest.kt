package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.*
import kotlin.test.*

class MetadataDiffTest {
    @Test fun metadataCoalescesAndOnlySendsTranslation() {
        val diff=MetadataDiff<Pair<Int,String>>({it.first},{it.second})
        val frames=mutableListOf<List<Pair<Int,String>>>()
        fun flush()=diff.flush { _,items -> frames+=items }
        diff.write(1,listOf(11 to "x",12 to "scale",16 to "brightness",23 to "name"));flush()
        diff.write(1,listOf(11 to "y",12 to "scale"))
        diff.write(1,listOf(11 to "z"));flush()
        assertEquals(listOf(11 to "z"),frames.last())
        diff.write(1,listOf(11 to "z"));flush()
        assertEquals(2,frames.size)
        diff.forget(1)
        diff.write(1,listOf(11 to "z"));flush()
        assertEquals(3,frames.size)
    }
}
