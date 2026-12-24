package foo.pilz.freaklog.ui.tabs.settings.wrapped

import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import foo.pilz.freaklog.data.experienceshare.shareExperienceImage
import foo.pilz.freaklog.ui.components.EmptyScreenDisclaimer
import foo.pilz.freaklog.ui.components.NavigateBackButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun WrappedScreen(onDisabled: () -> Unit, viewModel: WrappedViewModel = hiltViewModel()) {
  val enabled by viewModel.enabled.collectAsStateWithLifecycle()
  when (enabled) {
    false -> LaunchedEffect(Unit) { onDisabled() }
    true -> {
      val years by viewModel.years.collectAsStateWithLifecycle()
      WrappedArchive(years)
    }
    null -> Unit
  }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WrappedArchive(years: List<WrappedYear>?) {
  var selectedYear by rememberSaveable { mutableStateOf<Int?>(null) }
  val recap = years?.find { it.year == selectedYear } ?: years?.firstOrNull()
  Scaffold(
      topBar = {
        TopAppBar(
            title = {
              Text(
                  "Freaklog Wrapped",
                  style = MaterialTheme.typography.titleLargeEmphasized,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
              )
            },
            navigationIcon = { NavigateBackButton() },
            actions = {
              if (recap != null && !years.isNullOrEmpty()) {
                YearMenu(years, recap.year) { selectedYear = it }
              }
            },
        )
      }
  ) { padding ->
    Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
      when {
        years == null -> CircularProgressIndicator()
        recap == null ->
            EmptyScreenDisclaimer(
                title = "No recap yet",
                description =
                    "Your annual recap appears here when your journal has a personal ingestion.",
            )
        else -> key(recap.year) { WrappedStory(recap) }
      }
    }
  }
}

@Composable
private fun YearMenu(years: List<WrappedYear>, selected: Int, onSelect: (Int) -> Unit) {
  var expanded by remember { mutableStateOf(false) }
  Box {
    TextButton(onClick = { expanded = true }) {
      Text(selected.toString())
      Icon(Icons.Filled.ArrowDropDown, contentDescription = "Choose recap year")
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
      years.forEach {
        DropdownMenuItem(
            text = { Text(it.year.toString()) },
            onClick = {
              expanded = false
              onSelect(it.year)
            },
        )
      }
    }
  }
}

@Composable
internal fun WrappedStory(recap: WrappedYear) {
  var play by rememberSaveable { mutableIntStateOf(0) }
  key(play) { StoryPlayer(recap, onReplay = { play++ }) }
}

@Composable
private fun StoryPlayer(recap: WrappedYear, onReplay: () -> Unit) {
  val chapters = remember(recap) { recap.chapters() }
  val pager = rememberPagerState { chapters.size }
  val scope = rememberCoroutineScope()
  val index = pager.currentPage.coerceIn(chapters.indices)
  val chapter = chapters[index]
  val p = chapter.palette
  Column(Modifier.fillMaxSize().background(p.paper)) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Imprint(chapter.title, p.ink)
        Imprint("${index + 1} / ${chapters.size}", p.ink)
      }
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        chapters.indices.forEach { i ->
          Box(
              Modifier.weight(1f)
                  .height(3.dp)
                  .background(if (i <= index) p.ink else p.ink.copy(alpha = 0.18f))
          )
        }
      }
    }
    HorizontalPager(
        state = pager,
        key = { chapters[it].name },
        modifier = Modifier.fillMaxWidth().weight(1f),
    ) { i ->
      val current = chapters[i]
      Box(
          Modifier.fillMaxSize()
              .background(current.palette.paper)
              .verticalScroll(rememberScrollState()),
          contentAlignment = Alignment.Center,
      ) {
        WrappedPage(recap, current, pager.settledPage == i)
      }
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
      TextButton(
          enabled = index > 0,
          onClick = { scope.launch { pager.animateScrollToPage(index - 1) } },
          colors =
              ButtonDefaults.textButtonColors(
                  contentColor = p.ink,
                  disabledContentColor = p.ink.copy(alpha = 0.38f),
              ),
      ) {
        Text("Previous")
      }
      if (chapter == Chapter.POSTER) {
        IconButton(onClick = onReplay) {
          Icon(Icons.Filled.Replay, contentDescription = "Replay Wrapped", tint = p.ink)
        }
        ShareCardButton(recap, p)
      } else {
        Button(
            onClick = { scope.launch { pager.animateScrollToPage(index + 1) } },
            colors = ButtonDefaults.buttonColors(containerColor = p.ink, contentColor = p.paper),
        ) {
          Text(if (index == 0) "Open recap" else "Next")
        }
      }
    }
  }
}

@Composable
private fun ShareCardButton(recap: WrappedYear, p: WrappedPalette) {
  val activity = LocalActivity.current as? ComponentActivity ?: return
  val scope = rememberCoroutineScope()
  var sharing by remember { mutableStateOf(false) }
  Button(
      enabled = !sharing,
      colors = ButtonDefaults.buttonColors(containerColor = p.ink, contentColor = p.paper),
      contentPadding = PaddingValues(horizontal = 20.dp),
      onClick = {
        sharing = true
        scope.launch {
          try {
            shareExperienceImage(activity, "Freaklog-Wrapped-${recap.year}", "") {
              WrappedPoster(recap)
            }
          } catch (e: CancellationException) {
            throw e
          } catch (_: Exception) {
            Toast.makeText(activity, "Couldn’t share the recap card.", Toast.LENGTH_SHORT).show()
          } finally {
            sharing = false
          }
        }
      },
  ) {
    Text("Share card")
  }
}
