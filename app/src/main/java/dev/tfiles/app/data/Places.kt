package dev.tfiles.app.data

import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager

enum class PlaceIcon { Downloads, Camera, Pictures, Documents, Music, Videos, Phone, SdCard, App, Pin }

data class Place(
    val name: String,
    val path: String,
    val icon: PlaceIcon,
    val free: Long = 0,
    val total: Long = 0,
)

data class Places(val folders: List<Place>, val storage: List<Place>, val apps: List<Place>)

object PlacesLoader {
    fun load(context: Context): Places {
        fun public(name: String, type: String, icon: PlaceIcon) =
            Place(name, Environment.getExternalStoragePublicDirectory(type).path, icon)

        val folders = listOf(
            public("Downloads", Environment.DIRECTORY_DOWNLOADS, PlaceIcon.Downloads),
            public("Camera", Environment.DIRECTORY_DCIM, PlaceIcon.Camera),
            public("Pictures", Environment.DIRECTORY_PICTURES, PlaceIcon.Pictures),
            public("Documents", Environment.DIRECTORY_DOCUMENTS, PlaceIcon.Documents),
            public("Music", Environment.DIRECTORY_MUSIC, PlaceIcon.Music),
            public("Videos", Environment.DIRECTORY_MOVIES, PlaceIcon.Videos),
        )
        val storage = context.getSystemService(StorageManager::class.java).storageVolumes.mapNotNull { volume ->
            val path = volume.directory?.path ?: return@mapNotNull null
            val space = runCatching { StatFs(path) }.getOrNull()
            Place(
                name = if (volume.isPrimary) "Internal storage" else volume.getDescription(context),
                path = path,
                icon = if (volume.isPrimary) PlaceIcon.Phone else PlaceIcon.SdCard,
                free = space?.availableBytes ?: 0,
                total = space?.totalBytes ?: 0,
            )
        }.ifEmpty { listOf(Place("Internal storage", Settings.storageRoot, PlaceIcon.Phone)) }
        val root = Settings.storageRoot
        val apps = listOf(
            Place("App data", "$root/Android/data", PlaceIcon.App),
            Place("Game files (OBB)", "$root/Android/obb", PlaceIcon.App),
        )
        return Places(folders, storage, apps)
    }

    /** What to call [path] in a title: the storage roots have no useful name of their own. */
    fun title(path: String): String = when (path) {
        Settings.storageRoot -> "Internal storage"
        Settings.defaultStartFolder -> "Downloads"
        "/" -> "System root"
        else -> path.substringAfterLast('/')
    }

    /** The folders from the top of the storage down to [path], for the path bar. */
    fun trail(path: String): List<String> {
        val root = Settings.storageRoot
        val top = when {
            isInside(path, root) -> root
            path.startsWith("/storage/") -> path.split('/').take(3).joinToString("/")
            else -> "/"
        }
        val rest = path.removePrefix(top).split('/').filter { it.isNotEmpty() }
        return rest.runningFold(top) { parent, name -> "${parent.trimEnd('/')}/$name" }
    }
}
