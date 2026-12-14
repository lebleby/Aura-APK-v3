package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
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
import com.example.ui.components.AuraFormatters
import com.example.ui.components.CompactMultiDownloadBanner
import com.example.ui.theme.LocalAuraThemeExtras

/**
 * YouTube Music tarzı Ana Sayfa ekranı:
 * "Hızlı Seçimler", "Senin İçin" ve "Yeni Çıkanlar" yatay öneri bölümlerini sunar.
 */
@Composable
fun HomeScreen(
    homeState: HomeFeedUiState,
    previewState: PreviewPlayerState,
    activeDownloads: List<DownloadTaskItem>,
    favoriteKeys: Set<String>,
    defaultMp3Quality: Mp3Quality,
    hasMiniPlayer: Boolean,
    onRefresh: () -> Unit,
    onLoadMoreSection: (HomeFeedSectionType) -> Unit = {},
    onPreviewTrack: (YouTubeTrackResult, List<YouTubeTrackResult>) -> Unit,
    onDownloadMp3: (YouTubeTrackResult) -> Unit,
    onOpenMp4Sheet: (YouTubeTrackResult) -> Unit,
    onToggleFavorite: (YouTubeTrackResult) -> Unit,
    onAddToPlaylist: (YouTubeTrackResult) -> Unit,
    onOpenDownloadsSheet: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("home_screen")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 960.dp)
        ) {
            // Üst başlık: Aura logosu, Ana Sayfa başlığı, MP3 kalite rozeti, Yenile ve Ayarlar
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
                    text = stringResource(R.string.nav_home),
                    style = MaterialTheme.typography.headlineMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    onClick = onOpenSettings,
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 1.dp,
                    modifier = Modifier
                        .padding(end = 4.dp)
                        .testTag("home_mp3_quality_indicator")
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
                    onClick = onRefresh,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("home_refresh_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.home_refresh)
                    )
                }
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("home_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = stringResource(R.string.nav_settings)
                    )
                }
            }

            // Çoklu indirmeler için tekil kompakt özet banner (tıklanınca BottomSheet açar)
            CompactMultiDownloadBanner(
                tasks = activeDownloads,
                onClick = onOpenDownloadsSheet
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                HomeFeedContent(
                    homeState = homeState,
                    previewState = previewState,
                    favoriteKeys = favoriteKeys,
                    hasMiniPlayer = hasMiniPlayer,
                    onRefresh = onRefresh,
                    onLoadMoreSection = onLoadMoreSection,
                    onPreviewTrack = onPreviewTrack,
                    onDownloadMp3 = onDownloadMp3,
                    onOpenMp4Sheet = onOpenMp4Sheet,
                    onToggleFavorite = onToggleFavorite,
                    onAddToPlaylist = onAddToPlaylist
                )
            }
        }
    }
}

/**
 * Bölgesel "Hızlı Seçimler", tür bazlı "Senin İçin" ve yerelleştirilmiş "Yeni Çıkanlar"
 * yatay öneri bölümlerini çizen yeniden kullanılabilir Ana Sayfa akış içeriği.
 */
@Composable
fun HomeFeedContent(
    homeState: HomeFeedUiState,
    previewState: PreviewPlayerState,
    favoriteKeys: Set<String>,
    hasMiniPlayer: Boolean,
    onRefresh: () -> Unit,
    onLoadMoreSection: (HomeFeedSectionType) -> Unit = {},
    onPreviewTrack: (YouTubeTrackResult, List<YouTubeTrackResult>) -> Unit,
    onDownloadMp3: (YouTubeTrackResult) -> Unit,
    onOpenMp4Sheet: (YouTubeTrackResult) -> Unit,
    onToggleFavorite: (YouTubeTrackResult) -> Unit,
    onAddToPlaylist: (YouTubeTrackResult) -> Unit,
    modifier: Modifier = Modifier
) {
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val hasAnyTracks = homeState.quickPicks.isNotEmpty() ||
        homeState.forYou.isNotEmpty() ||
        homeState.newReleases.isNotEmpty()

    when {
        homeState.isLoading && !hasAnyTracks -> {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = modifier
                    .fillMaxSize()
                    .padding(24.dp)
            ) {
                CircularProgressIndicator()
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.home_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        !hasAnyTracks -> {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = modifier
                    .fillMaxSize()
                    .padding(24.dp)
                    .testTag("home_error_state")
            ) {
                Text(
                    text = homeState.errorMessage ?: stringResource(R.string.home_empty_error),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = onRefresh,
                    modifier = Modifier.testTag("home_retry_button")
                ) {
                    Text(stringResource(R.string.home_retry))
                }
            }
        }
        else -> {
            LazyColumn(
                contentPadding = PaddingValues(
                    top = 8.dp,
                    bottom = (if (hasMiniPlayer) 96.dp else 24.dp) + navBarBottom
                ),
                verticalArrangement = Arrangement.spacedBy(22.dp),
                modifier = modifier
                    .fillMaxSize()
                    .testTag("home_feed_list")
            ) {
                if (homeState.quickPicks.isNotEmpty()) {
                    item(key = "section_quick_picks") {
                        HomeFeedSection(
                            title = stringResource(R.string.home_section_quick_picks),
                            tracks = homeState.quickPicks,
                            sectionTag = "quick_picks",
                            isLoadingMore = homeState.isLoadingQuickPicksMore,
                            canLoadMore = homeState.canLoadMoreQuickPicks,
                            onLoadMore = { onLoadMoreSection(HomeFeedSectionType.QUICK_PICKS) },
                            previewState = previewState,
                            favoriteKeys = favoriteKeys,
                            onPreviewTrack = { track ->
                                onPreviewTrack(track, homeState.quickPicks)
                            },
                            onDownloadMp3 = onDownloadMp3,
                            onOpenMp4Sheet = onOpenMp4Sheet,
                            onToggleFavorite = onToggleFavorite,
                            onAddToPlaylist = onAddToPlaylist
                        )
                    }
                }

                if (homeState.forYou.isNotEmpty()) {
                    item(key = "section_for_you") {
                        HomeFeedSection(
                            title = stringResource(R.string.home_section_for_you),
                            tracks = homeState.forYou,
                            sectionTag = "for_you",
                            isLoadingMore = homeState.isLoadingForYouMore,
                            canLoadMore = homeState.canLoadMoreForYou,
                            onLoadMore = { onLoadMoreSection(HomeFeedSectionType.FOR_YOU) },
                            previewState = previewState,
                            favoriteKeys = favoriteKeys,
                            onPreviewTrack = { track ->
                                onPreviewTrack(track, homeState.forYou)
                            },
                            onDownloadMp3 = onDownloadMp3,
                            onOpenMp4Sheet = onOpenMp4Sheet,
                            onToggleFavorite = onToggleFavorite,
                            onAddToPlaylist = onAddToPlaylist
                        )
                    }
                }

                if (homeState.newReleases.isNotEmpty()) {
                    item(key = "section_new_releases") {
                        HomeFeedSection(
                            title = stringResource(R.string.home_section_new_releases),
                            tracks = homeState.newReleases,
                            sectionTag = "new_releases",
                            isLoadingMore = homeState.isLoadingNewReleasesMore,
                            canLoadMore = homeState.canLoadMoreNewReleases,
                            onLoadMore = { onLoadMoreSection(HomeFeedSectionType.NEW_RELEASES) },
                            previewState = previewState,
                            favoriteKeys = favoriteKeys,
                            onPreviewTrack = { track ->
                                onPreviewTrack(track, homeState.newReleases)
                            },
                            onDownloadMp3 = onDownloadMp3,
                            onOpenMp4Sheet = onOpenMp4Sheet,
                            onToggleFavorite = onToggleFavorite,
                            onAddToPlaylist = onAddToPlaylist
                        )
                    }
                }

                if (homeState.similarArtists.isNotEmpty()) {
                    item(key = "section_similar_artists") {
                        HomeFeedSection(
                            title = stringResource(R.string.home_section_similar_artists),
                            tracks = homeState.similarArtists,
                            sectionTag = "similar_artists",
                            isLoadingMore = homeState.isLoadingSimilarArtistsMore,
                            canLoadMore = homeState.canLoadMoreSimilarArtists,
                            onLoadMore = { onLoadMoreSection(HomeFeedSectionType.SIMILAR_ARTISTS) },
                            previewState = previewState,
                            favoriteKeys = favoriteKeys,
                            onPreviewTrack = { track ->
                                onPreviewTrack(track, homeState.similarArtists)
                            },
                            onDownloadMp3 = onDownloadMp3,
                            onOpenMp4Sheet = onOpenMp4Sheet,
                            onToggleFavorite = onToggleFavorite,
                            onAddToPlaylist = onAddToPlaylist
                        )
                    }
                }
            }
        }
    }
}

/**
 * Tekil Ana Sayfa kategorisi (başlık + sonsuz kaydırmalı yatay şarkı kartları).
 */
@Composable
private fun HomeFeedSection(
    title: String,
    tracks: List<YouTubeTrackResult>,
    sectionTag: String,
    isLoadingMore: Boolean,
    canLoadMore: Boolean,
    onLoadMore: () -> Unit,
    previewState: PreviewPlayerState,
    favoriteKeys: Set<String>,
    onPreviewTrack: (YouTubeTrackResult) -> Unit,
    onDownloadMp3: (YouTubeTrackResult) -> Unit,
    onOpenMp4Sheet: (YouTubeTrackResult) -> Unit,
    onToggleFavorite: (YouTubeTrackResult) -> Unit,
    onAddToPlaylist: (YouTubeTrackResult) -> Unit
) {
    val rowListState = rememberLazyListState()
    val shouldLoadMore by remember(tracks.size, canLoadMore, isLoadingMore) {
        derivedStateOf {
            val lastVisible = rowListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            canLoadMore &&
                !isLoadingMore &&
                tracks.isNotEmpty() &&
                lastVisible >= tracks.lastIndex - 2
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) {
            onLoadMore()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_section_$sectionTag")
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )
        Spacer(Modifier.height(8.dp))
        LazyRow(
            state = rowListState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("home_row_$sectionTag")
        ) {
            items(
                items = tracks,
                key = { "${sectionTag}_${it.videoWatchUrl}" }
            ) { track ->
                val isActivePreview = previewState.activeTrack?.videoWatchUrl == track.videoWatchUrl
                HomeTrackCard(
                    track = track,
                    isActivePreview = isActivePreview,
                    isPreviewPlaying = isActivePreview && previewState.isPlaying,
                    isPreviewBuffering = isActivePreview && previewState.isBuffering,
                    isFavorite = track.videoWatchUrl in favoriteKeys,
                    onClick = { onPreviewTrack(track) },
                    onDownloadMp3 = { onDownloadMp3(track) },
                    onDownloadVideo = { onOpenMp4Sheet(track) },
                    onToggleFavorite = { onToggleFavorite(track) },
                    onAddToPlaylist = { onAddToPlaylist(track) }
                )
            }

            if (isLoadingMore) {
                item(key = "${sectionTag}_loading_more") {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .width(64.dp)
                            .height(216.dp)
                            .testTag("home_loading_more_$sectionTag")
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(26.dp),
                            strokeWidth = 2.5.dp
                        )
                    }
                }
            }
        }
    }
}

/**
 * Ana Sayfa yatay akışındaki şarkı kartı: dokununca önizleme başlatır, hızlı MP3 indirme ve menü sunar.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeTrackCard(
    track: YouTubeTrackResult,
    isActivePreview: Boolean,
    isPreviewPlaying: Boolean,
    isPreviewBuffering: Boolean,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onDownloadMp3: () -> Unit,
    onDownloadVideo: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val heartColor = LocalAuraThemeExtras.current.favoriteHeartColor

    Card(
        modifier = Modifier
            .width(180.dp)
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onAddToPlaylist
            )
            .testTag("home_track_card_${track.id}"),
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
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                AsyncImage(
                    model = track.thumbnailUrl,
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )

                // Ortada yarı saydam oynat / duraklat göstergesi
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.50f),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isPreviewBuffering) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                        } else {
                            Icon(
                                imageVector = if (isPreviewPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPreviewPlaying) {
                                    stringResource(R.string.preview_pause)
                                } else {
                                    stringResource(R.string.preview_play)
                                },
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }

                if (track.durationSeconds > 0) {
                    Surface(
                        color = MaterialTheme.colorScheme.background.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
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
                            .padding(6.dp)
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

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 6.dp)
            ) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    minLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = track.channelName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Yalnızca ses akışı önizleme (Oynat / Duraklat) düğmesi — video oynatıcı açmaz
                        IconButton(
                            onClick = onClick,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("home_play_${track.id}")
                        ) {
                            if (isPreviewBuffering) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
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

                        // Hızlı MP3 indirme düğmesi
                        IconButton(
                            onClick = onDownloadMp3,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("home_download_mp3_${track.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = stringResource(R.string.download_audio_action),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("home_more_${track.id}")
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
                                text = { Text(stringResource(R.string.download_video_action)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Videocam,
                                        contentDescription = null
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onDownloadVideo()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.favorite_toggle)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
                                        contentDescription = null,
                                        tint = if (isFavorite) heartColor else MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onToggleFavorite()
                                }
                            )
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
