package foo.pilz.freaklog.ui.tabs.journal.experience.recommendations

import android.content.ClipData
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jeziellago.compose.markdowntext.MarkdownText
import foo.pilz.freaklog.data.ai.AiChatUiState
import foo.pilz.freaklog.data.ai.AiChatViewModel
import foo.pilz.freaklog.data.ai.ChatItem
import foo.pilz.freaklog.data.ai.SavedChatSummary
import foo.pilz.freaklog.data.ai.profiles.AiProfile
import foo.pilz.freaklog.ui.utils.getStringOfPattern
import java.time.Instant
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiChatBottomSheet(
    experienceId: Int?,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: AiChatViewModel = hiltViewModel(),
) {
  LaunchedEffect(experienceId) {
    viewModel.initialize(experienceId)
  }

  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  var showHistoryDialog by remember { mutableStateOf(false) }
  var editingMessage by remember { mutableStateOf<ChatItem.Message?>(null) }

  ModalBottomSheet(
      onDismissRequest = onDismiss,
      sheetState =
          rememberBottomSheetState(
              SheetValue.Hidden,
              setOf(SheetValue.Hidden, SheetValue.Expanded),
          ),
      modifier = Modifier.fillMaxHeight(0.95f),
  ) {
    AiChatSheetContent(
        uiState = uiState,
        onShowHistory = { showHistoryDialog = true },
        onClearChat = { viewModel.clearChat() },
        onSwitchProfile = { viewModel.switchProfile(it) },
        onOpenSettings = onOpenSettings,
        onSendMessage = { viewModel.sendMessage(it) },
        onStop = { viewModel.stop() },
        onRetry = { viewModel.retryLastTurn() },
        onEditMessage = { editingMessage = it },
    )
  }

  AiChatDialogs(
      uiState = uiState,
      showHistoryDialog = showHistoryDialog,
      editingMessage = editingMessage,
      onDismissHistory = { showHistoryDialog = false },
      onSelectSession = { id ->
        showHistoryDialog = false
        viewModel.loadSession(id)
      },
      onDeleteSession = { viewModel.deleteSession(it) },
      onClearAllHistory = {
        showHistoryDialog = false
        viewModel.clearAllHistory()
      },
      onDismissEdit = { editingMessage = null },
      onConfirmEdit = { msgId, newText ->
        editingMessage = null
        viewModel.editAndResend(msgId, newText)
      },
  )
}

@Suppress("LongParameterList")
@Composable
private fun AiChatSheetContent(
    uiState: AiChatUiState,
    onShowHistory: () -> Unit,
    onClearChat: () -> Unit,
    onSwitchProfile: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onSendMessage: (String) -> Unit,
    onStop: () -> Unit,
    onRetry: () -> Unit,
    onEditMessage: (ChatItem.Message) -> Unit,
) {
  Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
    Header(
        uiState = uiState,
        onShowHistory = onShowHistory,
        onClearChat = onClearChat,
        onSwitchProfile = onSwitchProfile,
        onOpenSettings = onOpenSettings,
    )
    val setupMessage = uiState.setupMessage
    when {
      setupMessage != null -> SetupNeededState(setupMessage, onOpenSettings)
      uiState.isAssistantDisabled -> AssistantDisabledState(onOpenSettings)
      uiState.isContextLoading -> {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp))
      }
      else -> {
        Transcript(
            items = uiState.items,
            canRetry = uiState.canRetry && !uiState.isAssistantBusy,
            canEdit = !uiState.isAssistantBusy,
            onRetry = onRetry,
            onEditMessage = onEditMessage,
            modifier = Modifier.weight(1f),
        )
        if (uiState.items.none { it is ChatItem.Message && it.isUser }) {
          SuggestionRow(
              prompts = uiState.suggestionPrompts,
              enabled = !uiState.isAssistantBusy,
              onPick = onSendMessage,
          )
        }
        InputBar(isBusy = uiState.isAssistantBusy, onSend = onSendMessage, onStop = onStop)
        Text(
            text = "AI answers can be wrong. Not medical advice.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp),
        )
      }
    }
  }
}

@Suppress("LongParameterList")
@Composable
private fun AiChatDialogs(
    uiState: AiChatUiState,
    showHistoryDialog: Boolean,
    editingMessage: ChatItem.Message?,
    onDismissHistory: () -> Unit,
    onSelectSession: (String) -> Unit,
    onDeleteSession: (String) -> Unit,
    onClearAllHistory: () -> Unit,
    onDismissEdit: () -> Unit,
    onConfirmEdit: (String, String) -> Unit,
) {
  if (showHistoryDialog) {
    ChatHistoryDialog(
        sessions = uiState.savedSessions,
        currentSessionId = uiState.currentSessionId,
        onSelect = onSelectSession,
        onDelete = onDeleteSession,
        onClearAll = onClearAllHistory,
        onDismiss = onDismissHistory,
    )
  }
  editingMessage?.let { msg ->
    EditMessageDialog(
        initialText = msg.text,
        onConfirm = { newText -> onConfirmEdit(msg.id, newText) },
        onDismiss = onDismissEdit,
    )
  }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Header(
    uiState: AiChatUiState,
    onShowHistory: () -> Unit,
    onClearChat: () -> Unit,
    onSwitchProfile: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
  var pendingSwitch by remember { mutableStateOf<AiProfile?>(null) }
  val hasConversation = uiState.items.any { it is ChatItem.Message && it.isUser }
  Row(
      modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f)) {
      Text(
          text = "AI assistant",
          style = MaterialTheme.typography.titleLargeEmphasized,
      )
      ProfileSwitcher(
          profiles = uiState.profiles,
          activeProfileId = uiState.activeProfileId,
          modelName = uiState.modelName,
          enabled = !uiState.isAssistantBusy,
          onPick = { profile ->
            if (hasConversation) pendingSwitch = profile else onSwitchProfile(profile.id)
          },
          onManage = onOpenSettings,
      )
      val subtitle = uiState.statusMessage ?: uiState.contextLabel
      if (subtitle != null) {
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
      }
    }
    if (uiState.setupMessage == null && !uiState.isAssistantDisabled) {
      IconButton(
          onClick = onShowHistory,
          enabled = !uiState.isAssistantBusy,
          shapes = IconButtonDefaults.shapes(),
      ) {
        Icon(Icons.Filled.History, contentDescription = "Chat history")
      }
    }
    TextButton(onClick = onClearChat, enabled = uiState.setupMessage == null) {
      Icon(
          Icons.Filled.Refresh,
          contentDescription = null,
          modifier = Modifier.size(18.dp),
      )
      Spacer(Modifier.width(4.dp))
      Text("New chat")
    }
  }
  pendingSwitch?.let { profile ->
    AlertDialog(
        onDismissRequest = { pendingSwitch = null },
        title = { Text("Switch to ${profile.name}?") },
        text = {
          Text("This starts a new chat. Your current conversation stays saved in history.")
        },
        confirmButton = {
          TextButton(
              onClick = {
                pendingSwitch = null
                onSwitchProfile(profile.id)
              }
          ) {
            Text("Switch")
          }
        },
        dismissButton = {
          TextButton(onClick = { pendingSwitch = null }) { Text("Cancel") }
        },
    )
  }
}

/** Shows the active profile and model; tapping it lists the other saved profiles. */
@Composable
private fun ProfileSwitcher(
    profiles: List<AiProfile>,
    activeProfileId: String?,
    modelName: String?,
    enabled: Boolean,
    onPick: (AiProfile) -> Unit,
    onManage: () -> Unit,
) {
  var expanded by remember { mutableStateOf(false) }
  val active = profiles.firstOrNull { it.id == activeProfileId }
  val label =
      when {
        active == null -> "No provider"
        modelName != null -> "${active.name} · $modelName"
        else -> "${active.name} · ${active.model.ifBlank { "no model" }}"
      }
  Box {
    Row(
        modifier =
            Modifier.clickable(enabled = enabled) { expanded = true }.padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
          text = label,
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.primary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f, fill = false),
      )
      Icon(
          Icons.Filled.ArrowDropDown,
          contentDescription = "Switch AI provider",
          tint = MaterialTheme.colorScheme.primary,
      )
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
      profiles.forEach { profile ->
        DropdownMenuItem(
            text = {
              Column {
                Text(profile.name)
                Text(
                    text = profile.model.ifBlank { "no model chosen" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            },
            leadingIcon = {
              if (profile.id == activeProfileId) {
                Icon(Icons.Filled.Check, contentDescription = "Active")
              } else {
                Spacer(Modifier.size(24.dp))
              }
            },
            onClick = {
              expanded = false
              if (profile.id != activeProfileId) onPick(profile)
            },
        )
      }
      if (profiles.isNotEmpty()) HorizontalDivider()
      DropdownMenuItem(
          text = { Text("Manage providers…") },
          leadingIcon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
          onClick = {
            expanded = false
            onManage()
          },
      )
    }
  }
}

@Composable
private fun AssistantDisabledState(onOpenSettings: () -> Unit) {
  Column(modifier = Modifier.padding(vertical = 16.dp)) {
    Text(
        text = "AI assistant is disabled.",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
        text = "Turn it on in Settings → AI assistant to start a chat.",
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(top = 4.dp),
    )
    Button(onClick = onOpenSettings, modifier = Modifier.padding(top = 12.dp)) {
      Text("Open AI settings")
    }
  }
}

@Composable
private fun SetupNeededState(message: String, onOpenSettings: () -> Unit) {
  Column(modifier = Modifier.padding(vertical = 16.dp)) {
    Text(
        text = message,
        style = MaterialTheme.typography.titleMedium,
    )
    Text(
        text =
            "The assistant works with Gemini, OpenAI, Anthropic, OpenRouter and other providers, " +
                "or with your own Ollama, LM Studio or other compatible server.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
    Button(onClick = onOpenSettings, modifier = Modifier.padding(top = 12.dp)) {
      Text("Open AI settings")
    }
  }
}

@Composable
private fun Transcript(
    items: List<ChatItem>,
    canRetry: Boolean,
    canEdit: Boolean,
    onRetry: () -> Unit,
    onEditMessage: (ChatItem.Message) -> Unit,
    modifier: Modifier = Modifier,
) {
  val listState = rememberLazyListState()
  val scope = rememberCoroutineScope()
  val isAtBottom by remember {
    derivedStateOf {
      val info = listState.layoutInfo
      val lastVisible = info.visibleItemsInfo.lastOrNull() ?: return@derivedStateOf true
      lastVisible.index >= (info.totalItemsCount - 1).coerceAtLeast(0) &&
          (lastVisible.offset + lastVisible.size) <= (info.viewportEndOffset + 80)
    }
  }
  val (autoScrollEnabled, nestedScrollConnection) =
      rememberTranscriptAutoScroll(listState, isAtBottom, items)
  // Only the reply to the latest user message can be retried.
  val (firstUserIndex, lastReplyId) = remember(items) { computeTranscriptAnchors(items) }
  Box(modifier = modifier.fillMaxWidth()) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().nestedScroll(nestedScrollConnection),
        state = listState,
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
      itemsIndexed(
          items,
          key = { _, item -> item.id },
          contentType = { _, item ->
            when (item) {
              is ChatItem.Message -> "message"
              is ChatItem.ToolEvent -> "tool_event"
            }
          },
      ) { index, item ->
        when (item) {
          is ChatItem.Message ->
              MessageBubble(
                  message = item,
                  // The welcome text before the first question gets no actions.
                  showActions = item.isUser || firstUserIndex in 0 until index,
                  onRetry = if (canRetry && item.id == lastReplyId) onRetry else null,
                  onEdit = if (canEdit && item.isUser) ({ onEditMessage(item) }) else null,
              )
          is ChatItem.ToolEvent -> ToolEventChip(item)
        }
      }
    }
    if (!isAtBottom && items.isNotEmpty()) {
      FilledTonalIconButton(
          onClick = {
            autoScrollEnabled.value = true
            scope.launch { listState.animateScrollToItem(items.lastIndex) }
          },
          modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).size(36.dp),
      ) {
        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Scroll to bottom")
      }
    }
  }
}

@Composable
private fun rememberTranscriptAutoScroll(
    listState: androidx.compose.foundation.lazy.LazyListState,
    isAtBottom: Boolean,
    items: List<ChatItem>,
): Pair<
    androidx.compose.runtime.MutableState<Boolean>,
    androidx.compose.ui.input.nestedscroll.NestedScrollConnection,
> {
  val autoScrollEnabled = remember { mutableStateOf(true) }
  val nestedScrollConnection = remember {
    object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
      override fun onPreScroll(
          available: androidx.compose.ui.geometry.Offset,
          source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
      ): androidx.compose.ui.geometry.Offset {
        if (
            source == androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput &&
                available.y > 0f
        ) {
          autoScrollEnabled.value = false
        }
        return androidx.compose.ui.geometry.Offset.Zero
      }
    }
  }
  LaunchedEffect(isAtBottom, listState.isScrollInProgress) {
    if (!listState.isScrollInProgress && isAtBottom) {
      autoScrollEnabled.value = true
    }
  }
  val lastMsg = items.lastOrNull() as? ChatItem.Message
  LaunchedEffect(lastMsg?.id) {
    if (lastMsg != null && (lastMsg.isUser || lastMsg.isLoading)) {
      autoScrollEnabled.value = true
    }
  }
  LaunchedEffect(items.size, autoScrollEnabled.value) {
    if (autoScrollEnabled.value && items.isNotEmpty()) {
      listState.animateScrollToItem(items.lastIndex)
    }
  }
  val lastContentLen = (lastMsg?.text?.length ?: 0) + (lastMsg?.thinking?.length ?: 0)
  LaunchedEffect(lastContentLen, autoScrollEnabled.value) {
    if (autoScrollEnabled.value && items.isNotEmpty() && lastContentLen > 0) {
      listState.scrollToItem(items.lastIndex, Int.MAX_VALUE)
    }
  }
  return autoScrollEnabled to nestedScrollConnection
}

private fun computeTranscriptAnchors(items: List<ChatItem>): Pair<Int, String?> {
  val firstUser = items.indexOfFirst { it is ChatItem.Message && it.isUser }
  val lastUser = items.indexOfLast { it is ChatItem.Message && it.isUser }
  val replyIndex = items.indexOfLast { it is ChatItem.Message && !it.isUser }
  val replyId = if (lastUser >= 0 && replyIndex > lastUser) items[replyIndex].id else null
  return firstUser to replyId
}

internal data class MarkdownBubblePalette(
    val containerColor: Color,
    val contentColor: Color,
    val codeBackgroundColor: Color,
    val codeTextColor: Color,
    val linkColor: Color,
)

internal fun markdownBubblePalette(
    colorScheme: ColorScheme,
    isUser: Boolean,
    isError: Boolean,
): MarkdownBubblePalette {
  val containerColor =
      when {
        isError -> colorScheme.errorContainer
        isUser -> colorScheme.primaryContainer
        else -> colorScheme.secondaryContainer
      }
  val contentColor =
      when {
        isError -> colorScheme.onErrorContainer
        isUser -> colorScheme.onPrimaryContainer
        else -> colorScheme.onSecondaryContainer
      }
  return MarkdownBubblePalette(
      containerColor = containerColor,
      contentColor = contentColor,
      // surfaceContainerLowest contrasts cleanly against both container bubbles and onSurface text
      // in light and dark Material You themes, avoiding MarkdownText's hardcoded LightGray block
      // bg.
      codeBackgroundColor = colorScheme.surfaceContainerLowest,
      codeTextColor = colorScheme.onSurface,
      linkColor = contentColor,
  )
}

@Composable
private fun MessageBubble(
    message: ChatItem.Message,
    showActions: Boolean,
    onRetry: (() -> Unit)?,
    onEdit: (() -> Unit)?,
) {
  val context = LocalContext.current
  val images = remember(context) { assistantImageLoader(context) }
  val colorScheme = MaterialTheme.colorScheme
  val palette =
      remember(colorScheme, message.isUser, message.isError) {
        markdownBubblePalette(
            colorScheme = colorScheme,
            isUser = message.isUser,
            isError = message.isError,
        )
      }
  val sanitizedMarkdown = remember(message.text) { sanitizeMarkdownTables(message.text) }
  val alignment = if (message.isUser) Alignment.End else Alignment.Start

  Column(
      modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
      horizontalAlignment = alignment,
  ) {
    Surface(
        color = palette.containerColor,
        contentColor = palette.contentColor,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(0.88f),
    ) {
      Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
        if (!message.isUser && message.thinking.isNotBlank()) {
          ThinkingSection(
              thinking = message.thinking,
              isThinking = message.isThinking,
          )
          if (message.text.isNotBlank() || message.isThinking) {
            Spacer(Modifier.size(8.dp))
          }
        }
        when {
          message.isLoading && message.text.isBlank() && message.thinking.isBlank() ->
              TypingIndicator(color = palette.contentColor)
          message.isThinking && message.text.isBlank() ->
              TypingIndicator(color = palette.contentColor)
          message.isStopped && message.text.isBlank() ->
              Text(
                  "Stopped before an answer arrived.",
                  style = MaterialTheme.typography.bodyMedium,
                  color = palette.contentColor.copy(alpha = 0.7f),
              )
          message.text.isNotBlank() ->
              key(palette.codeBackgroundColor, palette.codeTextColor, palette.linkColor) {
                MarkdownText(
                    markdown = sanitizedMarkdown,
                    imageLoader = images,
                    linkColor = palette.linkColor,
                    syntaxHighlightColor = palette.codeBackgroundColor,
                    syntaxHighlightTextColor = palette.codeTextColor,
                    style = MaterialTheme.typography.bodyMedium.copy(color = palette.contentColor),
                )
              }
        }
      }
    }
    val showCopy =
        showActions &&
            !message.isError &&
            !message.isLoading &&
            !message.isStreaming &&
            !message.isThinking &&
            message.text.isNotBlank()
    if (showCopy || onRetry != null || onEdit != null) {
      MessageActions(
          text = message.text.takeIf { showCopy },
          isStopped = message.isStopped && message.text.isNotBlank(),
          onRetry = onRetry,
          onEdit = onEdit,
      )
    }
  }
}

@Composable
private fun ThinkingSection(thinking: String, isThinking: Boolean) {
  var expanded by remember { mutableStateOf(false) }
  Surface(
      color = MaterialTheme.colorScheme.surfaceContainerLow,
      contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
      shape = RoundedCornerShape(10.dp),
      modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
  ) {
    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
      Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.fillMaxWidth(),
      ) {
        Text(
            text = if (isThinking) "Reasoning…" else "Reasoning",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector =
                if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
            contentDescription = if (expanded) "Hide reasoning" else "Show reasoning",
            modifier = Modifier.size(18.dp),
        )
      }
      if (expanded) {
        Text(
            text = thinking,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
      }
    }
  }
}

@Composable
private fun MessageActions(
    text: String?,
    isStopped: Boolean,
    onRetry: (() -> Unit)?,
    onEdit: (() -> Unit)?,
) {
  val clipboard = LocalClipboard.current
  val coroutineScope = rememberCoroutineScope()
  Row(verticalAlignment = Alignment.CenterVertically) {
    if (isStopped) {
      Text(
          "Stopped",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(horizontal = 8.dp),
      )
    }
    if (text != null) {
      IconButton(
          onClick = {
            coroutineScope.launch {
              clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("plain text", text)))
            }
          },
          modifier = Modifier.size(32.dp),
      ) {
        Icon(
            Icons.Outlined.ContentCopy,
            contentDescription = "Copy message",
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    if (onEdit != null) {
      IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
        Icon(
            Icons.Outlined.Edit,
            contentDescription = "Edit and resend",
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    if (onRetry != null) {
      TextButton(onClick = onRetry) {
        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text("Retry", style = MaterialTheme.typography.labelMedium)
      }
    }
  }
}

@Composable
private fun EditMessageDialog(
    initialText: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
  var draft by remember(initialText) { mutableStateOf(initialText) }
  AlertDialog(
      onDismissRequest = onDismiss,
      title = { Text("Edit message") },
      text = {
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            minLines = 2,
            maxLines = 6,
            modifier = Modifier.fillMaxWidth(),
        )
      },
      confirmButton = {
        TextButton(onClick = { onConfirm(draft) }, enabled = draft.isNotBlank()) {
          Text("Send")
        }
      },
      dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}

@Composable
private fun ChatHistoryDialog(
    sessions: List<SavedChatSummary>,
    currentSessionId: String?,
    onSelect: (String) -> Unit,
    onDelete: (String) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit,
) {
  AlertDialog(
      onDismissRequest = onDismiss,
      title = { Text("Saved chats") },
      text = {
        if (sessions.isEmpty()) {
          Text(
              "No saved chats yet. Your conversations appear here automatically.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          LazyColumn(
              modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            items(sessions, key = { it.id }, contentType = { "session" }) { session ->
              ChatHistoryRow(
                  session = session,
                  isCurrent = session.id == currentSessionId,
                  onSelect = { onSelect(session.id) },
                  onDelete = { onDelete(session.id) },
              )
            }
          }
        }
      },
      confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
      dismissButton = {
        if (sessions.isNotEmpty()) {
          TextButton(onClick = onClearAll) { Text("Clear all") }
        }
      },
  )
}

@Composable
private fun ChatHistoryRow(
    session: SavedChatSummary,
    isCurrent: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
  val formattedTimestamp =
      remember(session.updatedAtEpochMs) {
        Instant.ofEpochMilli(session.updatedAtEpochMs).getStringOfPattern("MMM d, HH:mm")
      }
  Surface(
      color =
          if (isCurrent) MaterialTheme.colorScheme.secondaryContainer
          else MaterialTheme.colorScheme.surfaceContainerHigh,
      shape = RoundedCornerShape(10.dp),
      modifier = Modifier.fillMaxWidth().clickable(onClick = onSelect),
  ) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
            text = session.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "${session.contextLabel} · $formattedTimestamp",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
      }
      IconButton(onClick = onDelete) {
        Icon(
            Icons.Outlined.Delete,
            contentDescription = "Delete chat",
            modifier = Modifier.size(18.dp),
        )
      }
    }
  }
}

@Composable
private fun ToolEventChip(event: ChatItem.ToolEvent) {
  val (icon, tint) =
      when (event.status) {
        ChatItem.ToolEvent.Status.Running ->
            Icons.Filled.Build to MaterialTheme.colorScheme.onSurfaceVariant
        ChatItem.ToolEvent.Status.Success -> Icons.Filled.Check to MaterialTheme.colorScheme.primary
        ChatItem.ToolEvent.Status.Error -> Icons.Filled.Warning to MaterialTheme.colorScheme.error
      }
  var showDetails by remember { mutableStateOf(false) }
  Column(
      modifier =
          Modifier.fillMaxWidth().clickable { showDetails = !showDetails }.padding(vertical = 2.dp)
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
      Spacer(Modifier.width(6.dp))
      val summary = event.resultSummary?.let { " → $it" } ?: ""
      Text(
          text = "${event.label}$summary",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    if (showDetails) {
      val argText =
          event.args.entries
              .filter { (_, v) -> v != null && v.toString().isNotBlank() }
              .joinToString(", ") { (k, v) -> "$k=$v" }
      Text(
          text = "${event.toolName}($argText)",
          style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(start = 22.dp, top = 2.dp),
      )
    }
  }
}

@Composable
private fun TypingIndicator(color: Color) {
  val transition = rememberInfiniteTransition(label = "typing")
  Row(verticalAlignment = Alignment.CenterVertically) {
    repeat(3) { index ->
      val alpha by
          transition.animateFloat(
              initialValue = 0.2f,
              targetValue = 1f,
              animationSpec =
                  infiniteRepeatable(
                      animation = tween(durationMillis = 600, easing = LinearEasing),
                      repeatMode = RepeatMode.Reverse,
                      initialStartOffset = androidx.compose.animation.core.StartOffset(index * 150),
                  ),
              label = "dot$index",
          )
      Text(
          text = "•",
          style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
          color = color,
          modifier = Modifier.padding(horizontal = 2.dp).graphicsLayer { this.alpha = alpha },
      )
    }
  }
}

@Composable
private fun SuggestionRow(
    prompts: List<String>,
    enabled: Boolean,
    onPick: (String) -> Unit,
) {
  Row(
      modifier =
          Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    prompts.forEach { prompt ->
      SuggestionChip(
          onClick = { if (enabled) onPick(prompt) },
          label = { Text(prompt) },
          enabled = enabled,
      )
    }
  }
}

@Composable
private fun InputBar(
    isBusy: Boolean,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
) {
  var textState by remember { mutableStateOf(TextFieldValue("")) }
  val focusRequester = remember { FocusRequester() }
  val keyboardController = LocalSoftwareKeyboardController.current

  val send: () -> Unit = {
    val text = textState.text.trim()
    if (text.isNotBlank() && !isBusy) {
      onSend(text)
      textState = TextFieldValue("")
      keyboardController?.hide()
    }
  }

  Row(
      modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    OutlinedTextField(
        value = textState,
        onValueChange = { textState = it },
        modifier = Modifier.weight(1f).focusRequester(focusRequester),
        placeholder = { Text("Ask about your journal…") },
        maxLines = 4,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = { send() }),
    )
    Spacer(Modifier.width(4.dp))
    if (isBusy) {
      IconButton(onClick = onStop) {
        Box(contentAlignment = Alignment.Center) {
          CircularProgressIndicator(modifier = Modifier.size(36.dp), strokeWidth = 2.dp)
          Icon(Icons.Filled.Stop, contentDescription = "Stop", modifier = Modifier.size(18.dp))
        }
      }
    } else {
      IconButton(onClick = send, enabled = textState.text.isNotBlank()) {
        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
      }
    }
  }
}

internal fun sanitizeMarkdownTables(markdown: String): String {
  if (!markdown.contains('|')) return markdown
  val lines = markdown.lines()
  val result = StringBuilder(markdown.length)
  var inTable = false
  val tableLines = mutableListOf<String>()

  fun flushTable() {
    if (tableLines.isEmpty()) return
    val maxCols = tableLines.maxOf { line -> line.count { it == '|' } }
    val cellCount = tableLines.size * maxCols
    if (maxCols > 25 || cellCount > 400) {
      result.append("```\n")
      for (tl in tableLines) {
        result.append(tl).append('\n')
      }
      result.append("```\n")
    } else {
      for (tl in tableLines) {
        result.append(tl).append('\n')
      }
    }
    tableLines.clear()
  }

  for (line in lines) {
    val trimmed = line.trim()
    if (trimmed.startsWith('|') || (trimmed.contains('|') && trimmed.endsWith('|'))) {
      inTable = true
      tableLines.add(line)
    } else {
      if (inTable) {
        flushTable()
        inTable = false
      }
      result.append(line).append('\n')
    }
  }
  if (inTable) {
    flushTable()
  }
  return result.toString().trimEnd()
}
