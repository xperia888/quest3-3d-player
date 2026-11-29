@file:OptIn(UnstableApi::class)

package io.github.xperia888.vrplayer.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import io.github.xperia888.vrplayer.smb.NasServer
import io.github.xperia888.vrplayer.smb.SmbClientPool
import io.github.xperia888.vrplayer.smb.SmbFileReader
import io.github.xperia888.vrplayer.smb.SmbLocation
import java.io.IOException

/**
 * ExoPlayer [DataSource] for `smb://host[:port]/share/path` URIs. Streams straight from the NAS
 * with full seeking; nothing is downloaded first.
 *
 * ExoPlayer reopens its data source on every seek, so the underlying [SmbFileReader] (open file
 * handle + read-ahead cache) is shared through [Factory] and only closed when another file is
 * played or [Factory.release] is called.
 */
class SmbDataSource private constructor(private val factory: Factory) :
    BaseDataSource(/* isNetwork= */ true) {

  private var uri: Uri? = null
  private var reader: SmbFileReader? = null
  private var position = 0L
  private var bytesRemaining = 0L
  private var opened = false

  override fun open(dataSpec: DataSpec): Long {
    uri = dataSpec.uri
    transferInitializing(dataSpec)
    val location =
        try {
          SmbLocation.parse(dataSpec.uri.toString())
        } catch (e: IllegalArgumentException) {
          throw DataSourceException(e, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        }
    val r = factory.readerFor(location)
    reader = r
    if (dataSpec.position > r.length) {
      throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
    }
    position = dataSpec.position
    bytesRemaining =
        if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length
        else r.length - dataSpec.position
    opened = true
    transferStarted(dataSpec)
    return bytesRemaining
  }

  override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
    if (length == 0) return 0
    if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
    val r = reader ?: throw IOException("Not opened")
    val n =
        try {
          r.read(position, buffer, offset, minOf(length.toLong(), bytesRemaining).toInt())
        } catch (e: IOException) {
          throw DataSourceException(e, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        }
    if (n < 0) return C.RESULT_END_OF_INPUT
    position += n
    bytesRemaining -= n
    bytesTransferred(n)
    return n
  }

  override fun getUri(): Uri? = uri

  override fun close() {
    uri = null
    reader = null // owned by the factory
    if (opened) {
      opened = false
      transferEnded()
    }
  }

  /**
   * @param serverFor maps a location to the saved NAS (and its credentials) that serves it.
   */
  class Factory(
      private val pool: SmbClientPool,
      private val serverFor: (SmbLocation) -> NasServer?,
  ) : DataSource.Factory {
    private var current: SmbFileReader? = null

    override fun createDataSource(): DataSource = SmbDataSource(this)

    @Synchronized
    internal fun readerFor(location: SmbLocation): SmbFileReader {
      current?.let { if (it.location == location) return it }
      release()
      val server =
          serverFor(location)
              ?: throw DataSourceException(
                  IOException("No saved NAS for ${location.host}/${location.share}"),
                  PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
              )
      return try {
        SmbFileReader(pool, server, location).also { current = it }
      } catch (e: Exception) {
        val reason =
            if (e.javaClass.simpleName == "SMBApiException" && e.message?.contains("NOT_FOUND") == true)
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
            else PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
        throw DataSourceException(e, reason)
      }
    }

    /** Closes the open file. Call when playback stops. */
    @Synchronized
    fun release() {
      current?.close()
      current = null
    }
  }
}
