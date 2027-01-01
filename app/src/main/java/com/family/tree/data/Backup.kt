package com.family.tree.data

import android.content.Context
import android.net.Uri
import com.family.tree.domain.*
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.*
import java.io.File
import java.util.zip.*
import javax.inject.Inject

fun photoFile(c: Context, name: String) = File(File(c.filesDir, "photos").apply { mkdirs() }, name)
private val safe = Regex("[A-Za-z0-9-]+")

class Backup @Inject constructor(@ApplicationContext private val c: Context, private val repo: Repository) {
    suspend fun exportGedcom(uri: Uri) = withContext(Dispatchers.IO) {
        val text = Gedcom.write(repo.family.first())
        c.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
    }

    suspend fun importGedcom(uri: Uri) = withContext(Dispatchers.IO) {
        val f = Gedcom.read(c.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() })
        require(f.people.isNotEmpty()) // never wipe data for a non-GEDCOM file
        repo.replace(f)
    }

    suspend fun export(uri: Uri) = withContext(Dispatchers.IO) {
        val f = repo.family.first()
        fun <T> array(list: List<T>, fill: JSONObject.(T) -> Unit) = JSONArray(list.map { JSONObject().apply { fill(it) } })
        val json = JSONObject()
            .put("people", array(f.people) {
                put("id", it.id).put("first", it.first).put("last", it.last).put("nick", it.nick).put("male", it.male)
                put("birth", it.birth).put("death", it.death).put("place", it.birthPlace).put("notes", it.notes).put("photo", it.photo) })
            .put("unions", array(f.unions) { put("h", it.husbandId).put("w", it.wifeId).put("date", it.date).put("status", it.status.name) })
            .put("links", array(f.links) { put("p", it.parentId).put("c", it.childId).put("adopted", it.adopted) })
        ZipOutputStream(c.contentResolver.openOutputStream(uri, "wt")!!).use { zip ->
            zip.putNextEntry(ZipEntry("data.json")); zip.write(json.toString().toByteArray())
            f.people.map { it.photo }.filter { it.isNotEmpty() && photoFile(c, it).exists() }.distinct().forEach { name ->
                zip.putNextEntry(ZipEntry("photos/$name")); photoFile(c, name).inputStream().use { it.copyTo(zip) }
            }
        }
    }

    suspend fun import(uri: Uri) = withContext(Dispatchers.IO) {
        val staging = File(c.cacheDir, "family-import-${System.nanoTime()}").apply { mkdirs() }
        val stagedPhotos = File(staging, "photos").apply { mkdirs() }
        var totalBytes = 0L
        try {
            var text: String? = null
            ZipInputStream(c.contentResolver.openInputStream(uri) ?: error("Cannot open archive")).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    require(!entry.isDirectory) { "Directories are not valid archive entries" }
                    when {
                        entry.name == "data.json" -> {
                            val bytes = zip.readBytes()
                            totalBytes += bytes.size
                            require(bytes.size <= 16 * 1024 * 1024) { "Family data is too large" }
                            text = bytes.decodeToString()
                        }
                        entry.name.startsWith("photos/") -> {
                            val name = entry.name.removePrefix("photos/")
                            require(safe.matches(name)) { "Unsafe photo name" }
                            val target = File(stagedPhotos, name)
                            target.outputStream().use { out ->
                                val buffer = ByteArray(8192)
                                while (true) {
                                    val count = zip.read(buffer)
                                    if (count < 0) break
                                    totalBytes += count
                                    require(totalBytes <= 200L * 1024 * 1024) { "Archive exceeds the 200 MB safety limit" }
                                    out.write(buffer, 0, count)
                                }
                            }
                        }
                        else -> error("Unexpected archive entry: ${entry.name}")
                    }
                    require(totalBytes <= 200L * 1024 * 1024) { "Archive exceeds the 200 MB safety limit" }
                    zip.closeEntry()
                }
            }
            val json = JSONObject(requireNotNull(text) { "Missing data.json" })
            fun <T> list(key: String, map: JSONObject.() -> T) = json.getJSONArray(key).let { a ->
                require(a.length() <= 100_000) { "Too many $key records" }
                List(a.length()) { a.getJSONObject(it).map() }
            }
            val family = Family(
                list("people") { Person(getLong("id"), getString("first"), getString("last"), getString("nick"), getBoolean("male"),
                    getString("birth"), getString("death"), getString("place"), getString("notes"),
                    getString("photo").takeIf { it.isEmpty() || safe.matches(it) }.orEmpty()) },
                list("unions") { Union(getLong("h"), getLong("w"), getString("date"), Status.valueOf(getString("status"))) },
                list("links") { ParentChild(getLong("p"), getLong("c"), getBoolean("adopted")) }
            )
            require(family.people.isNotEmpty()) { "Archive contains no people" }
            // Validate and commit the database first; staged photos are only copied after validation.
            repo.replace(family)
            val photoDir = File(c.filesDir, "photos").apply { mkdirs() }
            stagedPhotos.listFiles()?.forEach { staged -> staged.copyTo(File(photoDir, staged.name), overwrite = true) }
        } finally {
            staging.deleteRecursively()
        }
    }
}
