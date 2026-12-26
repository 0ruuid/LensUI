package com.hiusers.mc.lensui.core

/** Compare the wire values, not layout doubles. The caller supplies only potentially
 * changed fields. Repeated writes before a flush collapse to their final value. */
internal class MetadataDiff<T>(private val index: (T) -> Int, private val value: (T) -> Any?) {
    private val sent = mutableMapOf<Int,MutableMap<Int,Any?>>()
    private val pending = linkedMapOf<Int,MutableMap<Int,T>>()
    var skipped = 0L; private set
    var fields = 0L; private set
    fun write(id: Int, items: List<T>) {
        val batch=pending.getOrPut(id) { linkedMapOf() }
        for (item in items) if (batch.put(index(item),item)!=null) skipped++
    }
    fun forget(id: Int) { pending.remove(id); sent.remove(id) }
    fun clear() { pending.clear(); sent.clear() }
    fun flush(send: (Int,List<T>) -> Unit) {
        for ((id,items) in pending) {
            val known=sent.getOrPut(id) { hashMapOf() }
            val changes=items.filter { (field,item) ->
                val next=value(item)
                if (field in known && known[field]==next) { skipped++; false }
                else { known[field]=next; fields++; true }
            }
            if (changes.isNotEmpty()) send(id,changes.values.toList())
        }
        pending.clear()
    }
}
