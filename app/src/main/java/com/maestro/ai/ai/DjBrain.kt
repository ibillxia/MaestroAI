package com.maestro.ai.ai

import android.util.Log
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.S
import com.maestro.ai.data.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/** Where a DJ script's words came from — shown in the DJ debug panel. */
enum class DjScriptOrigin { GEMMA, TEMPLATE }

/** A generated DJ script plus the provenance the DJ screen renders. */
data class DjScript(
    val text: String,
    val origin: DjScriptOrigin,
    /** Why Gemma wasn't used, or how long it took when it was. */
    val detail: String = "",
    /** True when the script carries at least one background fact or story. */
    val hasFacts: Boolean = false
)

/**
 * AI DJ brain — generates DJ commentary scripts between songs.
 *
 * Two paths, both returning a [DjScript]:
 * 1. Gemma 4 on-device inference (personalised, but slow on CPU backends).
 * 2. A composed template fallback built from [SongInfoEnricher] facts.
 *
 * The fallback used to be a single sentence with the title interpolated, which is
 * what made intros feel robotic. It now composes opener → background → closer from
 * randomised pools, so even with no model the DJ says something with substance.
 */
class DjBrain {

    companion object {
        private const val TAG = "DjBrain"
        private const val MIN_SCRIPT_LEN = 10
        private const val MAX_FACTS_LEN = 900 // cap injected facts to keep prefill fast

        /**
         * Upper bound on one on-device inference, per backend.
         *
         * A CPU backend is an order of magnitude slower than the GPU one — on a
         * device without OpenCL, generating 100+ CJK characters routinely takes far
         * longer than any budget that feels acceptable interactively. A single fixed
         * budget therefore either starves CPU devices (every script times out and the
         * listener only ever hears the canned template) or makes GPU devices wait for
         * no reason.
         *
         * The long CPU budget is affordable because scripts are pre-generated while
         * the previous song is still playing, so the wait is hidden. Only the very
         * first script is on the listener's clock, and the DJ screen shows what the
         * pipeline is doing throughout.
         */
        private const val GEMMA_BUDGET_GPU_MS = 12_000L
        private const val GEMMA_BUDGET_CPU_MS = 45_000L

        /**
         * Story text is truncated before being read aloud.
         *
         * Sized so that opener + background + closer land near [MAX_SCRIPT_CJK]
         * rather than blowing past it — the template path has no cap of its own, so
         * this number is what actually decides how long a template intro runs.
         */
        private const val STORY_SPOKEN_LEN = 70

        /**
         * Hard cap on a spoken script, in characters.
         *
         * Small on-device models treat "about 100 characters" as a suggestion and
         * routinely hand back two or three times that. At roughly 4-5 characters per
         * second an uncapped script runs for minutes, and a monologue that long is
         * both dull and fragile — the engine is far more likely to drop a very long
         * utterance, which is exactly how an intro ends up cut off mid-sentence.
         *
         * ~110 CJK characters is roughly 25 seconds, which is about as long as a
         * radio host talks between records.
         */
        private const val MAX_SCRIPT_CJK = 110
        private const val MAX_SCRIPT_LATIN = 280
    }

    private data class InferOutcome(val text: String?, val detail: String)

    /**
     * Generate an intro when a song is added to the queue or about to play.
     * Target: 15-20 seconds of speech (~60-90 CJK chars / 35-55 words).
     */
    suspend fun generateIntro(
        song: Song,
        info: SongInfoEnricher.SongInfo?,
        gemmaClient: Gemma4Client?
    ): DjScript {
        val isEn = PrefsManager.isEnglish
        val outcome = infer(
            if (isEn) buildEnglishIntroPrompt(song, info) else buildChineseIntroPrompt(song, info),
            gemmaClient
        )
        return outcome.text?.let { DjScript(it, DjScriptOrigin.GEMMA, outcome.detail, hasFacts(info)) }
            ?: if (isEn) englishIntroTemplate(song, info, outcome.detail)
            else chineseIntroTemplate(song, info, outcome.detail)
    }

    /**
     * Generate a DJ script introducing the next song (optionally linking from the
     * one that just played). Target: 20-25 seconds of speech
     * (~80-100 CJK chars / 45-70 words).
     */
    suspend fun generateScript(
        justPlayed: Song?,
        nextSong: Song,
        nextInfo: SongInfoEnricher.SongInfo?,
        gemmaClient: Gemma4Client?
    ): DjScript {
        val isEn = PrefsManager.isEnglish
        val outcome = infer(
            if (isEn) buildEnglishScriptPrompt(justPlayed, nextSong, nextInfo)
            else buildChineseScriptPrompt(justPlayed, nextSong, nextInfo),
            gemmaClient
        )
        return outcome.text?.let { DjScript(it, DjScriptOrigin.GEMMA, outcome.detail, hasFacts(nextInfo)) }
            ?: if (isEn) englishScriptTemplate(justPlayed, nextSong, nextInfo, outcome.detail)
            else chineseScriptTemplate(justPlayed, nextSong, nextInfo, outcome.detail)
    }

    /** Text-only inference on the shared engine; null text → caller uses templates. */
    private suspend fun infer(prompt: String, gemmaClient: Gemma4Client?): InferOutcome {
        if (gemmaClient?.isInitialized != true) {
            return InferOutcome(null, S.djReasonNoModel)
        }
        // Backend is known only after the engine is loaded, so it must be read here
        // rather than captured once.
        val budgetMs = if (gemmaClient.backendName == "CPU") GEMMA_BUDGET_CPU_MS
            else GEMMA_BUDGET_GPU_MS
        return try {
            val start = System.currentTimeMillis()
            val raw = withTimeout(budgetMs) {
                GemmaCoordinator.withOwner(GemmaCoordinator.Owner.Dj) {
                    gemmaClient.generateText(prompt)
                }
            }
            val elapsed = System.currentTimeMillis() - start
            val text = raw.lines()
                .filterNot {
                    val t = it.trim()
                    t.startsWith("场景:") || t.startsWith("关键词:") || t.startsWith("氛围:") ||
                        t.startsWith("Output:") || t.startsWith("输出:")
                }
                .joinToString(" ").trim()
                .trim('"', '\'', '「', '」', '“', '”')
                .let { trimToSpokenLength(it) }
                .takeIf { it.length > MIN_SCRIPT_LEN }
            if (text == null) {
                Log.w(TAG, "Gemma returned an unusable script; falling back to template")
                InferOutcome(null, S.djReasonEmptyOutput(elapsed))
            } else {
                InferOutcome(text, S.djReasonGemmaOk(elapsed))
            }
        } catch (e: TimeoutCancellationException) {
            Log.w(TAG, "Gemma DJ inference timed out after ${budgetMs}ms on ${gemmaClient.backendName}; using template")
            InferOutcome(null, S.djReasonTimeout(budgetMs))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Gemma DJ inference failed: ${e.message}")
            InferOutcome(null, e.message?.take(120) ?: e.javaClass.simpleName)
        }
    }

    private fun hasFacts(info: SongInfoEnricher.SongInfo?): Boolean =
        info?.hasStory == true || info?.releaseYear?.isNotBlank() == true ||
            info?.genre?.isNotBlank() == true

    /**
     * Cut an over-long script down to something a listener will sit through.
     *
     * Truncation happens at the last sentence boundary inside the cap, so the result
     * still reads as a finished sentence rather than a cut-off clause. Scripts that
     * fit are returned untouched.
     */
    private fun trimToSpokenLength(text: String): String {
        val cjk = text.count { it in '\u4e00'..'\u9fff' }
        val limit = if (cjk * 2 >= text.length) MAX_SCRIPT_CJK else MAX_SCRIPT_LATIN
        if (text.length <= limit) return text

        val window = text.take(limit)
        val cut = window.lastIndexOfAny(charArrayOf('。', '！', '？', '；', '!', '?', ';'))
        return if (cut >= limit / 2) window.take(cut + 1) else window.trimEnd() + "…"
    }

    // ─── Fact sheet injected into prompts ───

    /**
     * Compact fact sheet injected into prompts; empty string when nothing is known.
     * Story fields come last because they are the longest and Gemma truncates.
     */
    private fun factSheet(info: SongInfoEnricher.SongInfo?, isEn: Boolean): String {
        if (info == null || info.isEmpty) return ""
        val sep = if (isEn) "; " else "；"
        return buildList {
            if (info.releaseYear.isNotBlank()) add(if (isEn) "released in ${info.releaseYear}" else "发行年份：${info.releaseYear}年")
            if (info.genre.isNotBlank()) add(if (isEn) "genre: ${info.genre}" else "流派：${info.genre}")
            if (info.albumTitle.isNotBlank()) add(if (isEn) "album: ${info.albumTitle}" else "专辑：《${info.albumTitle}》")
            if (info.tags.isNotEmpty()) add((if (isEn) "tags: " else "听众标签：") + info.tags.joinToString("/"))
            if (info.trackStory.isNotBlank()) add((if (isEn) "creation background: " else "创作背景：") + info.trackStory)
            else if (info.trackWiki.isNotBlank()) add((if (isEn) "about the song: " else "歌曲背景：") + info.trackWiki)
            if (info.artistStory.isNotBlank()) add((if (isEn) "artist story: " else "歌手故事：") + info.artistStory)
            else if (info.artistBio.isNotBlank()) add((if (isEn) "about the artist: " else "歌手简介：") + info.artistBio)
        }.joinToString(sep).take(MAX_FACTS_LEN)
    }

    /**
     * The instruction that turns a song announcement into actual radio patter.
     *
     * Three cases, because "we have a documented story" and "we have nothing at
     * all" need opposite advice: with facts the risk is listing them mechanically,
     * without facts the risk is the model refusing to say anything substantive.
     */
    private fun storyDirectiveChinese(facts: String, artist: String): String = buildString {
        when {
            facts.isBlank() -> {
                append("没有查到这首歌的背景资料，请基于你对${artist}和这首歌的了解来介绍：")
                append("这位歌手的经历与风格、这首歌在其作品中的分量，或者它让人联想到的画面与情绪。")
                append("讲得具体一些、有画面感；若对具体事件不确定，就谈风格与氛围，不要编造细节。")
            }
            else -> {
                append("请重点讲述这首歌的创作背景或幕后故事——它是在什么情境下写成的、")
                append("背后有过什么特别的经历，这是最抓住听众的部分。")
                append("把资料自然融入口播，像聊天一样带出来，不要逐条罗列。")
            }
        }
    }

    private fun storyDirectiveEnglish(facts: String, artist: String): String = buildString {
        when {
            facts.isBlank() -> {
                append(" No background lookup succeeded, so draw on what you know about ")
                append("$artist and this song: the artist's career and style, where this track ")
                append("sits in their catalogue, or the mood it paints.")
                append(" Be specific and vivid — but if you are unsure of an event, talk about ")
                append("the sound and the feeling instead of inventing details.")
            }
            else -> {
                append(" Lead with the story behind the song — what moved the artist to write ")
                append("it, or what happened around its creation. That is the part listeners care about.")
                append(" Weave the facts in naturally; do not list them mechanically.")
            }
        }
    }

    // ─── Script prompts (transition between songs) ───
    //
    // The "tell a story" instruction is unconditional. It used to be gated on
    // `info.hasStory`, which meant that whenever the web sources came back empty
    // (the common case: Wikipedia is unreachable on mainland networks and Last.fm
    // needs an API key nobody configures), the prompt stopped asking for a story
    // and Gemma produced generic filler. The model itself knows a great deal about
    // well-known artists, so the no-facts branch asks it to draw on that instead.

    private fun buildChineseScriptPrompt(prev: Song?, next: Song, info: SongInfoEnricher.SongInfo?): String =
        buildString {
            append("你是一个电台 DJ，正在为听众串联歌曲。")
            if (prev != null) append("刚才播放的是 ${prev.artist} 的《${prev.name}》。")
            append("接下来要播放 ${next.artist} 的《${next.name}》")
            if (next.album.isNotBlank()) append("，收录在专辑《${next.album}》中")
            append("。")
            val facts = factSheet(info, isEn = false)
            if (facts.isNotBlank()) append("以下是这首歌和歌手的背景资料：$facts。")
            append(storyDirectiveChinese(facts, next.artist))
            append("请写一段电台口播介绍这首歌，用3-4句话（约80到100个汉字），像真正的电台DJ一样自然、有感染力。")
            append("不要输出任何格式标记、不要加引号，直接输出DJ口播文字。")
        }

    private fun buildEnglishScriptPrompt(prev: Song?, next: Song, info: SongInfoEnricher.SongInfo?): String =
        buildString {
            append("You are a radio DJ introducing songs to listeners.")
            if (prev != null) append(" We just heard \"${prev.name}\" by ${prev.artist}.")
            append(" Up next is \"${next.name}\" by ${next.artist}")
            if (next.album.isNotBlank()) append(" from the album \"${next.album}\"")
            append(".")
            val facts = factSheet(info, isEn = true)
            if (facts.isNotBlank()) append(" Background facts about this song and artist: $facts.")
            append(storyDirectiveEnglish(facts, next.artist))
            append(" Write a radio intro of 3-4 sentences (~45-70 words), natural and full of the energy of a real radio DJ.")
            append(" Output only the DJ script text, no formatting, no quotation marks.")
        }

    // ─── Intro prompts (first song / freshly added song) ───

    private fun buildChineseIntroPrompt(song: Song, info: SongInfoEnricher.SongInfo?): String =
        buildString {
            append("你是一个电台 DJ，要为听众介绍即将播放的一首歌。")
            append("这首歌是 ${song.artist} 的《${song.name}》")
            if (song.album.isNotBlank()) append("，来自专辑《${song.album}》")
            append("。")
            val facts = factSheet(info, isEn = false)
            if (facts.isNotBlank()) append("以下是这首歌和歌手的背景资料：$facts。")
            append(storyDirectiveChinese(facts, song.artist))
            append("请写一段电台开场口播，用2-4句话（约60到90个汉字），有感染力，像真正的电台DJ开场一样。")
            append("不要输出任何格式标记、不要加引号，直接输出DJ口播文字。")
        }

    private fun buildEnglishIntroPrompt(song: Song, info: SongInfoEnricher.SongInfo?): String =
        buildString {
            append("You are a radio DJ about to play a song for your listeners.")
            append(" The song is \"${song.name}\" by ${song.artist}")
            if (song.album.isNotBlank()) append(" from the album \"${song.album}\"")
            append(".")
            val facts = factSheet(info, isEn = true)
            if (facts.isNotBlank()) append(" Background facts about this song and artist: $facts.")
            append(storyDirectiveEnglish(facts, song.artist))
            append(" Write a radio opening intro of 2-4 sentences (~35-55 words), with energy and excitement.")
            append(" Output only the DJ script text, no formatting, no quotation marks.")
        }

    // ─── Template fallbacks ───
    //
    // Composed from randomised pools: opener → background → closer. Each part has
    // several variants, so repeated plays of the same song still sound different.

    private fun spokenStory(text: String): String {
        val t = text.trim()
        return if (t.length <= STORY_SPOKEN_LEN) t else t.take(STORY_SPOKEN_LEN).trimEnd() + "…"
    }

    /**
     * Used when nothing at all is known about a song — no story, no genre, no year.
     * A bare "here comes X by Y, enjoy" is two seconds of audio and sounds like a
     * notification rather than a radio host, so the middle beat gets filled with
     * atmosphere instead of being dropped.
     */
    private fun chineseAtmosphere() = listOf(
        "把音量调到刚刚好，让这段旋律陪你走一会儿。",
        "接下来的几分钟，就交给这首歌吧。",
        "不管你现在在忙什么，先停下来听一听。",
        "让旋律先走，你的思绪会跟上来的。",
        "这一段很适合安静地听完。"
    ).random()

    private fun englishAtmosphere() = listOf(
        "Get the volume right and let this one carry you for a few minutes.",
        "The next few minutes belong to this song.",
        "Whatever you're doing — pause for this one.",
        "Let the melody go first; your thoughts will catch up.",
        "This one deserves to be heard all the way through."
    ).random()

    /** Background sentence for the template path — the part that used to be missing. */
    private fun chineseBackground(song: Song, info: SongInfoEnricher.SongInfo?): String {
        if (info == null) return ""
        val story = info.trackStory.ifBlank { info.trackWiki }
        if (story.isNotBlank()) {
            return listOf(
                "这首歌背后有个故事：${spokenStory(story)}",
                "你知道吗，${spokenStory(story)}",
                "关于这首歌，${spokenStory(story)}"
            ).random()
        }
        val artistStory = info.artistStory.ifBlank { info.artistBio }
        if (artistStory.isNotBlank()) {
            return listOf(
                "说到${song.artist}，${spokenStory(artistStory)}",
                "先聊聊${song.artist}：${spokenStory(artistStory)}"
            ).random()
        }
        // No narrative available — shape whatever metadata we do have into something
        // a person would say. This is the branch most songs actually land in:
        // Wikipedia is unreachable on many networks and Last.fm needs an API key
        // nobody configures, so year/genre/album is often all there is.
        val year = info.releaseYear
        val album = info.albumTitle
        val genre = info.genre
        // Several phrasings per combination so two consecutive tracks don't sound
        // like the same sentence with different words swapped in.
        val line = when {
            year.isNotBlank() && album.isNotBlank() && genre.isNotBlank() -> listOf(
                "这首歌来自${year}年的专辑《${album}》，走的是${genre}路子。",
                "回到${year}年，这是专辑《${album}》里的一首${genre}作品。",
                "《${album}》这张${year}年的专辑里，这一首是很典型的${genre}。"
            ).random()
            year.isNotBlank() && album.isNotBlank() -> listOf(
                "这首歌来自${year}年的专辑《${album}》。",
                "回到${year}年，它收录在专辑《${album}》里。"
            ).random()
            year.isNotBlank() && genre.isNotBlank() -> listOf(
                "这是${year}年的一首${genre}作品。",
                "时光倒回${year}年，一首${genre}风格的作品。"
            ).random()
            album.isNotBlank() && genre.isNotBlank() -> listOf(
                "这首歌收录在《${album}》里，是${genre}风格。",
                "来自专辑《${album}》，走${genre}路线。"
            ).random()
            year.isNotBlank() -> "这是${year}年的作品。"
            album.isNotBlank() -> "这首歌收录在专辑《${album}》中。"
            genre.isNotBlank() -> "这是一首${genre}风格的作品。"
            else -> ""
        }
        if (line.isBlank()) return ""
        return if (info.tags.isNotEmpty())
            "${line.dropLastWhile { it == '。' }}，听众常把它和「${info.tags.take(2).joinToString("、")}」联系在一起。"
        else line
    }

    private fun englishBackground(song: Song, info: SongInfoEnricher.SongInfo?): String {
        if (info == null) return ""
        val story = info.trackStory.ifBlank { info.trackWiki }
        if (story.isNotBlank()) {
            return listOf(
                "Here's the story behind it: ${spokenStory(story)}",
                "Fun fact — ${spokenStory(story)}",
                "What you might not know: ${spokenStory(story)}"
            ).random()
        }
        val artistStory = info.artistStory.ifBlank { info.artistBio }
        if (artistStory.isNotBlank()) {
            return listOf(
                "About ${song.artist}: ${spokenStory(artistStory)}",
                "Quick word on ${song.artist} — ${spokenStory(artistStory)}"
            ).random()
        }
        val year = info.releaseYear
        val album = info.albumTitle
        val genre = info.genre
        val line = when {
            year.isNotBlank() && album.isNotBlank() && genre.isNotBlank() -> listOf(
                "This one comes off the ${year} album \"${album}\" — solid ${genre.lowercase()} through and through.",
                "Back in ${year}, this landed on \"${album}\" as a ${genre.lowercase()} cut.",
                "Off \"${album}\", ${year}, and unmistakably ${genre.lowercase()}."
            ).random()
            year.isNotBlank() && album.isNotBlank() -> listOf(
                "This one comes off the ${year} album \"${album}\".",
                "Back in ${year}, it landed on \"${album}\"."
            ).random()
            year.isNotBlank() && genre.isNotBlank() -> listOf(
                "A ${genre.lowercase()} track from ${year}.",
                "Going back to ${year} for this ${genre.lowercase()} one."
            ).random()
            album.isNotBlank() && genre.isNotBlank() -> listOf(
                "Off the album \"${album}\", and a ${genre.lowercase()} cut at heart.",
                "From \"${album}\" — ${genre.lowercase()} all the way."
            ).random()
            year.isNotBlank() -> "This one goes back to ${year}."
            album.isNotBlank() -> "It comes off the album \"${album}\"."
            genre.isNotBlank() -> "A ${genre.lowercase()} track."
            else -> ""
        }
        if (line.isBlank()) return ""
        return if (info.tags.isNotEmpty())
            "$line Fans usually tag it \"${info.tags.take(2).joinToString(", ")}\"."
        else line
    }

    private fun chineseScriptTemplate(
        prev: Song?,
        next: Song,
        info: SongInfoEnricher.SongInfo?,
        detail: String
    ): DjScript {
        val opener = buildList {
            add("好的，接下来让我们一起听${next.artist}带来的《${next.name}》。")
            add("下一首送给大家，来自${next.artist}的《${next.name}》。")
            add("让音乐继续，接下来是${next.artist}的《${next.name}》。")
            if (prev != null) add("刚才${prev.artist}的《${prev.name}》听得还过瘾吗？接下来换个心情，${next.artist}的《${next.name}》。")
            else add("先来一首${next.artist}的《${next.name}》，给今天开个场。")
        }.random()
        val background = chineseBackground(next, info).ifBlank { chineseAtmosphere() }
        val closer = listOf(
            "一起来感受一下吧！",
            "把音量调大一点，好好享受。",
            "希望这首歌能陪你度过接下来的几分钟。",
            "戴上耳机，沉浸进去吧！"
        ).random()
        val text = listOf(opener, background, closer).filter { it.isNotBlank() }.joinToString("")
        return DjScript(text, DjScriptOrigin.TEMPLATE, detail, hasFacts(info))
    }

    private fun englishScriptTemplate(
        prev: Song?,
        next: Song,
        info: SongInfoEnricher.SongInfo?,
        detail: String
    ): DjScript {
        val opener = buildList {
            add("Alright! Coming up next, here's \"${next.name}\" by ${next.artist}.")
            add("Up next on your playlist, it's ${next.artist} with \"${next.name}\".")
            if (prev != null) add("What a track that was. Let's switch gears with ${next.artist} and \"${next.name}\".")
            else add("Let's open with ${next.artist} and \"${next.name}\".")
            add("And now, something special — \"${next.name}\" by ${next.artist}.")
        }.random()
        val background = englishBackground(next, info).ifBlank { englishAtmosphere() }
        val closer = listOf(
            "Hope you love this one!",
            "Turn it up and enjoy.",
            "Let it play — this one's worth your full attention.",
            "Sit back and enjoy every second of it!"
        ).random()
        val text = listOf(opener, background, closer).filter { it.isNotBlank() }.joinToString(" ")
        return DjScript(text, DjScriptOrigin.TEMPLATE, detail, hasFacts(info))
    }

    private fun chineseIntroTemplate(
        song: Song,
        info: SongInfoEnricher.SongInfo?,
        detail: String
    ): DjScript {
        val opener = buildList {
            add("接下来这首，是${song.artist}的《${song.name}》。")
            add("这首歌来自${song.artist}，《${song.name}》。")
            add("为你带来${song.artist}的《${song.name}》。")
            add("把接下来的时间，交给${song.artist}的《${song.name}》。")
        }.random()
        val background = chineseBackground(song, info).ifBlank { chineseAtmosphere() }
        val closer = listOf(
            "送给此刻正在收听的你！",
            "希望它能给你带来一个好心情。",
            "一起来听吧！",
            "让旋律带着你走一会儿。"
        ).random()
        val text = listOf(opener, background, closer).filter { it.isNotBlank() }.joinToString("")
        return DjScript(text, DjScriptOrigin.TEMPLATE, detail, hasFacts(info))
    }

    private fun englishIntroTemplate(
        song: Song,
        info: SongInfoEnricher.SongInfo?,
        detail: String
    ): DjScript {
        val opener = buildList {
            add("Here's \"${song.name}\" by ${song.artist}.")
            add("Let's kick it off with ${song.artist} and \"${song.name}\".")
            add("Coming your way, it's \"${song.name}\" by ${song.artist}.")
            add("Time for something great — ${song.artist} with \"${song.name}\".")
        }.random()
        val background = englishBackground(song, info).ifBlank { englishAtmosphere() }
        val closer = listOf(
            "Enjoy!",
            "Hope it finds you well.",
            "Here we go!",
            "This one's for you."
        ).random()
        val text = listOf(opener, background, closer).filter { it.isNotBlank() }.joinToString(" ")
        return DjScript(text, DjScriptOrigin.TEMPLATE, detail, hasFacts(info))
    }
}
