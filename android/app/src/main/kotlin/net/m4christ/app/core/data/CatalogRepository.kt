package net.m4christ.app.core.data

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.m4christ.app.core.database.CatalogDao
import net.m4christ.app.core.database.ChannelSectionEntity
import net.m4christ.app.core.database.ChannelSectionVideoCrossRef
import net.m4christ.app.core.database.PlaylistEntity
import net.m4christ.app.core.database.VideoEntity
import net.m4christ.app.core.datastore.PreferencesRepository
import net.m4christ.app.core.model.AppLanguage
import net.m4christ.app.core.model.ChannelSectionItem
import net.m4christ.app.core.model.ChineseScriptConverter
import net.m4christ.app.core.model.PlaylistSummary
import net.m4christ.app.core.model.VideoItem
import net.m4christ.app.core.model.localized
import net.m4christ.app.core.network.ConditionalVideosResult
import net.m4christ.app.core.network.M4ChristApiClient

@Singleton
class CatalogRepository @Inject constructor(
  private val apiClient: M4ChristApiClient,
  private val catalogDao: CatalogDao,
  private val preferencesRepository: PreferencesRepository
) {
  private val refreshMutex = Mutex()

  private val activeLanguageFlow: Flow<AppLanguage> =
    preferencesRepository.preferencesFlow
      .map { it.language }
      .distinctUntilChanged()

  fun observeLatestVideos(limit: Int = 12): Flow<List<VideoItem>> =
    combine(
      catalogDao.observeLatestVideos(limit),
      activeLanguageFlow
    ) { list, language ->
      list.map { it.toDomain().localized(language) }
    }

  fun observeChannelSections(): Flow<List<ChannelSectionItem>> =
    combine(
      catalogDao.observeChannelSections(),
      catalogDao.observeSectionVideos(),
      activeLanguageFlow
    ) { sections, joinRows, language ->
      val videosBySection = joinRows.groupBy(
        keySelector = { it.sectionId },
        valueTransform = { it.video.toDomain().localized(language) }
      )
      sections.mapNotNull { section ->
        val sectionVideos = videosBySection[section.id].orEmpty()
        if (sectionVideos.isEmpty()) {
          null
        } else {
          ChannelSectionItem(
            id = section.id,
            type = section.type,
            playlistId = section.playlistId,
            title = ChineseScriptConverter.convert(section.title, language),
            description = ChineseScriptConverter.convert(section.description, language),
            sortOrder = section.sortOrder,
            videos = sectionVideos
          )
        }
      }
    }

  fun observePlaylists(): Flow<List<PlaylistSummary>> =
    combine(
      catalogDao.observePlaylists(),
      activeLanguageFlow
    ) { list, language ->
      list.map { it.toDomain().localized(language) }
    }

  fun observePlaylistSummary(playlistId: String): Flow<PlaylistSummary?> =
    combine(
      catalogDao.observePlaylistById(playlistId),
      activeLanguageFlow
    ) { entity, language ->
      entity?.toDomain()?.localized(language)
    }

  fun observePlaylistVideos(playlistId: String): Flow<List<VideoItem>> =
    combine(
      catalogDao.observeVideosByPlaylist(playlistId),
      activeLanguageFlow
    ) { list, language ->
      list.map { it.toDomain().localized(language) }
    }

  fun observeVideoById(videoId: String): Flow<VideoItem?> =
    combine(
      catalogDao.observeVideoById(videoId),
      activeLanguageFlow
    ) { entity, language ->
      entity?.toDomain()?.localized(language)
    }

  /**
   * Cross-script Chinese search: matches Simplified queries against Traditional content,
   * Traditional queries against Simplified/variant content, and formats search results in the
   * Chinese script matching the user's search text (falling back to active UI language when neutral).
   */
  fun searchVideos(rawQuery: String): Flow<List<VideoItem>> {
    val tokens = ChineseScriptConverter.tokenizeSearchQuery(rawQuery)
    if (tokens.isEmpty()) return flowOf(emptyList())
    val primaryToken = tokens.first()
    return combine(
      catalogDao.searchVideos(normalizedToken = primaryToken, rawQuery = rawQuery.trim()),
      activeLanguageFlow
    ) { entities, uiLanguage ->
      val resultLanguage = ChineseScriptConverter.detectScriptLanguage(
        query = rawQuery,
        fallback = uiLanguage
      )
      entities
        .filter { entity ->
          val haystack = entity.normalizedSearchText.ifEmpty {
            ChineseScriptConverter.normalizeForSearch(
              "${entity.title}\n${entity.playlistName}\n${entity.description}"
            )
          }
          tokens.all { token -> haystack.contains(token) }
        }
        .map { it.toDomain().localized(resultLanguage) }
    }
  }

  suspend fun ensureInitialCatalogLoaded(): Result<Unit> {
    val count = catalogDao.countAvailableVideos()
    if (count > 0) {
      backfillSearchIndexIfNeeded()
      return Result.success(Unit)
    }
    return refreshCatalog(force = true)
  }

  private suspend fun backfillSearchIndexIfNeeded() = withContext(Dispatchers.IO) {
    if (catalogDao.countUnindexedVideos() > 0) {
      val existing = catalogDao.getAllAvailableVideos()
      if (existing.isNotEmpty()) {
        val reindexed = existing.map { VideoEntity.fromDomain(it.toDomain()) }
        catalogDao.upsertVideos(reindexed)
      }
    }
    catalogDao.backfillPlaylistLatestDates()
  }

  /**
   * Refreshes videos, playlists, and channel sections concurrently and caches only available == true
   * items into Room (FR-V4, FR-V6).
   */
  suspend fun refreshCatalog(force: Boolean = false): Result<Unit> = refreshMutex.withLock {
    runCatching {
      backfillSearchIndexIfNeeded()
      val savedEtag = if (force) null else preferencesRepository.getVideosEtag()

      coroutineScope {
        val sectionsDeferred = async { apiClient.getChannelSections() }
        val playlistsDeferred = async { apiClient.getPlaylists() }
        val videosDeferred = async { apiClient.getVideos(ifNoneMatchEtag = savedEtag) }

        val sectionDtos = sectionsDeferred.await()
        val playlistDtos = playlistsDeferred.await()
        val videosResult = videosDeferred.await()

        val allAvailableVideos: List<VideoItem> = when (videosResult) {
          is ConditionalVideosResult.Updated -> {
            val mapped = videosResult.videos.mapNotNull { it.toDomainIfAvailable() }
            catalogDao.replaceVideos(mapped.map { VideoEntity.fromDomain(it) })
            preferencesRepository.setVideosEtag(videosResult.etag)
            mapped
          }
          ConditionalVideosResult.NotModified -> emptyList()
        }

        val domainSections = sectionDtos.mapIndexedNotNull { index, dto ->
          dto.toDomain(sortOrder = index)
        }
        val sectionEntities = domainSections.map { section ->
          ChannelSectionEntity(
            id = section.id,
            type = section.type,
            playlistId = section.playlistId,
            title = section.title,
            description = section.description,
            sortOrder = section.sortOrder
          )
        }
        val crossRefs = domainSections.flatMap { section ->
          section.videos.mapIndexed { idx, video ->
            ChannelSectionVideoCrossRef(
              sectionId = section.id,
              videoId = video.id,
              position = idx
            )
          }
        }
        val sectionVideoEntities = domainSections
          .flatMap { it.videos }
          .distinctBy { it.id }
          .map { VideoEntity.fromDomain(it) }

        catalogDao.replaceChannelSections(
          sections = sectionEntities,
          crossRefs = crossRefs,
          sectionVideos = sectionVideoEntities
        )

        val videosForPlaylistStats = if (allAvailableVideos.isNotEmpty()) {
          allAvailableVideos
        } else {
          val cachedAll = catalogDao.getAllAvailableVideos().map { it.toDomain() }
          cachedAll.ifEmpty { domainSections.flatMap { it.videos }.distinctBy { it.id } }
        }
        val groupedByPlaylist = videosForPlaylistStats.groupBy { it.playlistId }

        val playlistEntities = playlistDtos.mapIndexedNotNull { index, dto ->
          if (dto.id.isBlank()) return@mapIndexedNotNull null
          val matching = groupedByPlaylist[dto.id].orEmpty()
          val newestVideo = matching.maxByOrNull { it.publishedAtEpochMs }
          PlaylistEntity(
            id = dto.id,
            title = dto.title.trim(),
            description = dto.description.trim(),
            sortOrder = index,
            videoCount = matching.size,
            coverThumbnailLowUrl = newestVideo?.thumbnailLowUrl.orEmpty(),
            latestPublishedAtEpochMs = newestVideo?.publishedAtEpochMs ?: 0L
          )
        }
        catalogDao.replacePlaylists(playlistEntities)
      }
    }
  }

  suspend fun refreshPlaylistDetail(playlistId: String): Result<Unit> = runCatching {
    val detail = apiClient.getPlaylistDetail(playlistId).toDomain() ?: return@runCatching
    if (detail.videos.isNotEmpty()) {
      catalogDao.upsertVideos(detail.videos.map { VideoEntity.fromDomain(it) })
    }
  }
}
