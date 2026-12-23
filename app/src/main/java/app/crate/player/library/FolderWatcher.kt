package app.crate.player.library

import android.os.FileObserver
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Hears about it when something in a folder changes. Not about folders inside it, those are watched by themselves. */
interface FolderWatcher {
    /** Starts watching [folder], or starts over when it was watched already. */
    fun watch(folder: File)

    /** Stops watching every folder for which [which] is true. */
    fun stop(which: (path: String) -> Boolean = { true })

    /** Something with this [path] was added, or finished being written, or is [gone]. */
    fun interface Listener {
        fun onChange(path: String, isFolder: Boolean, gone: Boolean)
    }
}

/** Uses inotify, by way of Android. All folders share one connection to it, so having many costs little. */
class InotifyWatcher(private val listener: FolderWatcher.Listener) : FolderWatcher {
    /** Android stops watching when nobody holds on to these. */
    private val watched = ConcurrentHashMap<String, FileObserver>()

    override fun watch(folder: File) {
        // First, because Android gives the same folder the same number, and would then stop the new one.
        watched.remove(folder.path)?.stopWatching()
        watched[folder.path] = Observer(folder).also(FileObserver::startWatching)
    }

    override fun stop(which: (path: String) -> Boolean) {
        watched.keys.filter(which).forEach { watched.remove(it)?.stopWatching() }
    }

    private inner class Observer(private val folder: File) : FileObserver(folder, EVENTS) {
        override fun onEvent(event: Int, name: String?) {
            if (name == null || event and EVENTS == 0) return
            val isFolder = event and IS_FOLDER != 0
            // A new file still has to be written. That it is there says nothing yet.
            if (event and CREATE != 0 && !isFolder) return
            listener.onChange("${folder.path}/$name", isFolder, gone = event and (DELETE or MOVED_FROM) != 0)
        }
    }

    private companion object {
        const val EVENTS = FileObserver.CREATE or FileObserver.CLOSE_WRITE or FileObserver.MOVED_TO or
            FileObserver.MOVED_FROM or FileObserver.DELETE

        /** IN_ISDIR, which Android passes on but has no name for. */
        const val IS_FOLDER = 0x40000000
    }
}
