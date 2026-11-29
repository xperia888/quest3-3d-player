package io.github.xperia888.vrplayer.smb

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.share.File
import java.io.Closeable
import java.io.IOException
import java.util.EnumSet
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.ThreadFactory

/**
 * Random-access reader for one file on an SMB share, tuned for video streaming.
 *
 * Each SMB read is a network round trip, and players read in small pieces, so the file is fetched
 * in [chunkSize] blocks and the next [prefetchChunks] blocks are requested in parallel ahead of the
 * playhead. That keeps several reads in flight and saturates Wi-Fi for high-bitrate 8K files.
 * Seeking just moves to a different chunk; stale chunks fall out of a small LRU cache.
 */
class SmbFileReader(
    private val pool: SmbClientPool,
    private val server: NasServer,
    val location: SmbLocation,
    private val chunkSize: Int = DEFAULT_CHUNK_SIZE,
    private val prefetchChunks: Int = DEFAULT_PREFETCH_CHUNKS,
) : Closeable {

  @Volatile private var file: File = open()

  /** File size in bytes. */
  val length: Long = file.fileInformation.standardInformation.endOfFile

  private val executor: ExecutorService =
      Executors.newFixedThreadPool(prefetchChunks.coerceAtLeast(1), daemonThreads)
  private val maxCached = prefetchChunks + 4
  private val cache =
      object : LinkedHashMap<Long, Future<ByteArray>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Future<ByteArray>>) =
            size > maxCached
      }

  @Volatile private var closed = false

  /**
   * Reads up to [length] bytes at file offset [position] into [buffer]. Returns the number of bytes
   * read (at least 1), or -1 at end of file. Blocks until data is available.
   */
  fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
    if (closed) throw IOException("Reader closed")
    if (length == 0) return 0
    if (position >= this.length) return -1
    val index = position / chunkSize
    val chunk = await(chunkFuture(index))
    for (i in 1..prefetchChunks) {
      if ((index + i) * chunkSize >= this.length) break
      chunkFuture(index + i)
    }
    val within = (position - index * chunkSize).toInt()
    if (within >= chunk.size) return -1
    val n = minOf(length, chunk.size - within)
    System.arraycopy(chunk, within, buffer, offset, n)
    return n
  }

  override fun close() {
    if (closed) return
    closed = true
    executor.shutdownNow()
    synchronized(cache) { cache.clear() }
    runCatching { file.close() }
  }

  private fun chunkFuture(index: Long): Future<ByteArray> =
      synchronized(cache) {
        cache[index]?.takeUnless { it.isCancelled }
            ?: executor.submit<ByteArray> { loadChunk(index) }.also { cache[index] = it }
      }

  private fun await(future: Future<ByteArray>): ByteArray =
      try {
        future.get()
      } catch (e: ExecutionException) {
        synchronized(cache) { cache.values.remove(future) }
        val cause = e.cause ?: e
        throw cause as? IOException ?: IOException(cause.message, cause)
      } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        throw IOException("Interrupted", e)
      }

  private fun loadChunk(index: Long): ByteArray =
      try {
        readFully(index)
      } catch (e: Exception) {
        if (closed || !SmbClientPool.isConnectionProblem(e)) throw e
        reopen()
        readFully(index)
      }

  private fun readFully(index: Long): ByteArray {
    val start = index * chunkSize
    val size = minOf(chunkSize.toLong(), length - start).toInt()
    val buf = ByteArray(size)
    var done = 0
    val f = file
    // A single SMB read is capped by the server's negotiated MaxReadSize, so loop.
    while (done < size) {
      val r = f.read(buf, start + done, done, size - done)
      if (r <= 0) break
      done += r
    }
    return if (done == size) buf else buf.copyOf(done)
  }

  @Synchronized
  private fun reopen() {
    runCatching { file.close() }
    pool.invalidate(server)
    file = open()
  }

  private fun open(): File =
      pool.withShare(server) { share ->
        share.openFile(
            location.path,
            EnumSet.of(AccessMask.GENERIC_READ),
            null,
            SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OPEN,
            null,
        )
      }

  companion object {
    const val DEFAULT_CHUNK_SIZE = 1024 * 1024
    const val DEFAULT_PREFETCH_CHUNKS = 4

    private val daemonThreads = ThreadFactory { r ->
      Thread(r, "smb-read").apply { isDaemon = true }
    }
  }
}
