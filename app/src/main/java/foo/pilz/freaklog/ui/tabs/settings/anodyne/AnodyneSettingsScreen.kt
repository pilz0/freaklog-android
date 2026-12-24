package foo.pilz.freaklog.ui.tabs.settings.anodyne

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import foo.pilz.freaklog.data.anodyne.AnodyneRepository
import foo.pilz.freaklog.ui.theme.horizontalPadding
import foo.pilz.freaklog.ui.theme.verticalPaddingCards

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AnodyneSettingsScreen(
    navigateBack: () -> Unit,
    navigateToBrowse: () -> Unit,
    viewModel: AnodyneSettingsViewModel = hiltViewModel(),
) {
  val configuredUrl by viewModel.configuredBaseUrl.collectAsStateWithLifecycle()
  val formattedSize =
      Formatter.formatFileSize(
          LocalContext.current,
          viewModel.cacheSizeBytes.collectAsStateWithLifecycle().value,
      )
  val uriHandler = LocalUriHandler.current

  Scaffold(
      topBar = {
        TopAppBar(
            title = { Text("AnodyneWiki", style = MaterialTheme.typography.titleLargeEmphasized) },
            navigationIcon = {
              IconButton(onClick = navigateBack, shapes = IconButtonDefaults.shapes()) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
              }
            },
        )
      },
  ) { padding ->
    AnodyneSettingsContent(
        padding = padding,
        viewModel = viewModel,
        configuredUrl = configuredUrl,
        formattedSize = formattedSize,
        navigateToBrowse = navigateToBrowse,
        onOpenWebsite = {
          val uri = runCatching { java.net.URI(configuredUrl.trim()) }.getOrNull()
          val scheme = uri?.scheme?.lowercase(java.util.Locale.ROOT)
          if ((scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()) {
            runCatching { uriHandler.openUri(configuredUrl.trim()) }
          }
        },
        onOpenUserPage = { username ->
          val target = AnodyneRepository.userPageUrl(configuredUrl, username)
          val uri = runCatching { java.net.URI(target.trim()) }.getOrNull()
          val scheme = uri?.scheme?.lowercase(java.util.Locale.ROOT)
          if ((scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()) {
            runCatching { uriHandler.openUri(target.trim()) }
          }
        },
    )
  }
}

@Suppress("LongParameterList")
@Composable
private fun AnodyneSettingsContent(
    padding: androidx.compose.foundation.layout.PaddingValues,
    viewModel: AnodyneSettingsViewModel,
    configuredUrl: String,
    formattedSize: String,
    navigateToBrowse: () -> Unit,
    onOpenWebsite: () -> Unit,
    onOpenUserPage: (String) -> Unit,
) {
  val isAutoLoad by viewModel.isAutoLoadEnabled.collectAsStateWithLifecycle()
  val draftUrl by viewModel.draftUrl.collectAsStateWithLifecycle()
  val isValid by viewModel.isDraftValid.collectAsStateWithLifecycle()
  val configuredUsername by viewModel.configuredUsername.collectAsStateWithLifecycle()
  val draftUsername by viewModel.draftUsername.collectAsStateWithLifecycle()
  val isUsernameValid by viewModel.isUsernameDraftValid.collectAsStateWithLifecycle()
  val cacheSize by viewModel.cacheSizeBytes.collectAsStateWithLifecycle()

  Column(
      modifier =
          Modifier.padding(padding)
              .padding(horizontal = horizontalPadding)
              .fillMaxSize()
              .verticalScroll(rememberScrollState()),
  ) {
    AutoLoadCard(
        isAutoLoad = isAutoLoad,
        onAutoLoadChanged = viewModel::onAutoLoadChanged,
    )

    InstanceUrlCard(
        draftUrl = draftUrl,
        configuredUrl = configuredUrl,
        isValid = isValid,
        onDraftUrlChange = viewModel::onDraftUrlChange,
        onSaveUrl = viewModel::applyDraftUrl,
        onResetToDefault = viewModel::resetToDefaultUrl,
    )

    UserPageCard(
        draftUsername = draftUsername,
        configuredUsername = configuredUsername,
        configuredUrl = configuredUrl,
        isValid = isUsernameValid,
        onDraftUsernameChange = viewModel::onDraftUsernameChange,
        onSaveUsername = viewModel::applyDraftUsername,
        onClearUsername = viewModel::clearUsername,
        onOpenUserPage = { onOpenUserPage(configuredUsername) },
    )

    DownloadedDataCard(
        formattedSize = formattedSize,
        cacheSize = cacheSize,
        onClearCache = viewModel::clearCache,
    )

    NavigationActionsCard(
        navigateToBrowse = navigateToBrowse,
        onOpenWebsite = onOpenWebsite,
    )

    Spacer(Modifier.height(8.dp))
    Text(
        text =
            "AnodyneWiki is a meta-wiki that aggregates substance data from many sources. " +
                "Its content is in the public domain unless noted otherwise. " +
                "Dose tiers are statistically derived from logged doses (DBI-IGS) and are not recommendations.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
    )
  }
}

@Composable
private fun AutoLoadCard(
    isAutoLoad: Boolean,
    onAutoLoadChanged: (Boolean) -> Unit,
) {
  Surface(
      shape = MaterialTheme.shapes.large,
      color = MaterialTheme.colorScheme.surfaceContainer,
      modifier = Modifier.fillMaxWidth().padding(vertical = verticalPaddingCards),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("Load automatically", style = MaterialTheme.typography.titleMedium)
          Spacer(Modifier.height(4.dp))
          Text(
              "Substance pages load AnodyneWiki data as they open. " +
                  "Otherwise it is only loaded when tapping More from AnodyneWiki.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = isAutoLoad,
            onCheckedChange = onAutoLoadChanged,
        )
      }
    }
  }
}

@Composable
private fun InstanceUrlCard(
    draftUrl: String,
    configuredUrl: String,
    isValid: Boolean,
    onDraftUrlChange: (String) -> Unit,
    onSaveUrl: () -> Unit,
    onResetToDefault: () -> Unit,
) {
  val effectiveDraft =
      if (draftUrl.isBlank()) AnodyneRepository.DEFAULT_INSTANCE_URL
      else AnodyneRepository.normalizeUrl(draftUrl.trim())
  val hasUnsavedChanges = effectiveDraft != null && effectiveDraft != configuredUrl

  Surface(
      shape = MaterialTheme.shapes.large,
      color = MaterialTheme.colorScheme.surfaceContainer,
      modifier = Modifier.fillMaxWidth().padding(vertical = verticalPaddingCards),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Text("Instance", style = MaterialTheme.typography.titleMedium)
      Spacer(Modifier.height(4.dp))
      Text(
          "The AnodyneWiki to load data from and link to. " +
              "Changing it deletes data downloaded from the previous one.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(Modifier.height(12.dp))

      OutlinedTextField(
          value = draftUrl,
          onValueChange = onDraftUrlChange,
          label = { Text("Instance URL") },
          placeholder = { Text(AnodyneRepository.DEFAULT_INSTANCE_URL) },
          isError = !isValid,
          singleLine = true,
          keyboardOptions =
              KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
          modifier = Modifier.fillMaxWidth(),
      )
      if (!isValid) {
        Spacer(Modifier.height(4.dp))
        Text(
            "Enter an HTTPS address, e.g. wiki.example.org (plain http only for localhost)",
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
        )
      }

      Spacer(Modifier.height(8.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = onSaveUrl,
            enabled = isValid && hasUnsavedChanges,
        ) {
          Text("Save")
        }
        if (configuredUrl != AnodyneRepository.DEFAULT_INSTANCE_URL) {
          TextButton(onClick = onResetToDefault) {
            Text("Use anodyne.wiki")
          }
        }
      }
    }
  }
}

@Suppress("LongParameterList")
@Composable
private fun UserPageCard(
    draftUsername: String,
    configuredUsername: String,
    configuredUrl: String,
    isValid: Boolean,
    onDraftUsernameChange: (String) -> Unit,
    onSaveUsername: () -> Unit,
    onClearUsername: () -> Unit,
    onOpenUserPage: () -> Unit,
) {
  val hasUnsavedChanges = draftUsername.trim() != configuredUsername
  val previewUser = AnodyneRepository.normalizeUsername(draftUsername)
  Surface(
      shape = MaterialTheme.shapes.large,
      color = MaterialTheme.colorScheme.surfaceContainer,
      modifier = Modifier.fillMaxWidth().padding(vertical = verticalPaddingCards),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Text("Your user page", style = MaterialTheme.typography.titleMedium)
      Spacer(Modifier.height(4.dp))
      Text(
          "Link your AnodyneWiki username so the AI assistant can read your public user page when you ask.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(Modifier.height(12.dp))

      OutlinedTextField(
          value = draftUsername,
          onValueChange = onDraftUsernameChange,
          label = { Text("Username") },
          placeholder = { Text("e.g. 0xea") },
          isError = !isValid,
          singleLine = true,
          keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
          supportingText = {
            when {
              !isValid -> Text("Use your AnodyneWiki username without slashes or URL characters.")
              previewUser != null -> Text(AnodyneRepository.userPageUrl(configuredUrl, previewUser))
            }
          },
          modifier = Modifier.fillMaxWidth(),
      )

      Spacer(Modifier.height(8.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = onSaveUsername,
            enabled = isValid && hasUnsavedChanges,
        ) {
          Text("Save")
        }
        if (configuredUsername.isNotBlank()) {
          TextButton(onClick = onClearUsername) { Text("Clear") }
          TextButton(onClick = onOpenUserPage) { Text("Open page") }
        }
      }
    }
  }
}

@Composable
private fun DownloadedDataCard(
    formattedSize: String,
    cacheSize: Long,
    onClearCache: () -> Unit,
) {
  Surface(
      shape = MaterialTheme.shapes.large,
      color = MaterialTheme.colorScheme.surfaceContainer,
      modifier = Modifier.fillMaxWidth().padding(vertical = verticalPaddingCards),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Text("Downloaded data", style = MaterialTheme.typography.titleMedium)
      Spacer(Modifier.height(4.dp))
      Text(
          "$formattedSize downloaded. Substances and index entries are cached locally for faster offline access.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(Modifier.height(12.dp))

      OutlinedButton(
          onClick = onClearCache,
          enabled = cacheSize > 0,
          colors =
              ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
      ) {
        Icon(
            Icons.Outlined.Delete,
            contentDescription = null,
            modifier = Modifier.size(ButtonDefaults.IconSize),
        )
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text("Delete downloaded data")
      }
    }
  }
}

@Composable
private fun NavigationActionsCard(
    navigateToBrowse: () -> Unit,
    onOpenWebsite: () -> Unit,
) {
  Surface(
      shape = MaterialTheme.shapes.large,
      color = MaterialTheme.colorScheme.surfaceContainer,
      modifier = Modifier.fillMaxWidth().padding(vertical = verticalPaddingCards),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      TextButton(
          onClick = navigateToBrowse,
          modifier = Modifier.fillMaxWidth(),
      ) {
        Icon(
            Icons.Outlined.Search,
            contentDescription = null,
            modifier = Modifier.size(ButtonDefaults.IconSize),
        )
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text("Browse AnodyneWiki", modifier = Modifier.weight(1f))
      }

      TextButton(
          onClick = onOpenWebsite,
          modifier = Modifier.fillMaxWidth(),
      ) {
        Icon(
            Icons.AutoMirrored.Outlined.MenuBook,
            contentDescription = null,
            modifier = Modifier.size(ButtonDefaults.IconSize),
        )
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text("Open wiki website", modifier = Modifier.weight(1f))
        Icon(
            Icons.AutoMirrored.Outlined.OpenInNew,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
        )
      }
    }
  }
}
