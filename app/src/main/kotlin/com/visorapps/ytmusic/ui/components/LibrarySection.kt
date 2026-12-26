package com.visorapps.ytmusic.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.visorapps.ytmusic.R
import com.visorapps.ytmusic.api.PlaylistInfo
import com.visorapps.ytmusic.ui.LibraryUiState
import com.visorapps.ytmusic.ui.theme.VisorPalette
import com.visorapps.ytmusic.ui.theme.VisorSectionCard

@Composable
fun LibrarySection(
    isSignedIn: Boolean,
    hasApiKey: Boolean,
    libraryState: LibraryUiState,
    onRefreshPlaylists: () -> Unit,
    onPlayPlaylist: (PlaylistInfo) -> Unit,
    onPlayLiked: (shuffle: Boolean) -> Unit,
    onQuickSearchPlay: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val canSearch = isSignedIn || hasApiKey

    VisorSectionCard(
        title = stringResource(R.string.section_library),
        modifier = modifier,
        trailing = {
            if (isSignedIn) {
                IconButton(
                    onClick = onRefreshPlaylists,
                    enabled = !libraryState.isLoadingPlaylists,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    if (libraryState.isLoadingPlaylists) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = VisorPalette.AccentVisor,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.cd_refresh_playlists),
                            tint = VisorPalette.TextSecondary,
                        )
                    }
                }
            }
        },
    ) {
        // Quick Liked Music test buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = { onPlayLiked(false) },
                enabled = !libraryState.isBusyAction,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Favorite,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.btn_test_liked),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OutlinedButton(
                onClick = { onPlayLiked(true) },
                enabled = !libraryState.isBusyAction,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shuffle,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.btn_test_liked_shuffle),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Quick Search & Play test row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text(stringResource(R.string.quick_search_label)) },
                placeholder = { Text(stringResource(R.string.quick_search_placeholder)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        if (canSearch && searchQuery.isNotBlank()) onQuickSearchPlay(searchQuery)
                    },
                ),
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = { onQuickSearchPlay(searchQuery) },
                enabled = canSearch && searchQuery.isNotBlank() && !libraryState.isBusyAction,
                modifier = Modifier.defaultMinSize(minWidth = 64.dp, minHeight = 52.dp),
            ) {
                Text(stringResource(R.string.btn_play_search))
            }
        }

        HorizontalDivider(color = VisorPalette.Border)

        // Personal playlists preview
        when {
            !isSignedIn -> {
                Text(
                    text = stringResource(R.string.playlists_empty_signed_out),
                    color = VisorPalette.TextSecondary,
                    fontSize = 13.sp,
                )
            }
            libraryState.playlistsError != null -> {
                Text(
                    text = libraryState.playlistsError,
                    color = VisorPalette.Error,
                    fontSize = 13.sp,
                )
                OutlinedButton(
                    onClick = onRefreshPlaylists,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Text(stringResource(R.string.btn_refresh_playlists))
                }
            }
            libraryState.playlists.isEmpty() && !libraryState.isLoadingPlaylists -> {
                Text(
                    text = stringResource(R.string.playlists_empty_none),
                    color = VisorPalette.TextSecondary,
                    fontSize = 13.sp,
                )
                OutlinedButton(
                    onClick = onRefreshPlaylists,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Text(stringResource(R.string.btn_refresh_playlists))
                }
            }
            else -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    libraryState.playlists.take(15).forEach { playlist ->
                        PlaylistRow(
                            playlist = playlist,
                            enabled = !libraryState.isBusyAction,
                            onPlay = { onPlayPlaylist(playlist) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistRow(
    playlist: PlaylistInfo,
    enabled: Boolean,
    onPlay: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = VisorPalette.Raised,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                contentDescription = null,
                tint = VisorPalette.AccentMusic,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = playlist.title,
                    color = VisorPalette.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                playlist.itemCount?.let { count ->
                    Text(
                        text = stringResource(R.string.playlist_track_count, count),
                        color = VisorPalette.TextSecondary,
                        fontSize = 12.sp,
                    )
                }
            }
            IconButton(
                onClick = onPlay,
                enabled = enabled,
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(R.string.cd_play_playlist, playlist.title),
                    tint = VisorPalette.TextPrimary,
                )
            }
        }
    }
}
