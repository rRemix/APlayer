package remix.myplayer.repo.usecase

/** Controls whether a song-list operation applies the user's item-specific sort preference. */
enum class SongSortPolicy {
  /** Preserve the data source's order (saved member order for playlists). */
  ORIGINAL,
  USER_PREFERENCE
}
