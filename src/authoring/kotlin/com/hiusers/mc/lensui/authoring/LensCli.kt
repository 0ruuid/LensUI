package com.hiusers.mc.lensui.authoring

import com.hiusers.mc.lensui.assets.*
import com.hiusers.mc.lensui.core.*
import java.io.File

fun main(args: Array<String>) {
    require(args.size >= 2) { "Expected validate, preview, validate-pack or preview-pack" }
    val input = File(args[1])
    if (args[0] == "validate-pack" || args[0] == "preview-pack") {
        val dependencies = args.getOrNull(2)?.takeIf { it.isNotEmpty() }?.let(::File)
        val id = input.name.removeSuffix(".zip")
        val packages = UiPackages.readForTool(input, dependencies)
        val catalog = compileCatalog(packages)
        val selected = packages.getValue(id).trees.keys
        val examples = packages.getValue(id).examples
        if (selected.isEmpty() && examples.isEmpty()) println("OK $id: asset package, no screens")
        val preview = LensPreview(catalog.art, catalog.artwork::getValue)
        var warnings = 0
        for ((name, tree) in examples) {
            catalog.art.validate(tree)
            println("OK $id:$name (component): ${tree.nodes.size - 1} nodes")
            if (args[0] == "preview-pack")
                warnings += preview.write(tree, File(args[3], "$id/components/$name.html"))
        }
        for (name in selected) {
            val tree = catalog.trees.getValue(name)
            println("OK $name: ${tree.pages.size} pages / ${tree.nodes.size} nodes")
            if (args[0] == "preview-pack") {
                val output = File(args[3], name.replace(':','/') + ".html")
                warnings += preview.write(tree, output)
            }
        }
        if (args[0] == "preview-pack" && args.getOrNull(4).toBoolean()) {
            require(warnings == 0) { "$warnings layout warnings; see HTML reports" }
        }
        return
    }
    when(args[0]) {
        "validate", "preview" -> {
            val folder = args[2].takeIf { it.isNotEmpty() }?.let(::File)
            val art = if (folder == null) Art(emptyMap()) else Art(folder)
            var warnings = 0
            val files=if(input.isDirectory) input.listFiles()!!.filter { it.extension=="json" } else listOf(input)
            require(files.isNotEmpty()) { "No .json files" }
            for(file in files) try {
                val tree=TreeParser.parse(TreeParser.load(file))
                art.validate(tree)
                if (args[0] == "preview") {
                    val output = File(args[3], file.nameWithoutExtension + ".html")
                    warnings += LensPreview(art) { requireNotNull(folder) { "Pass -Part= for bitmap assets" }.resolve(it).readBytes() }.write(tree, output)
                }
                println("OK ${file.name}: ${tree.pages.size} pages / ${tree.nodes.size} nodes")
            } catch(e:Exception) { throw IllegalArgumentException("$file: ${e.message}",e) }
            if (args[0] == "preview" && args[4].toBoolean()) require(warnings == 0) { "$warnings layout warnings; see HTML reports" }
        }
        else -> error("Expected validate or preview")
    }
}
