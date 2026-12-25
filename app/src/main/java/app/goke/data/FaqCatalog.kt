package app.goke.data

import android.content.Context
import app.goke.R
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream

@Serializable
data class FaqCategory(
    val id: String,
    val title: String,
)

@Serializable
data class FaqArticle(
    val id: String,
    val category: String,
    val title: String,
    val summary: String = "",
    val keywords: List<String> = emptyList(),
    val steps: List<String> = emptyList(),
    val showPortalCheckShortcut: Boolean = false,
)

@Serializable
data class FaqBundle(
    val version: Int = 1,
    val categories: List<FaqCategory> = emptyList(),
    val articles: List<FaqArticle> = emptyList(),
)

/**
 * 完全离线的本地 FAQ 目录加载与检索器：仅从内置 `res/raw/offline_faq.json` 读取，零网络请求。
 */
object FaqCatalog {
    const val ARTICLE_VPN_GUIDE = "vpn_guide"
    const val ARTICLE_PORTAL_TIMEOUT_TLS = "portal_timeout_tls"
    const val ARTICLE_EAS_JXFW_IMPORT = "eas_jxfw_import"

    private val json = Json { ignoreUnknownKeys = true }
    private val whitespaceRegex = Regex("\\s+")

    @Volatile
    private var cached: FaqBundle? = null

    fun load(context: Context): FaqBundle {
        cached?.let { return it }
        val loaded =
            runCatching {
                context.resources.openRawResource(R.raw.offline_faq).use { stream ->
                    parse(stream)
                }
            }.getOrElse { FaqBundle() }
        if (loaded.articles.isNotEmpty()) {
            cached = loaded
        }
        return loaded
    }

    internal fun parse(stream: InputStream): FaqBundle = parse(stream.bufferedReader(Charsets.UTF_8).readText())

    internal fun parse(rawJson: String): FaqBundle {
        if (rawJson.isBlank()) return FaqBundle()
        return runCatching { json.decodeFromString(FaqBundle.serializer(), rawJson) }
            .getOrElse { FaqBundle() }
    }

    /** 按分类与多关键词（空格分词，全部命中）离线过滤 FAQ 文章。 */
    fun filter(
        bundle: FaqBundle,
        categoryId: String? = null,
        query: String = "",
    ): List<FaqArticle> {
        val trimmed = query.trim().lowercase()
        val tokens =
            if (trimmed.isEmpty()) {
                emptyList()
            } else {
                trimmed.split(whitespaceRegex).filter { it.isNotEmpty() }
            }
        return bundle.articles.filter { article ->
            val categoryMatch = categoryId.isNullOrBlank() || article.category == categoryId
            if (!categoryMatch) return@filter false
            if (tokens.isEmpty()) return@filter true
            val haystack =
                buildString {
                    append(article.title)
                    append(' ')
                    append(article.summary)
                    append(' ')
                    append(article.keywords.joinToString(" "))
                    append(' ')
                    append(article.steps.joinToString(" "))
                }.lowercase()
            tokens.all { token -> haystack.contains(token) }
        }
    }

    fun findById(
        bundle: FaqBundle,
        articleId: String?,
    ): FaqArticle? {
        if (articleId.isNullOrBlank()) return null
        return bundle.articles.firstOrNull { it.id == articleId }
    }
}
