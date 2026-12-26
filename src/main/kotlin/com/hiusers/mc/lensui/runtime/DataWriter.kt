package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.LensData
import com.hiusers.mc.lensui.core.*
import java.util.function.Consumer

internal class DataWriter(private val updates: SessionUpdates, private val bindings: Bindings,
                          private val validate: () -> Unit) : LensData {
    override fun update(key: String, value: Any) = update(mapOf(key to value))
    override fun update(values: Map<String,*>) {
        validate()
        require(values.keys.none { it in bindings.remote }) { "Replace paged sources using refresh()" }
        updates.add(snapshots(values))
    }
    override fun revision(source: String) = bindings.revision(source)
    private fun edit(name: String, op: RowOp, rows: List<Map<String,*>>) {
        validate()
        val data=snapshots(mapOf(name to rows))
        updates.edit(RowEdit(name,op,data.lists.getValue(name)))
    }
    override fun patchRow(source: String, id: String, fields: Map<String,*>) {
        require("id" !in fields) { "Row IDs are immutable" }
        edit(source,RowOp.PATCH,listOf(fields+("id" to id)))
    }
    override fun removeRow(source: String,id: String) = edit(source,RowOp.REMOVE,listOf(mapOf("id" to id)))
    override fun appendRows(source: String,rows: List<Map<String,*>>) = edit(source,RowOp.APPEND,rows)
    override fun prependRows(source: String,rows: List<Map<String,*>>) = edit(source,RowOp.PREPEND,rows)
    override fun upsertRow(source: String,row: Map<String,*>) = edit(source,RowOp.UPSERT,listOf(row))
    override fun batch(changes: Consumer<LensData>) {
        validate()
        val buffer=SessionUpdates()
        var open=true
        val writer=DataWriter(buffer,bindings) { validate(); check(open) }
        try {
            changes.accept(writer)
            updates.merge(buffer)
        } finally { open=false }
    }
}
