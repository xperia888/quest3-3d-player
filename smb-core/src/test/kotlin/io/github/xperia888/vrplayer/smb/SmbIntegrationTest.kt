package io.github.xperia888.vrplayer.smb

import java.io.File
import java.security.MessageDigest
import kotlin.random.Random
import org.junit.AfterClass
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * Runs against a real SMB server. Skipped unless SMB_TEST_HOST is set, e.g.:
 * ```
 * SMB_TEST_HOST=127.0.0.1 SMB_TEST_PORT=4445 SMB_TEST_SHARE=video SMB_TEST_USER=tester \
 *   SMB_TEST_PASS=... SMB_TEST_FILE='Movies\Test 3D HSBS.mp4' SMB_TEST_LOCAL=/path/to/same/file \
 *   gradle test
 * ```
 * SMB_TEST_LOCAL is a local copy of SMB_TEST_FILE used to verify the bytes read over SMB.
 */
class SmbIntegrationTest {
  companion object {
    private val env = System.getenv()
    private lateinit var pool: SmbClientPool
    private lateinit var server: NasServer

    @BeforeClass
    @JvmStatic
    fun setUp() {
      assumeTrue("SMB_TEST_HOST not set", env["SMB_TEST_HOST"] != null)
      server =
          NasServer(
              id = "test",
              name = "test",
              host = env.getValue("SMB_TEST_HOST"),
              port = env["SMB_TEST_PORT"]?.toInt() ?: NasServer.DEFAULT_PORT,
              share = env.getValue("SMB_TEST_SHARE"),
              username = env["SMB_TEST_USER"].orEmpty(),
              password = env["SMB_TEST_PASS"].orEmpty(),
          )
      pool = SmbClientPool()
    }

    @AfterClass
    @JvmStatic
    fun tearDown() {
      if (::pool.isInitialized) pool.close()
    }
  }

  private val remotePath get() = env.getValue("SMB_TEST_FILE")
  private val local get() = File(env.getValue("SMB_TEST_LOCAL"))

  @Test
  fun listsShares() {
    val shares = pool.listShares(server)
    assertTrue("shares were $shares", server.share.uppercase() in shares.map { it.uppercase() })
    assertTrue(shares.none { it.endsWith("$") })
  }

  @Test
  fun listsFolderWithVideosOnly() {
    val folder = server.location(remotePath).parent()!!
    val entries = SmbBrowser(pool).list(server, folder)
    assertTrue(entries.any { it.name == local.name && it.isVideo && it.size == local.length() })
    assertTrue(entries.none { !it.isDirectory && !it.isVideo })
  }

  @Test
  fun sequentialReadMatchesLocalFile() {
    SmbFileReader(pool, server, server.location(remotePath), chunkSize = 256 * 1024).use { r ->
      assertEquals(local.length(), r.length)
      val md = MessageDigest.getInstance("SHA-256")
      val buf = ByteArray(37_000) // deliberately not chunk aligned
      var pos = 0L
      while (true) {
        val n = r.read(pos, buf, 0, buf.size)
        if (n < 0) break
        md.update(buf, 0, n)
        pos += n
      }
      assertEquals(local.length(), pos)
      val expected = MessageDigest.getInstance("SHA-256").digest(local.readBytes())
      assertArrayEquals(expected, md.digest())
    }
  }

  @Test
  fun randomSeeksMatchLocalFile() {
    val bytes = local.readBytes()
    val rnd = Random(42)
    SmbFileReader(pool, server, server.location(remotePath), chunkSize = 128 * 1024).use { r ->
      repeat(200) {
        val pos = rnd.nextLong(bytes.size.toLong())
        val want = rnd.nextInt(1, 300_000)
        val buf = ByteArray(want)
        val n = r.read(pos, buf, 0, want)
        assertTrue(n > 0)
        assertArrayEquals(bytes.copyOfRange(pos.toInt(), pos.toInt() + n), buf.copyOf(n))
      }
      assertEquals(-1, r.read(bytes.size.toLong(), ByteArray(1), 0, 1))
    }
  }
}
