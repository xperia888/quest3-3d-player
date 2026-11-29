package io.github.xperia888.vrplayer.smb

import io.github.xperia888.vrplayer.smb.Projection.DOME_180
import io.github.xperia888.vrplayer.smb.Projection.FLAT
import io.github.xperia888.vrplayer.smb.Projection.SPHERE_360
import io.github.xperia888.vrplayer.smb.StereoPacking.MONO
import io.github.xperia888.vrplayer.smb.StereoPacking.OVER_UNDER
import io.github.xperia888.vrplayer.smb.StereoPacking.SIDE_BY_SIDE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoLayoutTest {
  private fun detect(name: String) = VideoLayout.fromFileName(name)

  @Test
  fun flatMovies() {
    assertEquals(VideoLayout(FLAT, MONO), detect("Holiday 2024.mp4"))
    assertEquals(VideoLayout(FLAT, SIDE_BY_SIDE), detect("Avatar.2009.3D.HSBS.1080p.mkv"))
    assertEquals(VideoLayout(FLAT, SIDE_BY_SIDE), detect("Movie [3D] Half-SBS.mkv"))
    assertEquals(VideoLayout(FLAT, SIDE_BY_SIDE), detect("Gravity 3D.mkv"))
    assertEquals(VideoLayout(FLAT, OVER_UNDER), detect("Movie.3D.H-OU.mkv"))
    assertEquals(VideoLayout(FLAT, OVER_UNDER), detect("film_TAB.mp4"))
    assertEquals(VideoLayout(FLAT, SIDE_BY_SIDE), detect("clip_LR.mp4"))
  }

  @Test
  fun vrVideos() {
    assertEquals(VideoLayout(DOME_180, SIDE_BY_SIDE), detect("beach_180_LR.mp4"))
    assertEquals(VideoLayout(DOME_180, SIDE_BY_SIDE), detect("scene_VR180.mp4"))
    assertEquals(VideoLayout(DOME_180, SIDE_BY_SIDE), detect("concert_180x180_3dh.mp4"))
    assertEquals(VideoLayout(DOME_180, MONO), detect("dome_180_mono.mp4"))
    assertEquals(VideoLayout(SPHERE_360, MONO), detect("tour_360.mp4"))
    assertEquals(VideoLayout(SPHERE_360, OVER_UNDER), detect("tour_360_TB.mp4"))
    assertEquals(VideoLayout(SPHERE_360, SIDE_BY_SIDE), detect("tour-360-SBS.mov"))
  }

  @Test
  fun eyeAspectHandlesHalfAndFullPacking() {
    val sbs = VideoLayout(FLAT, SIDE_BY_SIDE)
    assertEquals(16f / 9f, sbs.eyeAspect(1920, 1080), 0.01f) // half SBS
    assertEquals(16f / 9f, sbs.eyeAspect(3840, 1080), 0.01f) // full SBS
    val ou = VideoLayout(FLAT, OVER_UNDER)
    assertEquals(16f / 9f, ou.eyeAspect(1920, 1080), 0.01f) // half OU
    assertEquals(16f / 9f, ou.eyeAspect(1920, 2160), 0.01f) // full OU
    assertEquals(2.39f, VideoLayout().eyeAspect(1920, 803), 0.01f)
  }

  @Test
  fun videoExtensions() {
    assertTrue(VideoFiles.isVideo("a.MKV"))
    assertTrue(VideoFiles.isVideo("b.m2ts"))
    assertFalse(VideoFiles.isVideo("c.srt"))
    assertFalse(VideoFiles.isVideo("noext"))
  }
}
