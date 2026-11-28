package app.caption

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 번역기가 자주 틀리게 옮기는 게임·밈 용어를 바로잡습니다 (assets/glossary.json).
 *
 * 번역문에 알려진 오역이 있고 원문에 그 용어가 실제로 있을 때만 정답으로 바꿉니다.
 * 정상 번역이 망가지지 않도록 다음 조건을 둡니다.
 * - 한 글자짜리 원문 용어와 오역은 쓰지 않습니다. 다른 말의 일부에 걸리기 쉽습니다.
 * - 이미 정답으로 옮긴 부분은 건드리지 않고, 바꾼 결과를 다시 바꾸지 않습니다.
 * - 영문 용어는 단어 전체가 같을 때만 인정합니다.
 */
class Glossary private constructor(private val entries: List<Entry>) {
    private class Entry(
        val ko: String,
        val zh: String,
        val koTerms: List<String>,
        val zhTerms: List<String>,
        val wrongKo: List<String>,
        val wrongZh: List<String>,
    )

    private class Fix(val wrong: String, val correct: String)

    fun fix(source: String, translated: String, direction: Direction): String {
        val toKorean = direction == Direction.ZH_KO
        val fixes = entries.flatMap { entry ->
            val sourceTerms = if (toKorean) entry.zhTerms else entry.koTerms
            val correct = if (toKorean) entry.ko else entry.zh
            val wrongs = if (toKorean) entry.wrongKo else entry.wrongZh
            if (sourceTerms.none { pattern(it).containsMatchIn(source) }) emptyList()
            else wrongs.filter { it != correct }.map { Fix(it, correct) }
        }
        if (fixes.isEmpty()) return translated

        // 확정한 부분은 본문에 나오지 않는 임시 문자 하나로 가려 둡니다.
        val held = mutableListOf<String>()
        fun hold(value: String): String {
            held.add(value)
            return (FIRST_PLACEHOLDER + held.size - 1).toChar().toString()
        }

        var text = translated
        fixes.map { it.correct }.distinct().sortedByDescending { it.length }.forEach { correct ->
            text = Regex(Regex.escape(correct)).replace(text) { hold(it.value) }
        }
        fixes.sortedByDescending { it.wrong.length }.forEach { fix ->
            text = pattern(fix.wrong).replace(text) { hold(fix.correct) }
        }
        return buildString {
            text.forEach { char ->
                val index = char.code - FIRST_PLACEHOLDER
                if (index in held.indices) append(held[index]) else append(char)
            }
        }
    }

    private fun pattern(term: String): Regex =
        if (term.all { it.code < 128 }) {
            Regex("(?<![A-Za-z0-9])${Regex.escape(term)}(?![A-Za-z0-9])", RegexOption.IGNORE_CASE)
        } else {
            Regex(Regex.escape(term))
        }

    companion object {
        private const val FIRST_PLACEHOLDER = 0xE000 // 사용자 정의 영역
        private const val MIN_LENGTH = 2

        /** 파일을 읽지 못하면 아무것도 바꾸지 않는 빈 용어집을 돌려줍니다. */
        fun load(context: Context): Glossary {
            val entries = runCatching {
                val text = context.assets.open("glossary.json").bufferedReader().use { it.readText() }
                val array = JSONArray(text.removePrefix("﻿"))
                List(array.length()) { entry(array.getJSONObject(it)) }
            }.getOrDefault(emptyList())
            return Glossary(entries)
        }

        private fun entry(item: JSONObject): Entry {
            val ko = item.getString("ko")
            val zh = item.getString("zh")
            fun usable(words: List<String>) = words.filter { it.length >= MIN_LENGTH }
            return Entry(
                ko = ko,
                zh = zh,
                koTerms = usable(listOf(ko) + strings(item, "ko_alt")),
                zhTerms = usable(listOf(zh) + strings(item, "zh_alt")),
                wrongKo = usable(strings(item, "wrong_ko")),
                wrongZh = usable(strings(item, "wrong_zh")),
            )
        }

        private fun strings(item: JSONObject, name: String): List<String> {
            val array = item.optJSONArray(name) ?: return emptyList()
            return List(array.length()) { array.getString(it) }
        }
    }
}
