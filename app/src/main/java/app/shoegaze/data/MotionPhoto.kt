package app.shoegaze.data

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile

/** Google's Motion Photo format: an ordinary JPEG with a short film after it, and a note inside saying so. */
object MotionPhoto {
    private const val HEAD = "http://ns.adobe.com/xap/1.0/\u0000"

    /** Adds [film] to the end of [photo]. [at] is where in the film the photo was taken, in microseconds. */
    fun join(photo: File, film: File, at: Long) {
        val note = """<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><rdf:Description rdf:about="" xmlns:Camera="http://ns.google.com/photos/1.0/camera/" xmlns:Container="http://ns.google.com/photos/1.0/container/" xmlns:Item="http://ns.google.com/photos/1.0/container/item/" Camera:MotionPhoto="1" Camera:MotionPhotoVersion="1" Camera:MotionPhotoPresentationTimestampUs="$at"><Container:Directory><rdf:Seq><rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="image/jpeg" Item:Semantic="Primary" Item:Length="0" Item:Padding="0"/></rdf:li><rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" Item:Length="${film.length()}" Item:Padding="0"/></rdf:li></rdf:Seq></Container:Directory></rdf:Description></rdf:RDF></x:xmpmeta>"""
        val body = (HEAD + note).toByteArray(); val old = photo.readBytes()
        check(old[0] == 0xFF.toByte() && old[1] == 0xD8.toByte()) { "Not a JPEG" }
        // After the camera's own block, if there is one. Readers expect that first.
        var cut = 2
        while (cut + 4 < old.size && old[cut] == 0xFF.toByte() && (old[cut + 1].toInt() and 255) in 0xE0..0xE1) cut += 2 + ((old[cut + 2].toInt() and 255) shl 8) + (old[cut + 3].toInt() and 255)
        val out = ByteArrayOutputStream(old.size + body.size + 4)
        out.write(old, 0, cut); out.write(0xFF); out.write(0xE1); out.write((body.size + 2) shr 8); out.write((body.size + 2) and 255); out.write(body); out.write(old, cut, old.size - cut)
        photo.outputStream().use { o -> out.writeTo(o); film.inputStream().use { it.copyTo(o) } }
    }

    /** Pulls the film back out, for photos brought in from elsewhere. */
    fun split(photo: File, to: File): Boolean = runCatching {
        val size = RandomAccessFile(photo, "r").use { f ->
            val head = ByteArray(minOf(f.length(), 256 * 1024).toInt()); f.readFully(head)
            val t = String(head, Charsets.ISO_8859_1); if ("MotionPhoto" !in t && "MicroVideo" !in t) return false
            (Regex("Semantic=\"MotionPhoto\"[^>]*?Length=\"(\\d+)\"").find(t) ?: Regex("Length=\"(\\d+)\"[^>]*?Semantic=\"MotionPhoto\"").find(t) ?: Regex("MicroVideoOffset=\"(\\d+)\"").find(t))?.groupValues?.get(1)?.toLong() ?: return false
        }
        if (size <= 0 || size >= photo.length()) return false
        photo.inputStream().use { i -> i.channel.position(photo.length() - size); to.outputStream().use { i.copyTo(it) } }; true
    }.getOrDefault(false)
}
