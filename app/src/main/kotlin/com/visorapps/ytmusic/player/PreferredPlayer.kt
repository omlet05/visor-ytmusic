package com.visorapps.ytmusic.player

enum class PreferredPlayer(
    val packageName: String,
    val defaultDisplayName: String,
) {
    YOUTUBE_MUSIC(
        packageName = "com.google.android.apps.youtube.music",
        defaultDisplayName = "YouTube Music",
    ),
    METROLIST(
        packageName = "com.metrolist.music",
        defaultDisplayName = "Metrolist",
    );

    companion object {
        fun fromStored(value: String?): PreferredPlayer =
            entries.firstOrNull { it.name == value } ?: YOUTUBE_MUSIC
    }
}
