package dev.rippo.app.data.repo

import dev.rippo.app.data.local.db.AccountDao
import dev.rippo.app.data.local.db.AccountEntity
import dev.rippo.app.data.local.db.BrowseHistoryDao
import dev.rippo.app.data.local.db.BrowseHistoryEntity
import dev.rippo.app.data.local.db.DraftDao
import dev.rippo.app.data.local.db.DraftEntity
import dev.rippo.app.data.local.db.DraftMode
import dev.rippo.app.data.local.db.FilterRuleDao
import dev.rippo.app.data.local.db.FilterRuleEntity
import dev.rippo.app.data.local.db.FilterRuleType
import dev.rippo.app.data.local.db.ReadLaterDao
import dev.rippo.app.data.local.db.ReadLaterEntity
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.KeywordRule
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.MutedUser
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 将 Room 中按维度拆分的屏蔽规则映射为完整的 [FilterConfig]。
 *
 * 三个纯净总开关在现有表中没有独立列，因此以一条内部元数据行随规则一起持久化；
 * 该行不会出现在任何公开的屏蔽维度中。
 */
class RoomFilterConfigStore(
    private val dao: FilterRuleDao
) {
    val configFlow: Flow<FilterConfig> = dao.observeAll().map(::toFilterConfig)

    fun observe(): Flow<FilterConfig> = configFlow

    suspend fun replaceAll(
        config: FilterConfig,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val entities = ArrayList<FilterRuleEntity>()
        entities += configEntity(
            flags = FilterFlags(
                hideAds = config.hideAds,
                hideHotSearch = config.hideHotSearch,
                hideRecommendations = config.hideRecommendations
            )
        )

        var index = 0
        config.keywords.forEach { rule ->
            entities += FilterRuleEntity(
                ruleType = FilterRuleType.KEYWORD,
                pattern = rule.text,
                displayName = rule.text,
                scopes = rule.scopes,
                enabled = rule.enabled,
                createdAtMillis = nowMillis - index++
            )
        }
        config.mutedUsers.forEach { user ->
            entities += FilterRuleEntity(
                ruleType = FilterRuleType.USER,
                pattern = user.uid,
                displayName = user.name,
                enabled = user.enabled,
                createdAtMillis = nowMillis - index++
            )
        }
        config.mutedTopics.forEach { topic ->
            entities += FilterRuleEntity(
                ruleType = FilterRuleType.TOPIC,
                pattern = topic,
                displayName = topic,
                createdAtMillis = nowMillis - index++
            )
        }
        config.mutedSources.forEach { source ->
            entities += FilterRuleEntity(
                ruleType = FilterRuleType.SOURCE,
                pattern = source,
                displayName = source,
                createdAtMillis = nowMillis - index++
            )
        }

        dao.deleteAll()
        dao.upsertAll(entities)
    }

    suspend fun upsertKeyword(
        rule: KeywordRule,
        createdAtMillis: Long = System.currentTimeMillis()
    ) {
        dao.upsert(
            FilterRuleEntity(
                ruleType = FilterRuleType.KEYWORD,
                pattern = rule.text,
                displayName = rule.text,
                scopes = rule.scopes,
                enabled = rule.enabled,
                createdAtMillis = createdAtMillis
            )
        )
    }

    suspend fun deleteKeyword(text: String): Boolean = deleteByPattern(FilterRuleType.KEYWORD, text)

    suspend fun upsertUser(
        user: MutedUser,
        createdAtMillis: Long = System.currentTimeMillis()
    ) {
        dao.upsert(
            FilterRuleEntity(
                ruleType = FilterRuleType.USER,
                pattern = user.uid,
                displayName = user.name,
                enabled = user.enabled,
                createdAtMillis = createdAtMillis
            )
        )
    }

    suspend fun deleteUser(uid: String): Boolean = deleteByPattern(FilterRuleType.USER, uid)

    suspend fun upsertTopic(
        topic: String,
        createdAtMillis: Long = System.currentTimeMillis()
    ) {
        dao.upsert(
            FilterRuleEntity(
                ruleType = FilterRuleType.TOPIC,
                pattern = topic,
                displayName = topic,
                createdAtMillis = createdAtMillis
            )
        )
    }

    suspend fun deleteTopic(topic: String): Boolean = deleteByPattern(FilterRuleType.TOPIC, topic)

    suspend fun upsertSource(
        source: String,
        createdAtMillis: Long = System.currentTimeMillis()
    ) {
        dao.upsert(
            FilterRuleEntity(
                ruleType = FilterRuleType.SOURCE,
                pattern = source,
                displayName = source,
                createdAtMillis = createdAtMillis
            )
        )
    }

    suspend fun deleteSource(source: String): Boolean = deleteByPattern(FilterRuleType.SOURCE, source)

    suspend fun setHideAds(enabled: Boolean) = updateFlags { it.copy(hideAds = enabled) }

    suspend fun setHideHotSearch(enabled: Boolean) = updateFlags { it.copy(hideHotSearch = enabled) }

    suspend fun setHideRecommendations(enabled: Boolean) = updateFlags {
        it.copy(hideRecommendations = enabled)
    }

    private suspend fun deleteByPattern(ruleType: FilterRuleType, pattern: String): Boolean {
        val target = dao.getByType(ruleType).firstOrNull { it.pattern == pattern } ?: return false
        return dao.deleteById(target.id) > 0
    }

    private suspend fun updateFlags(transform: (FilterFlags) -> FilterFlags) {
        val metadata = dao.getByType(FilterRuleType.SOURCE).firstOrNull(::isConfigEntity)
        val current = metadata?.let(::parseFlags) ?: FilterFlags()
        dao.upsert(configEntity(transform(current), id = metadata?.id ?: 0L))
    }

    private fun toFilterConfig(entities: List<FilterRuleEntity>): FilterConfig {
        val metadata = entities.firstOrNull(::isConfigEntity)
        val flags = metadata?.let(::parseFlags) ?: FilterFlags()
        val rules = entities.filterNot(::isConfigEntity)

        return FilterConfig(
            hideAds = flags.hideAds,
            hideHotSearch = flags.hideHotSearch,
            hideRecommendations = flags.hideRecommendations,
            keywords = rules
                .filter { it.ruleType == FilterRuleType.KEYWORD }
                .map { KeywordRule(text = it.pattern, scopes = it.scopes, enabled = it.enabled) },
            mutedUsers = rules
                .filter { it.ruleType == FilterRuleType.USER }
                .map { MutedUser(uid = it.pattern, name = it.displayName, enabled = it.enabled) },
            mutedTopics = rules
                .filter { it.ruleType == FilterRuleType.TOPIC && it.enabled }
                .map { it.pattern },
            mutedSources = rules
                .filter { it.ruleType == FilterRuleType.SOURCE && it.enabled }
                .map { it.pattern }
        )
    }

    private fun configEntity(flags: FilterFlags, id: Long = 0L): FilterRuleEntity {
        return FilterRuleEntity(
            id = id,
            ruleType = FilterRuleType.SOURCE,
            pattern = CONFIG_RULE_PATTERN,
            displayName = flags.encode(),
            scopes = emptySet(),
            enabled = true,
            createdAtMillis = Long.MIN_VALUE
        )
    }

    private fun isConfigEntity(entity: FilterRuleEntity): Boolean {
        return entity.ruleType == FilterRuleType.SOURCE && entity.pattern == CONFIG_RULE_PATTERN
    }

    private fun parseFlags(entity: FilterRuleEntity): FilterFlags {
        val parts = entity.displayName.split('|')
        if (parts.size != 3) return FilterFlags()
        return FilterFlags(
            hideAds = parts[0].toBooleanStrictOrNull() ?: true,
            hideHotSearch = parts[1].toBooleanStrictOrNull() ?: false,
            hideRecommendations = parts[2].toBooleanStrictOrNull() ?: true
        )
    }

    private data class FilterFlags(
        val hideAds: Boolean = true,
        val hideHotSearch: Boolean = false,
        val hideRecommendations: Boolean = true
    ) {
        fun encode(): String = "$hideAds|$hideHotSearch|$hideRecommendations"
    }

    private companion object {
        const val CONFIG_RULE_PATTERN = "\u001Erippo.filter.config.v1"
    }
}

/**
 * 将 Room 中保存的稍后再看摘要还原为 [RippoPost]，并提供原子化的小型切换操作。
 */
class RoomReadLaterStore(
    private val dao: ReadLaterDao
) {
    fun observe(accountUid: String): Flow<List<RippoPost>> {
        return dao.observeByAccount(accountUid).map { items -> items.map(::toPost) }
    }

    fun observeByAccount(accountUid: String): Flow<List<RippoPost>> = observe(accountUid)

    suspend fun isSaved(accountUid: String, postId: String): Boolean =
        dao.getByPostId(accountUid, postId) != null

    suspend fun save(
        post: RippoPost,
        accountUid: String,
        savedAtMillis: Long = System.currentTimeMillis()
    ) {
        dao.upsert(toEntity(post, accountUid, savedAtMillis))
    }

    suspend fun remove(accountUid: String, postId: String): Boolean =
        dao.deleteByPostId(accountUid, postId) > 0

    suspend fun toggle(
        post: RippoPost,
        accountUid: String,
        savedAtMillis: Long = System.currentTimeMillis()
    ): Boolean {
        if (dao.getByPostId(accountUid, post.id) != null) {
            dao.deleteByPostId(accountUid, post.id)
            return false
        }
        dao.upsert(toEntity(post, accountUid, savedAtMillis))
        return true
    }

    suspend fun clear(accountUid: String): Int = dao.clearByAccount(accountUid)

    private fun toEntity(post: RippoPost, accountUid: String, savedAtMillis: Long): ReadLaterEntity {
        return ReadLaterEntity(
            postId = post.id,
            accountUid = accountUid,
            authorId = post.author.id,
            authorName = post.author.screenName,
            authorAvatarUrl = post.author.avatarUrl,
            excerpt = post.text,
            createdAtText = post.createdAt,
            savedAtMillis = savedAtMillis
        )
    }

    private fun toPost(entity: ReadLaterEntity): RippoPost {
        return RippoPost(
            id = entity.postId,
            author = RippoUser(
                id = entity.authorId,
                screenName = entity.authorName,
                avatarUrl = entity.authorAvatarUrl
            ),
            text = entity.excerpt,
            createdAt = entity.createdAtText
        )
    }
}

/**
 * 本地浏览历史的领域投影，保留微博摘要与查看时间。
 */
data class BrowseHistoryEntry(
    val post: RippoPost,
    val viewedAtMillis: Long
)

/**
 * 将 Room 浏览历史适配为领域条目，并按保留天数清理过期记录。
 */
class RoomBrowseHistoryStore(
    private val dao: BrowseHistoryDao
) {
    fun observe(accountUid: String, limit: Int = 200): Flow<List<BrowseHistoryEntry>> {
        return dao.observeByAccount(accountUid, limit).map { items -> items.map(::toEntry) }
    }

    fun observeByAccount(
        accountUid: String,
        limit: Int = 200
    ): Flow<List<BrowseHistoryEntry>> = observe(accountUid, limit)

    suspend fun record(
        post: RippoPost,
        accountUid: String,
        viewedAtMillis: Long = System.currentTimeMillis()
    ) {
        dao.upsert(
            BrowseHistoryEntity(
                postId = post.id,
                accountUid = accountUid,
                authorId = post.author.id,
                authorName = post.author.screenName,
                excerpt = post.text,
                viewedAtMillis = viewedAtMillis,
                avatarUrl = post.author.avatarUrl
            )
        )
    }

    suspend fun search(accountUid: String, query: String): List<BrowseHistoryEntry> {
        return dao.searchByAccount(accountUid, query).map(::toEntry)
    }

    suspend fun pruneOlderThan(cutoffMillis: Long): Int = dao.pruneOlderThan(cutoffMillis)

    suspend fun pruneExpired(
        retentionDays: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): Int {
        val days = retentionDays.coerceAtLeast(1).toLong()
        return dao.pruneOlderThan(nowMillis - days * MILLIS_PER_DAY)
    }

    suspend fun clear(accountUid: String): Int = dao.clearByAccount(accountUid)

    private fun toEntry(entity: BrowseHistoryEntity): BrowseHistoryEntry {
        return BrowseHistoryEntry(
            post = RippoPost(
                id = entity.postId,
                author = RippoUser(
                    id = entity.authorId,
                    screenName = entity.authorName,
                    avatarUrl = entity.avatarUrl
                ),
                text = entity.excerpt,
                createdAt = ""
            ),
            viewedAtMillis = entity.viewedAtMillis
        )
    }

    private companion object {
        const val MILLIS_PER_DAY = 24L * 60L * 60L * 1000L
    }
}

/**
 * 发博、转发与评论草稿的领域模型。
 */
data class RippoDraft(
    val id: Long = 0L,
    val accountUid: String,
    val mode: DraftMode = DraftMode.POST,
    val targetPostId: String? = null,
    val text: String,
    val imageUris: List<String> = emptyList(),
    val visibility: String = "public",
    val updatedAtMillis: Long
)

/**
 * 将草稿实体映射为领域对象，并让同账号、同模式、同目标的自动保存复用同一条记录。
 */
class RoomDraftStore(
    private val dao: DraftDao
) {
    fun observe(accountUid: String): Flow<List<RippoDraft>> {
        return dao.observeByAccount(accountUid).map { items -> items.map(::toDraft) }
    }

    fun observeByAccount(accountUid: String): Flow<List<RippoDraft>> = observe(accountUid)

    suspend fun get(id: Long): RippoDraft? = dao.getById(id)?.let(::toDraft)

    suspend fun getLatestAutosave(
        accountUid: String,
        mode: DraftMode,
        targetPostId: String? = null
    ): RippoDraft? {
        return dao.getLatestAutosave(accountUid, mode, targetPostId)?.let(::toDraft)
    }

    suspend fun upsert(draft: RippoDraft): Long = dao.upsert(draft.toEntity())

    suspend fun autosave(
        accountUid: String,
        mode: DraftMode,
        text: String,
        targetPostId: String? = null,
        imageUris: List<String> = emptyList(),
        visibility: String = "public",
        updatedAtMillis: Long = System.currentTimeMillis()
    ): Long {
        val existingId = dao.getLatestAutosave(accountUid, mode, targetPostId)?.id ?: 0L
        return dao.upsert(
            RippoDraft(
                id = existingId,
                accountUid = accountUid,
                mode = mode,
                targetPostId = targetPostId,
                text = text,
                imageUris = imageUris,
                visibility = visibility,
                updatedAtMillis = updatedAtMillis
            ).toEntity()
        )
    }

    suspend fun delete(id: Long): Boolean = dao.deleteById(id) > 0

    suspend fun clear(accountUid: String): Int = dao.clearByAccount(accountUid)

    private fun toDraft(entity: DraftEntity): RippoDraft {
        return RippoDraft(
            id = entity.id,
            accountUid = entity.accountUid,
            mode = entity.mode,
            targetPostId = entity.targetPostId,
            text = entity.text,
            imageUris = entity.imageUris,
            visibility = entity.visibility,
            updatedAtMillis = entity.updatedAtMillis
        )
    }

    private fun RippoDraft.toEntity(): DraftEntity {
        return DraftEntity(
            id = id,
            accountUid = accountUid,
            mode = mode,
            targetPostId = targetPostId,
            text = text,
            imageUris = imageUris,
            visibility = visibility,
            updatedAtMillis = updatedAtMillis
        )
    }
}

/**
 * 账号注册表只暴露加密凭据引用，不提供 Cookie 或明文令牌字段。
 */
data class RippoAccount(
    val uid: String,
    val screenName: String,
    val avatarUrl: String = "",
    val encryptedTokenRef: String,
    val isActive: Boolean = false,
    val lastUsedAtMillis: Long,
    val followCount: Long = 0L,
    val followerCount: Long = 0L,
    val weiboCount: Long = 0L
)

/**
 * 将 Room 账号元数据适配为领域账号，并保证切换时只有一个账号处于激活状态。
 */
class RoomAccountRegistry(
    private val dao: AccountDao
) {
    fun observeAll(): Flow<List<RippoAccount>> {
        return dao.observeAll().map { items -> items.map(::toAccount) }
    }

    fun observeActive(): Flow<RippoAccount?> = dao.observeActive().map { it?.let(::toAccount) }

    suspend fun getActive(): RippoAccount? = dao.getActive()?.let(::toAccount)

    suspend fun getByUid(uid: String): RippoAccount? = dao.getByUid(uid)?.let(::toAccount)

    suspend fun register(
        uid: String,
        screenName: String,
        encryptedTokenRef: String,
        avatarUrl: String = "",
        lastUsedAtMillis: Long = System.currentTimeMillis(),
        isActive: Boolean = false,
        followCount: Long = 0L,
        followerCount: Long = 0L,
        weiboCount: Long = 0L
    ): RippoAccount {
        val normalizedRef = requireEncryptedTokenRef(encryptedTokenRef)
        val previous = dao.getByUid(uid)
        val account = RippoAccount(
            uid = uid,
            screenName = screenName,
            avatarUrl = avatarUrl,
            encryptedTokenRef = normalizedRef,
            isActive = isActive,
            lastUsedAtMillis = lastUsedAtMillis,
            followCount = followCount,
            followerCount = followerCount,
            weiboCount = weiboCount
        )
        dao.upsert(account.toEntity())

        if (isActive) {
            dao.switchActiveAccount(uid, lastUsedAtMillis)
        } else if (previous?.isActive == true) {
            dao.clearActiveFlags()
        }
        return getByUid(uid) ?: account
    }

    suspend fun switchTo(
        uid: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        if (dao.getByUid(uid) == null) return false
        dao.switchActiveAccount(uid, nowMillis)
        return true
    }

    suspend fun switchAccount(
        uid: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean = switchTo(uid, nowMillis)

    suspend fun updateEncryptedTokenRef(
        uid: String,
        encryptedTokenRef: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        val current = dao.getByUid(uid) ?: return false
        val normalizedRef = requireEncryptedTokenRef(encryptedTokenRef)
        dao.upsert(
            current.copy(
                encryptedTokenRef = normalizedRef,
                lastUsedAtMillis = nowMillis
            )
        )
        return true
    }

    /**
     * Updates public profile fields and counts only, preserving encryptedTokenRef,
     * isActive and lastUsedAtMillis. Never accepts or writes plaintext cookies/tokens.
     */
    suspend fun updateProfile(
        uid: String,
        screenName: String,
        avatarUrl: String,
        followCount: Long,
        followerCount: Long,
        weiboCount: Long
    ): Boolean {
        val current = dao.getByUid(uid) ?: return false
        dao.upsert(
            current.copy(
                screenName = screenName,
                avatarUrl = avatarUrl,
                followCount = followCount,
                followerCount = followerCount,
                weiboCount = weiboCount
            )
        )
        return true
    }

    /** Clears only the active flag (logout); account rows and profiles stay intact. */
    suspend fun clearActive() {
        dao.clearActiveFlags()
    }

    suspend fun remove(uid: String): Boolean = dao.deleteByUid(uid) > 0

    private fun toAccount(entity: AccountEntity): RippoAccount {
        return RippoAccount(
            uid = entity.uid,
            screenName = entity.screenName,
            avatarUrl = entity.avatarUrl,
            encryptedTokenRef = entity.encryptedTokenRef,
            isActive = entity.isActive,
            lastUsedAtMillis = entity.lastUsedAtMillis,
            followCount = entity.followCount,
            followerCount = entity.followerCount,
            weiboCount = entity.weiboCount
        )
    }

    private fun RippoAccount.toEntity(): AccountEntity {
        return AccountEntity(
            uid = uid,
            screenName = screenName,
            avatarUrl = avatarUrl,
            encryptedTokenRef = encryptedTokenRef,
            isActive = isActive,
            lastUsedAtMillis = lastUsedAtMillis,
            followCount = followCount,
            followerCount = followerCount,
            weiboCount = weiboCount
        )
    }

    private fun requireEncryptedTokenRef(value: String): String {
        val trimmed = value.trim()
        require(trimmed.isNotEmpty()) { "encryptedTokenRef must not be blank" }
        require(!looksLikePlaintextCookie(trimmed)) {
            "encryptedTokenRef must be an encrypted reference, not cookie data"
        }
        return trimmed
    }

    private fun looksLikePlaintextCookie(value: String): Boolean {
        val upper = value.uppercase()
        return PLAINTEXT_COOKIE_NAMES.any(upper::contains)
    }

    private companion object {
        val PLAINTEXT_COOKIE_NAMES = listOf("SUB=", "SUBP=", "XSRF-TOKEN=")
    }
}
