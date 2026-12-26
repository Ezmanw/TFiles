package dev.tfiles.app.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

enum class Kind(val label: String) {
    Folder("Folders"),
    Apk("APKs"),
    Image("Images"),
    Video("Videos"),
    Audio("Audio"),
    Document("Documents"),
    Archive("Archives"),
    Other("Other");

    companion object {
        private val byExtension: Map<String, Kind> = buildMap {
            fun put(kind: Kind, extensions: String) = extensions.split(' ').forEach { put(it, kind) }
            put(Apk, "apk apks xapk apkm")
            put(Image, "jpg jpeg png gif webp heic heif avif bmp svg dng ico")
            put(Video, "mp4 mkv webm mov avi 3gp m4v ts")
            put(Audio, "mp3 m4a aac flac ogg opus wav wma mid amr")
            put(Document, "pdf txt md doc docx xls xlsx csv ppt pptx odt ods odp rtf epub json xml html htm log yml yaml ini conf")
            put(Archive, "zip rar 7z tar gz tgz xz bz2 zst jar")
        }

        fun of(name: String): Kind = byExtension[extensionOf(name)] ?: Other
    }
}

fun extensionOf(name: String): String = name.substringAfterLast('.', "").lowercase(Locale.ROOT)

data class FileItem(
    val path: String,
    val isDir: Boolean,
    val size: Long,
    val modified: Long,
) {
    val name: String = path.substringAfterLast('/')
    val kind: Kind = if (isDir) Kind.Folder else Kind.of(name)
    val isHidden: Boolean get() = name.startsWith('.')

    /** Several APKs packed in one zip, which need unpacking before they can be installed. */
    val isApkBundle: Boolean get() = kind == Kind.Apk && extensionOf(name) != "apk"
}

enum class SortBy(val label: String) { Date("Date"), Name("Name"), Size("Size"), Type("Type") }

data class Sort(val by: SortBy = SortBy.Date, val ascending: Boolean = false) {
    /** What the current direction means, in words. */
    val directionLabel: String
        get() = when (by) {
            SortBy.Date -> if (ascending) "Oldest first" else "Newest first"
            SortBy.Name, SortBy.Type -> if (ascending) "A to Z" else "Z to A"
            SortBy.Size -> if (ascending) "Smallest first" else "Largest first"
        }
}

fun List<FileItem>.arranged(sort: Sort, foldersFirst: Boolean, showHidden: Boolean): List<FileItem> {
    val key: Comparator<FileItem> = when (sort.by) {
        SortBy.Date -> compareBy { it.modified }
        SortBy.Name -> Comparator { a, b -> compareNatural(a.name, b.name) }
        SortBy.Size -> compareBy { it.size }
        SortBy.Type -> compareBy<FileItem> { it.kind }.thenBy { extensionOf(it.name) }
    }
    val directed = if (sort.ascending) key else key.reversed()
    val full = (if (foldersFirst) compareByDescending<FileItem> { it.isDir }.then(directed) else directed)
        .then { a, b -> compareNatural(a.name, b.name) }
    return filter { showHidden || !it.isHidden }.sortedWith(full)
}

/** Compares names so that "file 2" comes before "file 10". */
fun compareNatural(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        if (a[i].isAsciiDigit() && b[j].isAsciiDigit()) {
            val startA = i
            val startB = j
            while (i < a.length && a[i].isAsciiDigit()) i++
            while (j < b.length && b[j].isAsciiDigit()) j++
            val x = a.substring(startA, i).trimStart('0')
            val y = b.substring(startB, j).trimStart('0')
            val order = if (x.length != y.length) x.length.compareTo(y.length) else x.compareTo(y)
            if (order != 0) return order
        } else {
            val order = a[i].lowercaseChar().compareTo(b[j].lowercaseChar())
            if (order != 0) return order
            i++
            j++
        }
    }
    val rest = (a.length - i).compareTo(b.length - j)
    return if (rest != 0) rest else a.compareTo(b)
}

private fun Char.isAsciiDigit() = this in '0'..'9'

private val monthThisYear = DateTimeFormatter.ofPattern("MMMM")
private val monthWithYear = DateTimeFormatter.ofPattern("MMMM yyyy")

/** The heading a file falls under when the list is sorted by date. */
fun dateGroup(modified: Long, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): String {
    val day = Instant.ofEpochMilli(modified).atZone(zone).toLocalDate()
    val age = ChronoUnit.DAYS.between(day, today)
    return when {
        age <= 0 -> "Today"
        age == 1L -> "Yesterday"
        age < 7 -> "Earlier this week"
        day.year == today.year && day.month == today.month -> "Earlier this month"
        day.year == today.year -> day.format(monthThisYear)
        else -> day.format(monthWithYear)
    }
}

fun formatSize(bytes: Long): String {
    if (bytes < 1000) return "$bytes B"
    var value = bytes / 1000.0
    for (unit in listOf("kB", "MB", "GB")) {
        if (value < 999.5) return String.format(Locale.getDefault(), if (value < 10) "%.1f %s" else "%.0f %s", value, unit)
        value /= 1000
    }
    return String.format(Locale.getDefault(), "%.1f TB", value)
}

/** True when [path] is [ancestor] or somewhere below it. */
fun isInside(path: String, ancestor: String): Boolean =
    path == ancestor || path.startsWith(ancestor.trimEnd('/') + "/")
