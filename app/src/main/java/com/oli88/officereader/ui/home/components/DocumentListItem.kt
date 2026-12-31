package com.oli88.officereader.ui.home.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.oli88.officereader.R
import com.oli88.officereader.model.DocumentFile
import com.oli88.officereader.model.DocumentType
import com.oli88.officereader.ui.theme.ExcelAccentDark
import com.oli88.officereader.ui.theme.ExcelAccentLight
import com.oli88.officereader.ui.theme.ExcelContainerDark
import com.oli88.officereader.ui.theme.ExcelContainerLight
import com.oli88.officereader.ui.theme.PdfAccentDark
import com.oli88.officereader.ui.theme.PdfAccentLight
import com.oli88.officereader.ui.theme.PdfContainerDark
import com.oli88.officereader.ui.theme.PdfContainerLight
import com.oli88.officereader.ui.theme.PowerPointAccentDark
import com.oli88.officereader.ui.theme.PowerPointAccentLight
import com.oli88.officereader.ui.theme.PowerPointContainerDark
import com.oli88.officereader.ui.theme.PowerPointContainerLight
import com.oli88.officereader.ui.theme.TextAccentDark
import com.oli88.officereader.ui.theme.TextAccentLight
import com.oli88.officereader.ui.theme.TextContainerDark
import com.oli88.officereader.ui.theme.TextContainerLight
import com.oli88.officereader.ui.theme.WordAccentDark
import com.oli88.officereader.ui.theme.WordAccentLight
import com.oli88.officereader.ui.theme.WordContainerDark
import com.oli88.officereader.ui.theme.WordContainerLight
import com.oli88.officereader.util.FileFormatters

private val IconBadgeShape = RoundedCornerShape(12.dp)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DocumentListItem(
    document: DocumentFile,
    isPinned: Boolean,
    onClick: (DocumentFile) -> Unit,
    onTogglePin: (DocumentFile) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = isSystemInDarkTheme()
    val visualStyle = remember(document.type, isDark) {
        document.type.toVisualStyle(isDark)
    }
    val metadataLine = remember(document.sizeBytes, document.lastModifiedMillis) {
        val formattedSize = FileFormatters.formatFileSize(document.sizeBytes)
        val formattedDate = FileFormatters.formatLastModified(document.lastModifiedMillis)
        "$formattedSize • $formattedDate"
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = { onClick(document) },
                onLongClick = { onTogglePin(document) }
            )
            .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(IconBadgeShape)
                .background(visualStyle.containerColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = visualStyle.icon,
                contentDescription = stringResource(document.type.labelResId),
                tint = visualStyle.iconTint,
                modifier = Modifier.size(24.dp)
            )
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = document.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = metadataLine,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        IconButton(
            onClick = { onTogglePin(document) },
            modifier = Modifier.size(40.dp)
        ) {
            if (isPinned) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = stringResource(R.string.unpin_document_content_description),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(16.dp)
                    )
                }
            } else {
                Icon(
                    imageVector = Icons.Outlined.PushPin,
                    contentDescription = stringResource(R.string.pin_document_content_description),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

private data class DocumentVisualStyle(
    val icon: ImageVector,
    val iconTint: Color,
    val containerColor: Color
)

private fun DocumentType.toVisualStyle(isDark: Boolean): DocumentVisualStyle = when (this) {
    DocumentType.PDF -> DocumentVisualStyle(
        icon = Icons.Rounded.PictureAsPdf,
        iconTint = if (isDark) PdfAccentDark else PdfAccentLight,
        containerColor = if (isDark) PdfContainerDark else PdfContainerLight
    )
    DocumentType.WORD -> DocumentVisualStyle(
        icon = Icons.Rounded.Description,
        iconTint = if (isDark) WordAccentDark else WordAccentLight,
        containerColor = if (isDark) WordContainerDark else WordContainerLight
    )
    DocumentType.EXCEL -> DocumentVisualStyle(
        icon = Icons.Rounded.TableChart,
        iconTint = if (isDark) ExcelAccentDark else ExcelAccentLight,
        containerColor = if (isDark) ExcelContainerDark else ExcelContainerLight
    )
    DocumentType.POWERPOINT -> DocumentVisualStyle(
        icon = Icons.Rounded.Slideshow,
        iconTint = if (isDark) PowerPointAccentDark else PowerPointAccentLight,
        containerColor = if (isDark) PowerPointContainerDark else PowerPointContainerLight
    )
    DocumentType.TEXT -> DocumentVisualStyle(
        icon = Icons.AutoMirrored.Rounded.Article,
        iconTint = if (isDark) TextAccentDark else TextAccentLight,
        containerColor = if (isDark) TextContainerDark else TextContainerLight
    )
}
