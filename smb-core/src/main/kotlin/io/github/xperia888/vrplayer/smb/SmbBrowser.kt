package io.github.xperia888.vrplayer.smb

import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.protocol.commons.EnumWithValue.EnumUtils

data class SmbEntry(
    val location: SmbLocation,
    val isDirectory: Boolean,
    val size: Long,
    val lastModifiedMillis: Long,
) {
  val name: String
    get() = location.name

  val isVideo: Boolean
    get() = !isDirectory && VideoFiles.isVideo(name)
}

/** Lists folders on a NAS share. All calls block; run them off the main thread. */
class SmbBrowser(private val pool: SmbClientPool) {

  /**
   * Lists [folder] with folders first, then files, each sorted naturally ("ep2" before "ep10").
   * Hidden/system entries are skipped. With [videosOnly], non-video files are dropped.
   */
  fun list(server: NasServer, folder: SmbLocation, videosOnly: Boolean = true): List<SmbEntry> {
    val raw = pool.withShare(server) { share -> share.list(folder.path) }
    return raw.asSequence()
        .filter { it.fileName != "." && it.fileName != ".." }
        .filterNot { it.fileName.startsWith(".") || it.fileName.startsWith("@") } // @eaDir etc.
        .filterNot {
          EnumUtils.isSet(it.fileAttributes, FileAttributes.FILE_ATTRIBUTE_HIDDEN) ||
              EnumUtils.isSet(it.fileAttributes, FileAttributes.FILE_ATTRIBUTE_SYSTEM)
        }
        .map {
          SmbEntry(
              location = folder.child(it.fileName),
              isDirectory = EnumUtils.isSet(it.fileAttributes, FileAttributes.FILE_ATTRIBUTE_DIRECTORY),
              size = it.endOfFile,
              lastModifiedMillis = it.lastWriteTime.toEpochMillis(),
          )
        }
        .filter { it.isDirectory || !videosOnly || it.isVideo }
        .sortedWith(compareBy<SmbEntry> { !it.isDirectory }.then { a, b -> NaturalOrder.compare(a.name, b.name) })
        .toList()
  }

  /** Disk shares visible to [server]'s login (its share field is ignored). */
  fun listShares(server: NasServer): List<String> = pool.listShares(server)

  /** Throws with a readable message if the server/share/credentials don't work. */
  fun testConnection(server: NasServer) {
    pool.invalidate(server)
    pool.withShare(server) { share -> share.list("") }
  }
}

internal object NaturalOrder : Comparator<String> {
  private val chunk = Regex("\\d+|\\D+")

  override fun compare(a: String, b: String): Int {
    val ca = chunk.findAll(a.lowercase()).map { it.value }.toList()
    val cb = chunk.findAll(b.lowercase()).map { it.value }.toList()
    for (i in 0 until minOf(ca.size, cb.size)) {
      val x = ca[i]
      val y = cb[i]
      val cmp =
          if (x[0].isDigit() && y[0].isDigit()) {
            x.trimStart('0').length.compareTo(y.trimStart('0').length).takeIf { it != 0 }
                ?: x.trimStart('0').compareTo(y.trimStart('0'))
          } else x.compareTo(y)
      if (cmp != 0) return cmp
    }
    return ca.size.compareTo(cb.size)
  }
}
