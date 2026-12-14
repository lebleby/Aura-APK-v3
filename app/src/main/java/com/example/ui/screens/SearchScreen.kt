package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.DownloadTaskItem
import com.example.data.HomeFeedSectionType
import com.example.data.Mp3Quality
import com.example.data.YouTubeTrackResult
import com.example.player.PreviewPlayerState
import com.example.ui.HomeFeedUiState
import com.example.ui.SearchUiState
import com.example.ui.components.AuraFormatters
import com.example.ui.components.CompactMultiDownloadBanner
import com.example.ui.components.FavoriteHeartButton

/**
 * YouTube arama çubuğu, arama geçmişi, canlı öneriler, sonsuz sayfalama, favori ve çalma listesi eylemlerini içeren ekran.
 * Arama temizlendiğinde veya henüz arama yapılmadığında varsayılan olarak Ana Sayfa akışını gösterir.
 */
@Composable
fun SearchScreen(
    searchState: SearchUiState,
    homeState: HomeFeedUiState = HomeFeedUiState(),
    searchHistory: List<String>,
    previewState: PreviewPlayerState,
    activeDownloads: List<DownloadTaskItem>,
    favoriteKeys: Set<String>,
    defaultMp3Quality: Mp3Quality = Mp3Quality.Q192,
    hasMiniPlayer: Boolean,
    onQueryChanged: (String) -> Unit,
    onClearQuery: () -> Unit,
    onFillQueryOnly: (String) -> Unit,
    onSubmitSearch: (String?) -> Unit,
    onRemoveHistoryItem: (String) -> Unit,
    onClearAllHistory: () -> Unit,
    onLoadMore: () -> Unit,
    onPreviewClick: (YouTubeTrackResult) -> Unit,
    onRefreshHomeFeed: () -> Unit = {},
    onLoadMoreHomeSection: (HomeFeedSectionType) -> Unit = {},
    onHomePreviewTrack: (YouTubeTrackResult, List<YouTubeTrackResult>) -> Unit = { _, _ -> },
    onDownloadMp3: (YouTubeTrackResult) -> Unit,
    onOpenMp4Sheet: (YouTubeTrackResult) -> Unit,
    onToggleFavorite: (YouTubeTrackResult) -> Unit,
    onAddToPlaylist: (YouTubeTrackResult) -> Unit,
    onOpenDownloadsSheet: () -> Unit = {},
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val listState = rememberLazyListState()
    var isSearchFocused by remember { mutableStateOf(false) }

    val shouldLoadMore by remember(searchState.results.size, searchState.nextPage, searchState.isLoadingMore) {
        derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            searchState.nextPage != null &&
                !searchState.isLoadingMore &&
                searchState.results.isNotEmpty() &&
                lastVisible >= searchState.results.lastIndex - 2
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) {
            onLoadMore()
        }
    }

    // Sonuç listesi kaydırıldığında yazılım klavyesini ve açılır menüyü otomatik gizle
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            isSearchFocused = false
            keyboardController?.hide()
            focusManager.clearFocus()
        }
    }

    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        isSearchFocused = false
                        keyboardController?.hide()
                        focusManager.clearFocus()
                    }
                )
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
        ) {
        // Üst başlık: Birleşik Aura logosu, akıllı MP3 kalite göstergesi ve Ayarlar dişli ikonu
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Surface(
                shape = CircleShape,
                shadowElevation = 3.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.size(36.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_aura_logo),
                    contentDescription = stringResource(R.string.app_name),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.weight(1f)
            )
            Surface(
                onClick = onOpenSettings,
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 1.dp,
                modifier = Modifier
                    .padding(end = 6.dp)
                    .testTag("smart_mp3_quality_indicator")
            ) {
                Text(
                    text = if (defaultMp3Quality == Mp3Quality.Q128) {
                        stringResource(R.string.smart_mp3_quality_fast_badge)
                    } else {
                        stringResource(R.string.smart_mp3_quality_badge, defaultMp3Quality.kbps)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("settings_gear_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = stringResource(R.string.nav_settings)
                )
            }
        }

        // Arama Çubuğu
        OutlinedTextField(
            value = searchState.query,
            onValueChange = onQueryChanged,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .onFocusChanged { focusState ->
                    isSearchFocused = focusState.isFocused
                }
                .testTag("search_input_field"),
            placeholder = {
                Text(
                    text = stringResource(R.string.search_hint),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            leadingIcon = {
                IconButton(
                    onClick = {
                        isSearchFocused = false
                        keyboardController?.hide()
                        focusManager.clearFocus()
                        onSubmitSearch(null)
                    },
                    modifier = Modifier.testTag("search_submit_icon_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = stringResource(R.string.search_button)
                    )
                }
            },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (searchState.query.isNotEmpty() || searchState.hasSearched) {
                        IconButton(
                            onClick = {
                                isSearchFocused = false
                                keyboardController?.hide()
                                focusManager.clearFocus()
                                onClearQuery()
                            },
                            modifier = Modifier.testTag("clear_search_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.search_clear)
                            )
                        }
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    isSearchFocused = false
                    keyboardController?.hide()
                    focusManager.clearFocus()
                    onSubmitSearch(null)
                }
            )
        )

        // Arama Geçmişi Açılır Listesi (Çubuk boşken odaklandığında)
        if (isSearchFocused && searchState.query.isBlank()) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .heightIn(max = 300.dp)
                    .testTag("search_history_card"),
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.search_history_title),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        if (searchHistory.isNotEmpty()) {
                            TextButton(
                                onClick = onClearAllHistory,
                                modifier = Modifier.testTag("search_history_clear_all")
                            ) {
                                Text(
                                    text = stringResource(R.string.search_history_clear_all),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }

                    if (searchHistory.isEmpty()) {
                        Text(
                            text = stringResource(R.string.search_history_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 22.dp)
                                .testTag("search_history_empty_text")
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 248.dp)
                        ) {
                            itemsIndexed(
                                items = searchHistory,
                                key = { _, q -> q }
                            ) { idx, historyQuery ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            isSearchFocused = false
                                            keyboardController?.hide()
                                            focusManager.clearFocus()
                                            onSubmitSearch(historyQuery)
                                        }
                                        .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                                        .testTag("search_history_item_$idx")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.History,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = historyQuery,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { onRemoveHistoryItem(historyQuery) },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("search_history_remove_$idx")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.delete_action),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                if (idx < searchHistory.lastIndex) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Canlı Arama Önerileri Açılır Listesi (2+ karakter yazıldığında)
        if (searchState.query.isNotBlank() && searchState.suggestions.isNotEmpty()) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .heightIn(max = 300.dp)
                    .testTag("search_suggestions_card"),
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp)
                ) {
                    itemsIndexed(
                        items = searchState.suggestions,
                        key = { idx, item -> "${idx}_$item" }
                    ) { idx, suggestion ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    isSearchFocused = false
                                    keyboardController?.hide()
                                    focusManager.clearFocus()
                                    onSubmitSearch(suggestion)
                                }
                                .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                                .testTag("search_suggestion_$idx")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = suggestion,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { onFillQueryOnly(suggestion) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("search_suggestion_fill_$idx")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.NorthWest,
                                    contentDescription = stringResource(R.string.search_fill_suggestion),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        if (idx < searchState.suggestions.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        }
                    }
                }
            }
        }

        // Çoklu İndirmeler İçin Kompakt Özet Banner (Dokunulunca Alt Sayfa Açar)
        CompactMultiDownloadBanner(
            tasks = activeDownloads,
            onClick = onOpenDownloadsSheet
        )

        // Ana içerik alanı (Yükleniyor / Boş Durum / Sonuç Listesi)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when {
                searchState.isSearching -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
                !searchState.hasSearched || searchState.query.isBlank() -> {
                    HomeFeedContent(
                        homeState = homeState,
                        previewState = previewState,
                        favoriteKeys = favoriteKeys,
                        hasMiniPlayer = hasMiniPlayer,
                        onRefresh = onRefreshHomeFeed,
                        onLoadMoreSection = onLoadMoreHomeSection,
                        onPreviewTrack = onHomePreviewTrack,
                        onDownloadMp3 = onDownloadMp3,
                        onOpenMp4Sheet = onOpenMp4Sheet,
                        onToggleFavorite = onToggleFavorite,
                        onAddToPlaylist = onAddToPlaylist
                    )
                }
                searchState.results.isEmpty() -> {
                    Text(
                        text = searchState.errorMessage ?: stringResource(R.string.search_no_results),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp)
                    )
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 12.dp,
                            bottom = (if (hasMiniPlayer) 96.dp else 20.dp) + navBarBottom
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("search_results_list")
                    ) {
                        items(
                            items = searchState.results,
                            key = { it.videoWatchUrl }
                        ) { track ->
                            val isActivePreview =
                                previewState.activeTrack?.videoWatchUrl == track.videoWatchUrl
                            SearchTrackCard(
                                track = track,
                                isActivePreview = isActivePreview,
                                isPreviewPlaying = isActivePreview && previewState.isPlaying,
                                isPreviewBuffering = isActivePreview && previewState.isBuffering,
                                isFavorite = track.videoWatchUrl in favoriteKeys,
                                onCardClick = { onDownloadMp3(track) },
                                onPreviewClick = { onPreviewClick(track) },
                                onDownloadVideoClick = { onOpenMp4Sheet(track) },
                                onToggleFavorite = { onToggleFavorite(track) },
                                onAddToPlaylist = { onAddToPlaylist(track) }
                            )
                        }

                        if (searchState.isLoadingMore) {
                            item(key = "pagination_loader") {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 14.dp)
                                        .testTag("pagination_loading_indicator")
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = stringResource(R.string.search_loading_more),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

/**
 * Henüz arama yapılmadığında gösterilen stüdyo tarzı boş durum bileşeni.
 */
@Composable
private fun SearchEmptyHeroState(modifier: Modifier = Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.padding(horizontal = 24.dp)
    ) {
        Surface(
            shape = CircleShape,
            shadowElevation = 6.dp,
            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
            modifier = Modifier.size(92.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_aura_logo),
                contentDescription = stringResource(R.string.app_name),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
            )
        }
        Spacer(Modifier.height(24.dp))
        Text(
            text = stringResource(R.string.search_empty_title),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.search_empty_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 360.dp)
        )
    }
}

/**
 * Her bir YouTube arama sonucu için küçük resim, başlık, kanal, süre, favori, çalma listesi ve önizleme/indirme eylemlerini gösteren kart.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SearchTrackCard(
    track: YouTubeTrackResult,
    isActivePreview: Boolean,
    isPreviewPlaying: Boolean,
    isPreviewBuffering: Boolean,
    isFavorite: Boolean,
    onCardClick: () -> Unit,
    onPreviewClick: () -> Unit,
    onDownloadVideoClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = onCardClick,
                onLongClick = onAddToPlaylist
            )
            .testTag("search_result_card_${track.id}"),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(
            width = 1.dp,
            color = if (isActivePreview) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp)
        ) {
            // Küçük resim ve süre etiketi
            Box(
                modifier = Modifier
                    .width(112.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                AsyncImage(
                    model = track.thumbnailUrl,
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                if (track.durationSeconds > 0) {
                    Surface(
                        color = MaterialTheme.colorScheme.background.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp)
                    ) {
                        Text(
                            text = AuraFormatters.formatDurationSeconds(track.durationSeconds),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
                if (isActivePreview) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(4.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.preview_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.width(10.dp))

            // Başlık, kanal adı ve aksiyon düğmeleri
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = track.channelName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Ses Önizleme butonu
                    IconButton(
                        onClick = onPreviewClick,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("preview_button_${track.id}")
                    ) {
                        if (isPreviewBuffering) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = if (isPreviewPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPreviewPlaying) {
                                    stringResource(R.string.preview_pause)
                                } else {
                                    stringResource(R.string.preview_play)
                                },
                                tint = if (isActivePreview) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                    }

                    // MP4 Video İndirme ikonu
                    IconButton(
                        onClick = onDownloadVideoClick,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("video_download_button_${track.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Videocam,
                            contentDescription = stringResource(R.string.download_video_action),
                            tint = MaterialTheme.colorScheme.secondary
                        )
                    }

                    // MP3 İndirme ikonu
                    IconButton(
                        onClick = onCardClick,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("audio_download_button_${track.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = stringResource(R.string.download_audio_action),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    // Favori kalp ikonu
                    FavoriteHeartButton(
                        isFavorite = isFavorite,
                        onClick = onToggleFavorite,
                        testTagValue = "search_favorite_button_${track.id}"
                    )

                    // Üç nokta menü -> "Çalma listesine ekle"
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("search_more_button_${track.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = stringResource(R.string.more_options),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.add_to_playlist)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                        contentDescription = null
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onAddToPlaylist()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
