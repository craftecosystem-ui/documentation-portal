package com.fieldrepository.app.ui.richtext

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.ui.RecordDictationButton
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field
import com.fieldrepository.app.ui.rememberRecordDictationAvailable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

private fun spanStyleFor(marks: Set<Mark>, linkColour: Color? = null): SpanStyle {
    val decorations = buildList {
        if (Mark.UNDERLINE in marks || linkColour != null) add(TextDecoration.Underline)
        if (Mark.STRIKETHROUGH in marks) add(TextDecoration.LineThrough)
    }
    return SpanStyle(
        color = linkColour ?: Color.Unspecified,
        fontWeight = if (Mark.BOLD in marks) FontWeight.Bold else null,
        fontStyle = if (Mark.ITALIC in marks) FontStyle.Italic else null,
        textDecoration = if (decorations.isEmpty()) null else TextDecoration.combine(decorations),
        fontFamily = if (Mark.CODE in marks) FontFamily.Monospace else null,
    )
}

private fun RichBlock.toAnnotatedString(linkColour: Color): AnnotatedString = buildAnnotatedString {
    for (span in spans) {
        val linked = if (span.link != null) linkColour else null
        if (span.marks.isEmpty() && linked == null) {
            append(span.text)
        } else {
            val start = length
            append(span.text)
            addStyle(spanStyleFor(span.marks, linked), start, length)
        }
    }
}

private fun RichBlock.toLinkedString(linkColour: Color): AnnotatedString = buildAnnotatedString {
    append(this@toLinkedString.toAnnotatedString(linkColour))
    var position = 0
    for (span in spans) {
        val end = position + span.text.length
        span.link?.let { addLink(LinkAnnotation.Url(it), position, end) }
        position = end
    }
}

private fun headingSize(level: Int): Int = when (level) {
    1 -> 22
    2 -> 19
    3 -> 17
    else -> 15
}

private fun blockTextStyle(block: RichBlock, base: Color, body: TextStyle): TextStyle {
    val alignment = when (block.align) {
        Align.CENTER -> TextAlign.Center
        Align.RIGHT -> TextAlign.End
        Align.JUSTIFY -> TextAlign.Justify
        else -> TextAlign.Start
    }
    return when (block.kind) {
        BlockKind.HEADING -> body.copy(
            fontSize = headingSize(block.level).sp,
            fontWeight = FontWeight.SemiBold,
            color = base,
            textAlign = alignment,
        )
        BlockKind.QUOTE -> body.copy(
            fontStyle = FontStyle.Italic,
            color = base.copy(alpha = 0.86f),
            textAlign = alignment,
        )
        else -> body.copy(color = base, textAlign = alignment)
    }
}

private data class TextEdit(val start: Int, val end: Int, val inserted: String)

private fun diffEdit(old: String, new: String): TextEdit? {
    if (old == new) return null
    var prefix = 0
    val maxPrefix = minOf(old.length, new.length)
    while (prefix < maxPrefix && old[prefix] == new[prefix]) prefix++
    if (prefix > 0 && prefix < maxPrefix && old[prefix - 1].isHighSurrogate()) prefix--

    var suffix = 0
    val maxSuffix = minOf(old.length - prefix, new.length - prefix)
    while (
        suffix < maxSuffix &&
        old[old.length - 1 - suffix] == new[new.length - 1 - suffix]
    ) suffix++
    if (suffix > 0 && suffix < maxSuffix && old[old.length - suffix].isLowSurrogate()) suffix--

    return TextEdit(
        start = prefix,
        end = old.length - suffix,
        inserted = new.substring(prefix, new.length - suffix),
    )
}

private fun TextEdit?.carry(offset: Int): Int {
    val edit = this ?: return offset
    return when {
        offset <= edit.start -> offset
        offset >= edit.end -> offset + edit.inserted.length - (edit.end - edit.start)
        else -> edit.start
    }
}

private data class FieldSeen(val text: String, val selection: TextRange)

private class BlockField(content: AnnotatedString, caret: Int) {
    val state = TextFieldState(content.text, TextRange(caret.coerceIn(0, content.length)))
    var seen = FieldSeen(content.text, state.selection)
    var shown: AnnotatedString = content
    var styled by mutableStateOf(content)
    val spans: OutputTransformation = BlockSpans(this)

    fun show(content: AnnotatedString, caret: Int) {
        val at = TextRange(caret.coerceIn(0, content.length))
        state.edit {
            if (asCharSequence().toString() != content.text) replace(0, length, content.text)
            selection = at
        }
        seen = FieldSeen(state.text.toString(), state.selection)
        shown = content
    }

    fun userChange(
        text: String,
        selection: TextRange,
        onTextEdit: (TextEdit) -> Unit,
        onSelectionChanged: (TextRange) -> Unit,
    ) {
        val now = FieldSeen(text, selection)
        if (now == seen) return
        val edit = diffEdit(seen.text, text)
        seen = now
        if (edit != null) {
            shown = AnnotatedString(text)
            onTextEdit(edit)
        } else {
            onSelectionChanged(selection)
        }
    }
}

private class BlockSpans(private val field: BlockField) : OutputTransformation {
    override fun TextFieldBuffer.transformOutput() {
        val styled = field.styled
        val edit = diffEdit(styled.text, asCharSequence().toString())
        for (span in styled.spanStyles) {
            val start = edit.carry(span.start).coerceIn(0, length)
            val end = edit.carry(span.end).coerceIn(0, length)
            if (start < end) addStyle(span.item, start, end)
        }
    }
}

private fun forEditing(doc: RichDoc): RichDoc =
    if (doc.blocks.isEmpty()) emptyDoc() else doc

private fun seedAsList(raw: JsonElement?, kind: BlockKind): RichDoc {
    val wasStoredDocument = raw != null && raw !is JsonPrimitive
    val doc = fromJson(raw)
    if (wasStoredDocument) return doc
    if (doc.blocks.isEmpty()) return RichDoc(listOf(RichBlock(kind = kind, level = 0)))
    return RichDoc(
        doc.blocks.map { block ->
            if (block.kind == BlockKind.PARAGRAPH) block.copy(kind = kind, level = 0) else block
        }
    )
}

private fun signatureOf(doc: RichDoc): String = docSignature(doc)

@Composable
fun RichTextEditor(
    value: JsonElement?,
    onChange: (JsonElement?) -> Unit,
    enabled: Boolean,
    label: String,
    help: String? = null,
    modifier: Modifier = Modifier,
    listKind: BlockKind? = null,
    dictate: Boolean = true,
    onError: (String) -> Unit = {},
) {
    val recogniserPresent = rememberRecordDictationAvailable()
    val dictationAvailable = dictate && recogniserPresent
    var doc by remember {
        mutableStateOf(forEditing(if (listKind != null) seedAsList(value, listKind) else fromJson(value)))
    }
    var selection by remember { mutableStateOf(collapsedAt(DocPoint(0, 0))) }
    var pendingMarks by remember { mutableStateOf<List<String>?>(null) }
    var focusedBlock by remember { mutableStateOf<Int?>(null) }
    var pendingFocus by remember { mutableStateOf<DocPoint?>(null) }
    var lastEmitted by remember { mutableStateOf(signatureOf(doc)) }

    var past by remember { mutableStateOf(listOf<Pair<RichDoc, DocRange>>()) }
    var future by remember { mutableStateOf(listOf<Pair<RichDoc, DocRange>>()) }
    var lastWasTyping by remember { mutableStateOf(false) }

    val linkColour = MaterialTheme.colorScheme.primary
    var linkTarget by remember { mutableStateOf<DocRange?>(null) }

    val fields = remember { mutableMapOf<Int, BlockField>() }
    val focusRequesters = remember { mutableStateMapOf<Int, FocusRequester>() }

    fun showDoc() {
        fields.forEach { (index, field) ->
            val block = doc.blocks.getOrNull(index) ?: return@forEach
            field.show(block.toAnnotatedString(linkColour), if (selection.focus.block == index) selection.focus.offset else 0)
        }
    }

    fun emit(next: RichDoc) {
        val signature = signatureOf(next)
        if (signature == lastEmitted) return
        lastEmitted = signature
        onChange(emittedValue(next))
    }

    fun commit(result: EditResult, moveFocus: Boolean, typing: Boolean = false) {
        val next = forEditing(result.doc)
        if (next == doc) return
        if (!(typing && lastWasTyping)) {
            past = (past + (doc to selection)).takeLast(200)
            future = emptyList()
        }
        lastWasTyping = typing
        doc = next
        selection = result.selection
        if (moveFocus) pendingFocus = selection.focus
        emit(next)
    }

    fun restore(snapshot: Pair<RichDoc, DocRange>) {
        doc = snapshot.first
        selection = snapshot.second
        pendingFocus = snapshot.second.focus
        lastWasTyping = false
        showDoc()
        emit(snapshot.first)
    }

    LaunchedEffect(value) {
        val incoming = forEditing(fromJson(value))
        if (signatureOf(incoming) != lastEmitted) {
            doc = incoming
            lastEmitted = signatureOf(incoming)
            selection = normaliseRange(incoming, selection)
            showDoc()
        }
    }

    LaunchedEffect(pendingFocus, doc.blocks.size) {
        val target = pendingFocus ?: return@LaunchedEffect
        val requester = focusRequesters[target.block] ?: return@LaunchedEffect
        pendingFocus = null
        val _ = attempt { requester.requestFocus() }
        fields[target.block]?.show(
            doc.blocks.getOrNull(target.block)?.toAnnotatedString(linkColour) ?: AnnotatedString(""),
            target.offset,
        )
    }

    val toolbar = toolbarState(doc, selection, pendingMarks)

    Column(modifier = modifier.fillMaxWidth()) {
        if (label.isNotBlank()) {
            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
        }

        if (focusedBlock != null && enabled) {
            RichTextToolbar(
                state = toolbar,
                canUndo = past.isNotEmpty(),
                canRedo = future.isNotEmpty(),
                onMark = { mark ->
                    val range = selection
                    if (range.isCollapsed()) {
                        val block = doc.blocks.getOrNull(range.focus.block)
                        val base = pendingMarks ?: block?.let { marksAt(it, range.focus.offset) } ?: emptyList()
                        pendingMarks = if (mark in base) base - mark else (base + mark).sorted()
                    } else {
                        commit(toggleMark(doc, range, mark), moveFocus = false)
                    }
                },
                onBlockKind = { kind, level ->
                    val alreadyThis = toolbar.kind == kind &&
                        (kind != BlockKind.HEADING.name || toolbar.level == level)
                    val target = if (alreadyThis) BlockKind.PARAGRAPH.name else kind
                    val targetLevel = if (alreadyThis) 0 else level
                    commit(setBlockKind(doc, selection, target, targetLevel), false)
                },
                onIndent = { delta -> commit(shiftIndent(doc, selection, delta), false) },
                onAlign = { align -> commit(setAlign(doc, selection, align), false) },
                onClear = {
                    pendingMarks = null
                    commit(clearFormatting(doc, selection), false)
                },
                onUndo = {
                    past.lastOrNull()?.let { snapshot ->
                        future = future + (doc to selection)
                        past = past.dropLast(1)
                        restore(snapshot)
                    }
                },
                onRedo = {
                    future.lastOrNull()?.let { snapshot ->
                        past = past + (doc to selection)
                        future = future.dropLast(1)
                        restore(snapshot)
                    }
                },
                onLink = { linkTarget = selection },
                onInsertImage = null,
            )
            if (dictationAvailable) {
                var heard by remember { mutableStateOf("") }
                RecordDictationButton(
                    enabled = enabled,
                    onPartial = { heard = it },
                    onCommit = { spoken ->
                        heard = ""
                        val phrase = spoken.trim()
                        if (phrase.isNotEmpty()) {
                            val range = selection
                            val block = doc.blocks.getOrNull(range.focus.block)
                            val before = block?.text?.take(range.focus.offset).orEmpty()
                            val joiner = if (before.isEmpty() || before.last().isWhitespace()) "" else " "
                            val marks = pendingMarks
                                ?: block?.let { marksAt(it, range.focus.offset) }
                                ?: emptyList()
                            commit(insertText(doc, range, joiner + phrase, marks), moveFocus = false)
                        }
                    },
                    onError = {
                        heard = ""
                        onError(it)
                    },
                )
                if (heard.isNotBlank()) {
                    Text(heard, color = MaterialTheme.field.muted, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        linkTarget?.let { target ->
            RichTextLinkDialog(
                initialLink = linkAt(doc, target),
                needsText = linkTargetRange(doc, target).isCollapsed(),
                onSave = { link, words ->
                    linkTarget = null
                    commit(insertLink(doc, target, link, words), moveFocus = true)
                },
                onRemove = {
                    linkTarget = null
                    commit(applyLink(doc, target, null), moveFocus = true)
                },
                onDismiss = {
                    linkTarget = null
                    pendingFocus = target.focus
                },
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    width = 1.dp,
                    color = if (focusedBlock != null) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(10.dp),
                )
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val numbers = orderedNumbers(doc)
            doc.blocks.forEachIndexed { index, block ->
                val requester = remember(index) { FocusRequester() }
                SideEffect { focusRequesters[index] = requester }
                RichTextBlockRow(
                    block = block,
                    ordinal = numbers.getOrNull(index),
                    enabled = enabled,
                    focusRequester = requester,
                    field = remember(index) {
                        fields.getOrPut(index) {
                            BlockField(
                                block.toAnnotatedString(linkColour),
                                if (selection.focus.block == index) selection.focus.offset else 0,
                            )
                        }
                    },
                    caret = if (selection.focus.block == index) selection.focus.offset else null,
                    onRemoveImage = { commit(removeImage(doc, index), moveFocus = true) },
                    onWidthStep = { delta -> commit(setImageWidth(doc, index, delta), moveFocus = false) },
                    onFocused = { focused ->
                        if (focused) {
                            focusedBlock = index
                            selection = collapsedAt(
                                DocPoint(index, fields[index]?.state?.selection?.start ?: 0),
                            )
                        } else if (focusedBlock == index) {
                            focusedBlock = null
                            pendingMarks = null
                        }
                    },
                    onSelectionChanged = { range ->
                        val moved = selection.focus.block != index ||
                            selection.focus.offset != range.start ||
                            selection.anchor.offset != range.end
                        selection = DocRange(DocPoint(index, range.start), DocPoint(index, range.end))
                        if (moved) pendingMarks = null
                    },
                    onTextEdit = { edit ->
                        val range = DocRange(DocPoint(index, edit.start), DocPoint(index, edit.end))
                        val marks = pendingMarks
                            ?: doc.blocks.getOrNull(index)?.let { marksAt(it, edit.start) }
                            ?: emptyList()
                        pendingMarks = null
                        val typed = insertText(doc, range, edit.inserted, marks)
                        val ruled = if (edit.inserted == " ") applyInputRule(typed.doc, typed.selection) else null
                        commit(ruled ?: typed, moveFocus = ruled != null, typing = ruled == null)
                    },
                    onEnter = { commit(splitBlock(doc, selection), moveFocus = true) },
                    onBackspaceAtStart = { commit(deleteBackward(doc, selection), moveFocus = true) },
                    onIndent = { delta ->
                        if (canShiftIndent(doc, selection, delta)) {
                            commit(shiftIndent(doc, selection, delta), false)
                        }
                    },
                )
            }
        }

        if (!help.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun RichTextBlockRow(
    block: RichBlock,
    ordinal: Int?,
    enabled: Boolean,
    focusRequester: FocusRequester,
    field: BlockField,
    caret: Int?,
    onRemoveImage: () -> Unit,
    onWidthStep: (Float) -> Unit,
    onFocused: (Boolean) -> Unit,
    onSelectionChanged: (TextRange) -> Unit,
    onTextEdit: (TextEdit) -> Unit,
    onEnter: () -> Unit,
    onBackspaceAtStart: () -> Unit,
    onIndent: (Int) -> Unit,
) {
    val linkColour = MaterialTheme.colorScheme.primary
    val annotated = block.toAnnotatedString(linkColour)
    val colour = MaterialTheme.colorScheme.onSurface
    val textEdited by rememberUpdatedState(onTextEdit)
    val selectionChanged by rememberUpdatedState(onSelectionChanged)

    val typed = remember(field) {
        object : InputTransformation {
            override fun TextFieldBuffer.transformInput() {
                field.userChange(asCharSequence().toString(), selection, textEdited, selectionChanged)
            }
        }
    }
    SideEffect { field.styled = annotated }

    LaunchedEffect(field) {
        snapshotFlow { FieldSeen(field.state.text.toString(), field.state.selection) }
            .collect { now -> field.userChange(now.text, now.selection, textEdited, selectionChanged) }
    }
    LaunchedEffect(annotated) {
        val state = field.state
        if (state.composition != null) return@LaunchedEffect
        if (state.text.toString() != field.seen.text) return@LaunchedEffect
        if (field.shown != annotated) field.show(annotated, caret ?: state.selection.start)
    }

    if (block.kind == BlockKind.IMAGE) {
        InlinePhotograph(
            block = block,
            enabled = enabled,
            onRemove = onRemoveImage,
            onWidthStep = onWidthStep,
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = (block.level.coerceIn(0, 3) * 16).dp),
        verticalAlignment = Alignment.Top,
    ) {
        when {
            block.kind == BlockKind.BULLET_ITEM -> {
                Text("•", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(end = 8.dp, top = 2.dp))
            }
            block.kind == BlockKind.ORDERED_ITEM -> {
                Text(
                    "${ordinal ?: 1}.",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(end = 8.dp, top = 2.dp),
                )
            }
            block.kind == BlockKind.QUOTE -> {
                Box(
                    Modifier
                        .padding(end = 10.dp, top = 3.dp)
                        .width(3.dp)
                        .height(18.dp)
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)),
                )
            }
        }

        if (!enabled && block.spans.any { it.link != null }) {
            BasicText(
                text = block.toLinkedString(linkColour),
                style = blockTextStyle(block, colour, MaterialTheme.typography.bodyLarge),
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            BasicTextField(
                state = field.state,
                inputTransformation = typed,
                outputTransformation = field.spans,
                enabled = enabled,
                textStyle = blockTextStyle(block, colour, MaterialTheme.typography.bodyLarge),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .onFocusChanged { onFocused(it.isFocused) }
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.Enter, Key.NumPadEnter -> {
                                onEnter()
                                true
                            }
                            Key.Backspace -> {
                                val current = field.state.selection
                                if (current.collapsed && current.start == 0) {
                                    onBackspaceAtStart()
                                    true
                                } else {
                                    false
                                }
                            }
                            Key.Tab -> {
                                if (block.kind.isListItem) {
                                    onIndent(if (event.isShiftPressed) -1 else 1)
                                    true
                                } else {
                                    false
                                }
                            }
                            else -> false
                        }
                    },
            )
        }
    }
}

val LocalRichMediaUrl = staticCompositionLocalOf<(suspend (String) -> String?)?> { null }

@Composable
private fun InlinePhotograph(
    block: RichBlock,
    enabled: Boolean,
    onRemove: () -> Unit,
    onWidthStep: (Float) -> Unit,
) {
    val caption = block.text.trim()
    val resolve = LocalRichMediaUrl.current
    var imageUrl by remember(block.media) { mutableStateOf<String?>(null) }
    LaunchedEffect(block.media) {
        val id = block.media
        imageUrl = if (resolve != null && !id.isNullOrBlank()) attempt { resolve(id) }.getOrNull() else null
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        imageUrl?.let { url ->
            AsyncImage(
                model = url,
                contentDescription = caption.ifEmpty { "Photograph" },
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth(fraction = (block.widthPct / 100f).coerceIn(0.2f, 1f))
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp)),
            )
        }
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Icon(
                Icons.Filled.Image,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp).padding(top = 1.dp),
            )
            Column {
                Text(
                    caption.ifEmpty { "Photograph — the line below is its caption" },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                if (imageUrl == null) {
                    Text(
                        "Photo in this answer.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (enabled) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    "${block.widthPct.toInt()}% of the page width",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(4.dp))
                IconButton(
                    onClick = { onWidthStep(-IMAGE_WIDTH_STEP_PCT) },
                    enabled = block.widthPct > IMAGE_MIN_WIDTH_PCT,
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        Icons.Filled.Remove,
                        contentDescription = "Narrower",
                        modifier = Modifier.size(16.dp),
                    )
                }
                IconButton(
                    onClick = { onWidthStep(IMAGE_WIDTH_STEP_PCT) },
                    enabled = block.widthPct < IMAGE_MAX_WIDTH_PCT,
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = "Wider",
                        modifier = Modifier.size(16.dp),
                    )
                }
                IconButton(onClick = onRemove, modifier = Modifier.size(30.dp)) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Remove photograph",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}
