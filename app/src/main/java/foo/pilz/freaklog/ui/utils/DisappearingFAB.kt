package foo.pilz.freaklog.ui.utils

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DisappearingFAB(
    visible: Boolean,
    content: @Composable () -> Unit,
) {
  val motionScheme = MaterialTheme.motionScheme
  AnimatedVisibility(
      visible,
      enter =
          slideInVertically(
              initialOffsetY = { 80 },
              animationSpec = motionScheme.defaultSpatialSpec(),
          ) +
              scaleIn(
                  initialScale = 0.85f,
                  animationSpec = motionScheme.defaultSpatialSpec(),
              ) +
              fadeIn(motionScheme.defaultEffectsSpec()),
      exit =
          slideOutVertically(
              targetOffsetY = { 80 },
              animationSpec = motionScheme.fastSpatialSpec(),
          ) +
              scaleOut(
                  targetScale = 0.85f,
                  animationSpec = motionScheme.fastSpatialSpec(),
              ) +
              fadeOut(motionScheme.fastEffectsSpec()),
  ) {
    content()
  }
}
