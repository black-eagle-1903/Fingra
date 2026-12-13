package io.github.blackeagle1903.fingra.storage

import io.github.blackeagle1903.fingra.model.Document
import io.github.blackeagle1903.fingra.model.Stroke
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/**
 * Compact binary format for a [Document].
 *
 * Layout (big endian, version 1):
 *   int   magic "FNGR"
 *   int   version
 *   float viewScale, viewTx, viewTy
 *   int   strokeCount
 *   per stroke: int color, float width, int pointCount, pointCount * (float x, float y)
 *
 * Bump [VERSION] and keep a reader for old versions when the layout changes.
 */
object DocumentCodec {

    private const val MAGIC = 0x464E4752 // "FNGR"
    private const val VERSION = 1

    fun encode(doc: Document): ByteArray {
        val bytes = ByteArrayOutputStream(64 * 1024)
        DataOutputStream(bytes).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(VERSION)
            out.writeFloat(doc.viewScale)
            out.writeFloat(doc.viewTx)
            out.writeFloat(doc.viewTy)
            out.writeInt(doc.strokes.size)
            for (s in doc.strokes) {
                out.writeInt(s.color)
                out.writeFloat(s.width)
                out.writeInt(s.pointCount)
                for (i in 0 until s.pointCount) {
                    out.writeFloat(s.x(i))
                    out.writeFloat(s.y(i))
                }
            }
        }
        return bytes.toByteArray()
    }

    @Throws(IOException::class)
    fun decode(data: ByteArray): Document {
        val source = ByteArrayInputStream(data)
        val input = DataInputStream(source)
        if (input.readInt() != MAGIC) throw IOException("Not a Fingra note")
        val version = input.readInt()
        if (version != VERSION) throw IOException("Unsupported note version $version")

        val doc = Document()
        doc.viewScale = input.readFloat()
        doc.viewTx = input.readFloat()
        doc.viewTy = input.readFloat()
        val strokeCount = input.readInt()
        if (strokeCount < 0) throw IOException("Corrupt stroke count")
        repeat(strokeCount) {
            val color = input.readInt()
            val width = input.readFloat()
            val pointCount = input.readInt()
            // Each point needs 8 bytes; reject impossible counts before allocating anything.
            if (pointCount < 0 || pointCount.toLong() * 8L > source.available()) {
                throw IOException("Corrupt point count")
            }
            val stroke = Stroke(color, width)
            for (i in 0 until pointCount) stroke.add(input.readFloat(), input.readFloat())
            stroke.trim()
            doc.strokes.add(stroke)
        }
        return doc
    }
}
