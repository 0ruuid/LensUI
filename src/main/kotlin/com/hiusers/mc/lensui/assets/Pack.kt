package com.hiusers.mc.lensui.assets

import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.platform.MinecraftTarget
import java.awt.Font
import java.security.MessageDigest
import java.util.HexFormat
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO
import javax.imageio.stream.MemoryCacheImageInputStream
import javax.imageio.stream.MemoryCacheImageOutputStream
import kotlin.math.roundToInt

internal data class Piece(val font: String, val symbol: String, val width: Int, val height: Int, val advance: Int)
internal data class Sprite(val pieces: List<Piece>, val border: Int, val width: Int, val height: Int) {
    fun slices(rect: Rect, zoom: Double): List<Pair<Rect,Piece>> {
        if (border == 0) {
            val columns = (width+239)/240
            return pieces.mapIndexed { i,p ->
                Rect(rect.x+(i%columns)*240*rect.w/width, rect.y+(i/columns)*240*rect.h/height,
                    p.width*rect.w/width,p.height*rect.h/height) to p
            }
        }
        fun cuts(start: Double, length: Double): List<Double> {
            val b = minOf(border * zoom,length / 2)
            return listOf(start,start+b,start+length-b,start+length)
        }
        val x=cuts(rect.x,rect.w); val y=cuts(rect.y,rect.h)
        return pieces.mapIndexedNotNull { i,p ->
            val c=i%3; val r=i/3
            if(x[c]==x[c+1] || y[r]==y[r+1]) null else Rect(x[c],y[r],x[c+1]-x[c],y[r+1]-y[r]) to p
        }
    }
}

internal data class CompiledAsset(val hash: String, val outputs: Map<String,ByteArray>, val sprite: Sprite?, val font: Font?)
internal class ArtCache {
    val files=mutableMapOf<String,CompiledAsset>()
}

private const val ART_FILE_LIMIT = 16 * 1024 * 1024
private const val ART_TOTAL_LIMIT = 32L * 1024 * 1024

internal fun readLegacyArt(folder: File): Map<String, ByteArray> {
    require(folder.isDirectory && !Files.isSymbolicLink(folder.toPath())) { "Invalid art folder: $folder" }
    val files = requireNotNull(folder.listFiles()).filterNot { it.name.startsWith('.') }.sortedBy { it.name }
    require(files.size <= 256 && files.sumOf { it.length() } <= ART_TOTAL_LIMIT) { "art: max 256 files, 32 MiB" }
    var remaining = ART_TOTAL_LIMIT.toInt()
    return files.associate { file ->
        require(!Files.isSymbolicLink(file.toPath()) && file.isFile && file.length() in 1..ART_FILE_LIMIT.toLong()) {
            "Invalid art file: $file"
        }
        val limit = minOf(remaining, ART_FILE_LIMIT)
        val bytes = file.inputStream().use { it.readNBytes(limit + 1) }
        require(bytes.size in 1..limit) { "Invalid art file size: $file" }
        remaining -= bytes.size
        file.name to bytes
    }
}

/** Each image has a private font; adding another image never renumbers existing glyphs. */
internal class Art(files: Map<String, ByteArray>, cache: ArtCache = ArtCache()) {
    constructor(folder: File, cache: ArtCache = ArtCache()) : this(readLegacyArt(folder), cache)

    private val assets=sortedMapOf<String,ByteArray>()
    val fonts=mutableMapOf<String,Font>()
    val sprites=mutableMapOf<String,Sprite>()
    private val prefix="assets/lensui/"
    private val generated=listOf("${prefix}font/","${prefix}textures/generated/")
    private val artworkPaths = mutableSetOf<String>()
    var compiled=0; private set
    init {
        require(files.size <= 1024 && files.values.sumOf { it.size.toLong() } <= ART_TOTAL_LIMIT) {
            "Combined art: max 1024 files, 32 MiB"
        }
        val pattern=Regex("""([a-z][a-z0-9_-]{0,47}(?:[.][a-z][a-z0-9_-]{0,47})?)(?:[.]([1-9][0-9]?))?[.](png|ttf)""")
        var pixels=0L
        val compiledFiles = mutableMapOf<String, CompiledAsset>()
        for ((file, bytes) in files.toSortedMap()) {
            require(bytes.size in 1..ART_FILE_LIMIT) { "Invalid art file size: $file" }
            val (name,edge,ext)=(pattern.matchEntire(file) ?: error("Invalid artwork name: $file")).destructured
            val id=name.replace('.',':')
            require(id != PixelFont.ID || ext != "ttf") { "Reserved font: $id" }
            val hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
            val compiledFile=cache.files[file]?.takeIf { it.hash==hash } ?: run {
                compiled++
                compile(file,bytes,hash,name.replace('.','/'),edge.toIntOrNull() ?: 0,ext)
            }
            compiledFile.sprite?.let { image ->
                require(sprites.put(id,image)==null) { "Duplicate image: $id" }
                pixels+=image.width*image.height
                require(pixels<=16_777_216) { "Art exceeds 16 megapixels" }
            }
            compiledFile.font?.let { require(fonts.put(id, it) == null) { "Duplicate font: $id" } }
            compiledFiles[file] = compiledFile
            for ((path, output) in compiledFile.outputs) {
                require(assets.putIfAbsent(path, output) == null) { "Duplicate resource: $path" }
            }
        }
        cache.files.clear()
        cache.files.putAll(compiledFiles)
        artworkPaths.addAll(assets.keys)
    }
    private fun compile(file:String, bytes:ByteArray, hash:String, id:String, b:Int, ext:String): CompiledAsset {
        val outputs=mutableMapOf<String,ByteArray>()
        if(ext=="ttf") {
            require(b==0 && !id.startsWith("ui/")) { "Invalid font: $id" }
            val font=Font.createFont(Font.TRUETYPE_FONT,bytes.inputStream()).deriveFont(10f)
            outputs["${prefix}font/$id.ttf"]=bytes
            outputs["${prefix}font/$id.json"]="""{"providers":[{"type":"ttf","file":"lensui:$id.ttf","size":10,"oversample":2,"shift":[0,0]},{"type":"reference","id":"minecraft:default"}]}""".toByteArray()
            return CompiledAsset(hash,outputs,null,font)
        }
        val im=MemoryCacheImageInputStream(bytes.inputStream()).use { input ->
            val reader=ImageIO.getImageReadersByFormatName("png").next()
            try {
                reader.input=input
                val max=if(b==0) 960 else 240
                require(reader.getWidth(0) in 1..max && reader.getHeight(0) in 1..max) { "$file: PNG dimensions must be 1..$max" }
                reader.read(0)
            } finally { reader.dispose() }
        }
        require(2*b < minOf(im.width,im.height)) { "Nine-slice border too large: $file" }
        val providers=mutableListOf<String>()
        val parts=mutableListOf<Piece>()
        fun cuts(length:Int) = if(b>0) listOf(0,b,length-b,length) else (0 until length step 240).toList()+length
        val xs=cuts(im.width); val ys=cuts(im.height)
        for (j in 0 until ys.lastIndex) for (i in 0 until xs.lastIndex) {
            val tile=im.getSubimage(xs[i],ys[j],xs[i+1]-xs[i],ys[j+1]-ys[j])
            val w=tile.width; val h=tile.height
            val ink=(w-1 downTo 0).firstOrNull { x-> (0 until h).any { y -> tile.getRGB(x,y) ushr 24 != 0 } }?.plus(1) ?: 0
            val code=(0xe000+parts.size).toChar().toString()
            val path="$id/${parts.size}"
            val buffer=ByteArrayOutputStream()
            MemoryCacheImageOutputStream(buffer).use { check(ImageIO.write(tile,"png",it)) }
            outputs["${prefix}textures/generated/$path.png"]=buffer.toByteArray()
            providers+="""{"type":"bitmap","file":"lensui:generated/$path.png","height":8,"ascent":7,"chars":["$code"]}"""
            parts+=Piece("lensui:ui/$id",code,w,h,(ink*8f/h).roundToInt()+1)
        }
        outputs["${prefix}font/ui/$id.json"]=providers.joinToString(",","{\"providers\":[","]}").toByteArray()
        return CompiledAsset(hash,outputs,Sprite(parts,b,im.width,im.height),null)
    }
    private val metrics = java.awt.font.FontRenderContext(null, false, true)
    private val advances = java.util.concurrent.ConcurrentHashMap<Pair<String,Int>,Int>()
    fun advance(fontId:String?, point:Int): Int {
        val font=fonts[fontId] ?: return vanillaAdvance(point)
        val key=fontId!! to point
        advances[key]?.let { return it }
        if(advances.size>=4096) advances.clear()
        val width=if (font.canDisplay(point)) font.getStringBounds(String(Character.toChars(point)),metrics).width.roundToInt()
            else vanillaAdvance(point)
        return maxOf(1,width).also { advances[key]=it }
    }
    fun validate(screen: TreeScreen) {
        screen.breakpoints.forEach { validate(it.screen) }
        screen.overlays.values.forEach { validate(it.screen) }
        // Keep the engine font out of the shader-only base and other packs. A scoped
        // reload can remove the last reference without leaving a stale font behind.
        if (screen.nodes.any { it.font == PixelFont.ID } && PixelFont.ID !in fonts) {
            fonts[PixelFont.ID] = PixelFont.face
            for ((path, bytes) in PixelFont.files) {
                require(assets.putIfAbsent(path,bytes) == null) { "Reserved font resource: $path" }
                artworkPaths.add(path)
            }
        }
        fun cost(n:Node,viewportHeight:Int?=null): Int {
            val own=when {
                n.type.bitmap -> sprites[n.src]?.pieces?.size ?: 1
                n.flow!=null -> n.flow.maxLines
                n.outline!=null -> 5
                n.type==Kind.SLIDER -> 4
                n.type.control -> 2
                else -> 1
            }
            val repeated=n.repeat?.let { r ->
                val count=repeatCapacity(n,r,viewportHeight)
                count*cost(r.template,viewportHeight)
            } ?: 0
            val scrollbar = if (n.type == Kind.SCROLL && !n.fitContent && n.scrollSpec.scrollbar.width > 0) {
                1 + if (n.scrollSpec.scrollbar.track != null) 1 else 0
            } else 0
            val height=n.viewportHeight(viewportHeight)
            return own+scrollbar+repeated+n.children.sumOf { cost(it,height) }
        }
        for((id,root) in screen.pages) require(cost(root)<=512) { "$id: estimated display budget exceeds 512" }
        for(n in screen.nodes) {
            val declared = n.appearance?.skin
            val skin = declared?.let { binding.matchEntire(it)?.groupValues?.get(1) }
                ?.let { screen.defaults.fields[it] } ?: declared
            if (skin != null && packSkin.matches(skin)) {
                val image = sprites["skin:"+skin.substringAfter(':')]
                require(image != null && image.width == 64 && image.height == 64 && image.border == 0) {
                    "${n.id}: expected 64x64 skin.${skin.substringAfter(':')}.png"
                }
            }
            require(n.font==null || n.font in fonts) { "${n.id}: missing font ${n.font}.ttf" }
            if(n.type.bitmap) {
                if (n.type == Kind.ICON && binding.matches(n.src.orEmpty())) continue
                val sprite=requireNotNull(sprites[n.src]) { "${n.id}: missing image ${n.src}" }
                require((sprite.border>0)==(n.type==Kind.NINE)) { "${n.id}: nine-slice source/type mismatch" }
            }
        }
    }
    fun base(zip: InputStream) {
        ZipInputStream(zip).use { input ->
            while(true) {
                val e=input.nextEntry ?: break
                if(!e.isDirectory && generated.none { e.name.startsWith(it) }) assets[e.name]=input.readBytes()
            }
        }
    }
    fun base(folder: File) {
        folder.walkTopDown().filter { it.isFile && !it.name.startsWith('.') }.forEach { assets[it.relativeTo(folder).invariantSeparatorsPath]=it.readBytes() }
    }
    fun base(snapshot: Map<String, ByteArray>) {
        for ((path, bytes) in snapshot) {
            require(assets.putIfAbsent(path, bytes) == null) { "Base pack conflicts with artwork: $path" }
        }
    }

    fun baseSnapshot(): Map<String, ByteArray> = assets.filterKeys { it !in artworkPaths }

    fun assemblePack(previous: SceneSet) = ClientPack.assemble(assets, previous)

    fun compileShaders(target: MinecraftTarget) = ShaderCompiler(target).compile(assets)
    fun shaderContribution(target: MinecraftTarget = MinecraftTarget.V262) = ShaderContribution.from(assets, target)

    fun publish(out: File): Boolean = stage(out).use { it.commit() }

    fun stage(out: File): StagedPack {
        require("pack.mcmeta" in assets)
        require(assets.size <= 60_000 && assets.values.sumOf { it.size.toLong() } <= 384L * 1024 * 1024) {
            "Combined resource pack: max 60000 files, 384 MiB uncompressed"
        }
        out.parentFile.mkdirs()
        val tmp=Files.createTempFile(out.parentFile.toPath(),"lens-",".zip")
        try {
            ZipOutputStream(Files.newOutputStream(tmp)).use { zip ->
                for((path,bytes) in assets) {
                    zip.putNextEntry(ZipEntry(path).apply { time=0L })
                    zip.write(bytes); zip.closeEntry()
                }
            }
            val changed = !out.isFile || Files.mismatch(tmp, out.toPath()) != -1L
            val digest=MessageDigest.getInstance("SHA-1")
            Files.newInputStream(tmp).use { stream ->
                val buffer=ByteArray(32768)
                while(true) {
                    val count=stream.read(buffer)
                    if(count<0) break
                    digest.update(buffer,0,count)
                }
            }
            return StagedPack(tmp, out.toPath(), changed, HexFormat.of().formatHex(digest.digest()))
        } catch (failure: Throwable) {
            Files.deleteIfExists(tmp)
            throw failure
        } finally {
            assets.clear()
        }
    }
}

/** A prepared archive cannot replace the live pack until server-side validation has succeeded. */
internal class StagedPack(private val temp: java.nio.file.Path, private val target: java.nio.file.Path,
                          private val changed: Boolean, val sha1: String) : AutoCloseable {
    fun commit(): Boolean {
        if (changed) Files.move(temp, target, ATOMIC_MOVE, REPLACE_EXISTING)
        return changed
    }

    override fun close() { Files.deleteIfExists(temp) }
}
