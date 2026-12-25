package ai.openclaw.app.ui.design

import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

class ClawIconsTest {
  private val outlineIcons: List<ImageVector> =
    ClawIcons::class.java.declaredMethods
      .filter { Modifier.isPublic(it.modifiers) && it.returnType == ImageVector::class.java && it.parameterCount == 0 }
      .map { it.invoke(ClawIcons) as ImageVector }
      .filterNot { it.name == ClawIcons.OpenClaw.name }

  @Test
  fun everyOutlineIconPaintsTheSameStrokeAtEverySize() {
    assertTrue(outlineIcons.size > 50)
    for (icon in outlineIcons) {
      for (size in listOf(14.dp, 16.dp, 18.dp, 20.dp, 24.dp, 42.dp)) {
        val paths = icon.withPaintedStroke(size).root.map { it as VectorPath }
        assertTrue("${icon.name} has paths", paths.isNotEmpty())
        for (path in paths) {
          assertEquals("${icon.name} at $size", 1.667f, path.strokeLineWidth * size.value / 24f, 0.001f)
          assertEquals(icon.name, StrokeCap.Round, path.strokeLineCap)
          assertEquals(icon.name, StrokeJoin.Round, path.strokeLineJoin)
          assertEquals("${icon.name} stays an outline", null, path.fill)
        }
      }
    }
  }

  @Test
  fun directionalIconsStillMirrorAfterStrokeScaling() {
    for (icon in listOf(ClawIcons.ChevronRight, ClawIcons.ArrowLeft, ClawIcons.LogOut, ClawIcons.MenuTwoLine, ClawIcons.ExternalLink, ClawIcons.Volume)) {
      assertTrue(icon.name, icon.withPaintedStroke(20.dp).autoMirror)
    }
  }

  @Test
  fun filledMascotKeepsItsOwnGeometry() {
    assertSame(ClawIcons.OpenClaw, ClawIcons.OpenClaw.withPaintedStroke(20.dp))
  }
}
