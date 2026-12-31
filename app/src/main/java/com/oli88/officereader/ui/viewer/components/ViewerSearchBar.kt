package com.oli88.officereader.ui.viewer.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.oli88.officereader.R
import com.oli88.officereader.data.parser.DocxTextRun

// Chrome-style inline search highlight colors shared across all text/office viewers.
val ChromeHighlightBackground = Color(0xFFFFEB3B)
val ChromeHighlightForeground = Color.Black
val ChromeActiveHighlightBackground = Color(0xFFFF9800)
val ChromeActiveHighlightForeground = Color.Black

@Immutable
data class SearchMatch(
    val itemIndex: Int,
    val subIndex: Int = 0,
    val charStart: Int = 0
)

/**
 * Compact Material 3 inline search bar for fast Ctrl+F navigation inside document viewers.
 */
@Composable
fun ViewerSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    currentMatchIndex: Int,
    totalMatches: Int,
    onPreviousMatch: () -> Unit,
    onNextMatch: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusRequester = remember { FocusRequester() }
    val textStyle = MaterialTheme.typography.bodyMedium.copy(
        color = MaterialTheme.colorScheme.onSurface
    )

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 1.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = stringResource(R.string.viewer_search_placeholder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                    singleLine = true,
                    textStyle = textStyle,
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            if (totalMatches > 0) onNextMatch()
                        }
                    )
                )
            }

            if (query.isNotEmpty()) {
                Spacer(modifier = Modifier.width(8.dp))
                val displayedIndex = if (totalMatches > 0) currentMatchIndex + 1 else 0
                Text(
                    text = stringResource(
                        R.string.viewer_search_match_count,
                        displayedIndex,
                        totalMatches
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }

            IconButton(
                onClick = onPreviousMatch,
                enabled = totalMatches > 0,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowUp,
                    contentDescription = stringResource(R.string.viewer_search_previous_match),
                    modifier = Modifier.size(22.dp)
                )
            }

            IconButton(
                onClick = onNextMatch,
                enabled = totalMatches > 0,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.viewer_search_next_match),
                    modifier = Modifier.size(22.dp)
                )
            }

            IconButton(
                onClick = onClose,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.viewer_search_close),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/**
 * Builds an [AnnotatedString] with inline highlight spans for all case-insensitive occurrences of [query].
 */
fun buildHighlightedText(
    text: String,
    query: String,
    highlightBackground: Color,
    highlightForeground: Color,
    activeBackground: Color,
    activeForeground: Color,
    activeMatchCharStart: Int = -1
): AnnotatedString {
    if (query.isEmpty() || text.isEmpty()) return AnnotatedString(text)

    val queryLen = query.length
    return buildAnnotatedString {
        append(text)
        var startIndex = 0
        while (startIndex <= text.length - queryLen) {
            val found = text.indexOf(query, startIndex = startIndex, ignoreCase = true)
            if (found < 0) break
            val isActive = found == activeMatchCharStart
            addStyle(
                style = SpanStyle(
                    background = if (isActive) activeBackground else highlightBackground,
                    color = if (isActive) activeForeground else highlightForeground,
                    fontWeight = if (isActive) FontWeight.SemiBold else null
                ),
                start = found,
                end = found + queryLen
            )
            startIndex = found + queryLen
        }
    }
}

/**
 * Builds an [AnnotatedString] from DOCX runs preserving bold/italic styles while overlaying search highlights.
 */
fun buildHighlightedDocxParagraph(
    runs: List<DocxTextRun>,
    query: String,
    highlightBackground: Color,
    highlightForeground: Color,
    activeBackground: Color,
    activeForeground: Color,
    activeMatchCharStart: Int = -1
): AnnotatedString {
    return buildAnnotatedString {
        var cursor = 0
        val plainBuilder = StringBuilder()
        for (run in runs) {
            val start = cursor
            append(run.text)
            plainBuilder.append(run.text)
            cursor += run.text.length
            if (run.isBold || run.isItalic) {
                addStyle(
                    style = SpanStyle(
                        fontWeight = if (run.isBold) FontWeight.Bold else null,
                        fontStyle = if (run.isItalic) FontStyle.Italic else null
                    ),
                    start = start,
                    end = cursor
                )
            }
        }

        if (query.isNotEmpty() && plainBuilder.isNotEmpty()) {
            val fullText = plainBuilder.toString()
            val queryLen = query.length
            var searchIndex = 0
            while (searchIndex <= fullText.length - queryLen) {
                val found = fullText.indexOf(query, startIndex = searchIndex, ignoreCase = true)
                if (found < 0) break
                val isActive = found == activeMatchCharStart
                addStyle(
                    style = SpanStyle(
                        background = if (isActive) activeBackground else highlightBackground,
                        color = if (isActive) activeForeground else highlightForeground
                    ),
                    start = found,
                    end = found + queryLen
                )
                searchIndex = found + queryLen
            }
        }
    }
}
