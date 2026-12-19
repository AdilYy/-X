package com.x.feature.wechat

import java.util.LinkedHashMap

/** GitHub Skill 的按需仓库检索，不把 modules/data 全量塞进模型上下文。 */
internal object AiChatRepository {
    private const val DEFAULT_OWNER = "jangviktor-web"
    private const val DEFAULT_REPOSITORY = "nihaixia"
    private const val DEFAULT_BRANCH = "main"
    private const val MAX_FILE_CHARS = 1_200_000
    private const val MAX_SNIPPET_CHARS = 7_000

    private data class Source(val owner: String, val repository: String, val branch: String, val path: String)
    private data class Cached(
            val source: Source,
            val files: Set<String>,
            val resources: MutableMap<String, String> = LinkedHashMap()
    )

    private val cache = LinkedHashMap<String, Cached>()

    fun shouldFetch(text: String): Boolean = text.let {
        it.contains("倪海厦", true) || it.contains("海厦视角", true) || it.contains("倪师", true) ||
                it.contains("经方思维", true) || it.contains("伤寒", true) || it.contains("金匮", true) ||
                it.contains("黄帝内经", true) || it.contains("针灸", true) || it.contains("本草", true) ||
                it.contains("医案", true) || it.contains("辨证", true) || it.contains("方剂", true) ||
                it.contains("失眠", true) || it.contains("咳嗽", true) || it.contains("发热", true) ||
                it.contains("怕冷", true) || it.contains("腹泻", true) || it.contains("便秘", true) ||
                it.contains("头痛", true) || it.contains("症状", true) || it.contains("脉", true) ||
                it.contains("舌", true) || it.contains("药", true) || it.contains("汤", true)
    }

    fun snapshot(skills: List<AiChatSkill>, text: String): String? {
        if (!shouldFetch(text)) return null
        val active = active(skills)
        if (active.isEmpty()) return null
        return "已连接 ${active.joinToString("、") { it.source.repository }} Skill 仓库；本轮只检索相关资料。"
    }

    fun retrieve(skills: List<AiChatSkill>, text: String, maxChars: Int = MAX_SNIPPET_CHARS): String {
        if (!shouldFetch(text)) return ""
        val terms = AiChatPrompt.terms(text).sortedByDescending(String::length)
        if (terms.isEmpty()) return ""
        val paths = candidatePaths(text)
        val result = StringBuilder()
        active(skills).forEach { cached ->
            paths.filter { it in cached.files }.forEach { path ->
                val content = load(cached, path) ?: return@forEach
                val snippets = snippets(path, content, terms, maxChars - result.length)
                if (snippets.isNotBlank()) {
                    result.append("\n【倪海厦仓库资料】\n").append(snippets)
                }
                if (result.length >= maxChars) return@forEach
            }
        }
        return result.toString().take(maxChars)
    }

    private fun active(skills: List<AiChatSkill>): List<Cached> = skills.mapNotNull { skill ->
        sourceOf(skill)?.takeIf { it.repository.equals(DEFAULT_REPOSITORY, true) }?.let(::loadRepository)
    }.distinctBy { it.source.owner + "/" + it.source.repository + "@" + it.source.branch }

    private fun sourceOf(skill: AiChatSkill): Source? {
        val raw = skill.source.removePrefix("github://")
        if (skill.source.startsWith("github://") && raw.contains('@')) {
            val repositoryPart = raw.substringBefore('#')
            val ownerRepo = repositoryPart.substringBefore('@').split('/')
            if (ownerRepo.size == 2) {
                return Source(ownerRepo[0], ownerRepo[1], repositoryPart.substringAfter('@'),
                        raw.substringAfter('#', "SKILL.md"))
            }
        }
        return skill.name.equals(DEFAULT_REPOSITORY, true).takeIf { it }
                ?.let { Source(DEFAULT_OWNER, DEFAULT_REPOSITORY, DEFAULT_BRANCH, "SKILL.md") }
    }

    private fun loadRepository(source: Source): Cached? {
        val key = "${source.owner}/${source.repository}@${source.branch}"
        synchronized(cache) {
            cache[key]?.let { return it }
            return runCatching {
                val files = AiChatRepositoryImport.files(source.owner, source.repository, source.branch)
                Cached(source, files).also { cache[key] = it }
            }.getOrNull()
        }
    }

    private fun load(cached: Cached, path: String): String? {
        synchronized(cache) {
            cached.resources[path]?.let { return it }
            return runCatching {
                String(AiChatRepositoryImport.resource(cached.source.owner, cached.source.repository,
                        cached.source.branch, path), Charsets.UTF_8).take(MAX_FILE_CHARS)
            }.getOrNull()?.also { cached.resources[path] = it }
        }
    }

    private fun candidatePaths(text: String): List<String> = when {
        text.contains("医案") || text.contains("病例") || text.contains("案例") ->
            listOf("cases/00_merged_table.md", "distilled_cases.md", "modules/03_yian.md")
        text.contains("针灸") || text.contains("穴位") || text.contains("取穴") || text.contains("针刺") ->
            listOf("references/distilled/02-acupuncture-quick-ref.md",
                    "references/distilled/04-acupuncture-highlights.md", "data/acupoints.json", "modules/09_zhenjiu_bencao.md")
        text.contains("本草") || text.contains("药性") || text.contains("性味") || text.contains("归经") ->
            listOf("data/herbs.json", "modules/09_zhenjiu_bencao.md")
        text.contains("黄帝内经") || text.contains("内经") ->
            listOf("modules/08_huangdi_detail.md", "modules/05_huangdi_neijing.md")
        text.contains("金匮") -> listOf("modules/04_jingui.md", "modules/13_shanghan_quebing.md")
        text.contains("伤寒") || text.contains("方剂") || text.contains("辨证") || text.contains("经方") ->
            listOf("modules/01_shanghan_sun.md", "modules/02_shanghan_other.md", "modules/13_shanghan_quebing.md",
                    "references/distilled/01-six-meridian-formulas.md")
        else -> listOf("modules/01_shanghan_sun.md", "modules/02_shanghan_other.md")
    }

    private fun snippets(path: String, content: String, terms: List<String>, remaining: Int): String {
        if (remaining < 300) return ""
        val lower = content.lowercase()
        val result = StringBuilder()
        val seen = HashSet<Int>()
        terms.take(10).forEach { term ->
            if (result.length >= remaining) return@forEach
            var startAt = 0
            repeat(3) {
                val index = lower.indexOf(term.lowercase(), startAt)
                if (index < 0) return@repeat
                startAt = index + term.length
                if (!seen.add(index)) return@repeat
                val from = maxOf(0, index - 520)
                val to = minOf(content.length, index + term.length + 900)
                val text = content.substring(from, to).replace(Regex("\\s+"), " ").trim()
                if (text.isNotBlank()) result.append("…").append(text).append("…\n")
            }
        }
        return result.toString().take(remaining)
    }
}
