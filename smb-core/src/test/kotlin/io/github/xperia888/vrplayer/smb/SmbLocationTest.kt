package io.github.xperia888.vrplayer.smb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SmbLocationTest {
  @Test
  fun roundTripsUnicodeAndSpaces() {
    val loc = SmbLocation("nas.local", "video", "3D Movies\\電影 (2024)\\a+b #1.mkv")
    val uri = loc.toUri()
    assertEquals(loc, SmbLocation.parse(uri))
  }

  @Test
  fun parsesPortAndRoot() {
    val loc = SmbLocation.parse("smb://192.168.1.10:4455/media")
    assertEquals("192.168.1.10", loc.host)
    assertEquals(4455, loc.port)
    assertEquals("media", loc.share)
    assertEquals("", loc.path)
    assertEquals("smb://192.168.1.10:4455/media", loc.toUri())
  }

  @Test
  fun navigation() {
    val root = SmbLocation("nas", "video")
    val ep = root.child("Shows").child("ep1.mp4")
    assertEquals("Shows\\ep1.mp4", ep.path)
    assertEquals("ep1.mp4", ep.name)
    assertEquals(root.child("Shows"), ep.parent())
    assertEquals(root, ep.parent()?.parent())
    assertNull(root.parent())
    assertEquals("a\\b", SmbLocation.normalizePath("/a//b/"))
  }

  @Test
  fun naturalSort() {
    val sorted = listOf("ep10", "ep2", "Ep1", "ep02b").sortedWith(NaturalOrder)
    assertEquals(listOf("Ep1", "ep2", "ep02b", "ep10"), sorted)
  }
}

class NetworkScannerTest {
  @Test
  fun subnetHostsSkipsNetworkAndBroadcast() {
    val hosts = NetworkScanner.subnetHosts("192.168.1.37", 24)
    assertEquals(254, hosts.size)
    assertEquals("192.168.1.1", hosts.first())
    assertEquals("192.168.1.254", hosts.last())
  }

  @Test
  fun largeSubnetsAreNarrowedToSlash24() {
    val hosts = NetworkScanner.subnetHosts("10.20.30.40", 16)
    assertEquals(254, hosts.size)
    assertEquals("10.20.30.1", hosts.first())
  }

  @Test
  fun probeFindsListeningPort() {
    java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
      val found = NetworkScanner.probe(listOf("127.0.0.1", "127.0.0.2"), port = server.localPort, timeoutMs = 300)
      assertEquals(listOf("127.0.0.1"), found.map { it.address })
    }
  }
}
