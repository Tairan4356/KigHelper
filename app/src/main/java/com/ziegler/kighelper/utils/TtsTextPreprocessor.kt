package com.ziegler.kighelper.utils

import com.ziegler.kighelper.data.TtsLanguageOption
import java.util.Locale

/**
 * 语音合成前的文本预处理、多语言脚本识别与繁简适配工具。
 *
 * 职责：
 * 1. 清洗会干扰端侧神经 TTS 音素前端的 Emoji、装饰符号和常见颜文字；
 * 2. 识别文本主语言（zh-CN / zh-TW / ja / en）及中英混排（code-switching）；
 * 3. 在将繁体中文文本路由至仅支持简体中文的端侧模型时，提供轻量繁转简适配，避免 OOV 静音或读错。
 */
object TtsTextPreprocessor {

    data class TextAnalysis(
        val cleanedText: String,
        val primaryLanguage: String,
        val detectedLanguages: Set<String>,
        val isMixedZhEn: Boolean,
        val hasTraditionalChinese: Boolean
    )

    // 常见颜文字括号片段（要求内部含典型装饰/颜文字元，避免误删普通括号注释如 "(拍照)" 或 "(hello)"）
    private val KAOMOJI_PAREN_REGEX = Regex(
        """[╮╭ヾﾉ\\/]?\s*[（(][^)）]{1,18}[)）]\s*[╯╰ﾉヾ\\/︵┻━┬☆♡♪~*]*"""
    )
    private val KAOMOJI_SIGNAL_CHARS = setOf(
        '▽',
        'ω',
        '・',
        '°',
        '□',
        '｡',
        '•',
        '︿',
        '≦',
        '≧',
        '´',
        '`',
        '╯',
        '╰',
        '╮',
        '╭',
        'Д',
        '∀',
        'ε',
        'з',
        'っ',
        'ﾉ',
        'ヾ',
        '☆',
        '★',
        '♡',
        '♥',
        '♪',
        '♫',
        '✿',
        '❀',
        '✧',
        '✦',
        'ಥ',
        '╥',
        '﹏',
        '＞',
        '＜',
        '＾',
        '^',
        '¬',
        '￣',
        '▽',
        '∇',
        '益',
        '皿',
        '｀',
        'ˊ',
        'ˋ',
        'ﾟ',
        'д',
        'ㅂ',
        'ㅅ',
        'ㅍ',
        'ㅁ',
        'ㅎ',
        '艸',
        'ゝ',
        '〃'
    )
    private val MULTI_SPACE_REGEX = Regex("""\s+""")
    private val SPACE_BEFORE_CJK_PUNCT_REGEX = Regex("""\s+([。，、！？；：）》」』])""")

    /**
     * 清除 Emoji、装饰符与颜文字，保留正常语言文字、数字及标点。
     */
    fun stripNonSpeechSymbols(raw: String): String {
        if (raw.isEmpty()) return ""
        val withoutKaomoji = KAOMOJI_PAREN_REGEX.replace(raw) { match ->
            val value = match.value
            if (looksLikeKaomoji(value)) " " else value
        }

        val sb = StringBuilder(withoutKaomoji.length)
        var i = 0
        while (i < withoutKaomoji.length) {
            val cp = withoutKaomoji.codePointAt(i)
            val charCount = Character.charCount(cp)
            if (!isNonSpeechCodePoint(cp)) {
                sb.appendCodePoint(cp)
            } else if (sb.isNotEmpty() && !sb.last().isWhitespace()) {
                sb.append(' ')
            }
            i += charCount
        }

        return sb.toString().replace(MULTI_SPACE_REGEX, " ")
            .replace(SPACE_BEFORE_CJK_PUNCT_REGEX, "$1").trim()
    }

    /**
     * 分析文本语言构成并返回清洗结果。
     */
    fun analyze(rawText: String, appLanguageTag: String = "zh-CN"): TextAnalysis {
        val cleaned = stripNonSpeechSymbols(rawText)
        var kanaCount = 0
        var hangulCount = 0
        var hanCount = 0
        var cyrillicCount = 0
        var arabicCount = 0
        var thaiCount = 0
        var devanagariCount = 0
        var greekCount = 0
        var hebrewCount = 0
        var latinCount = 0
        var hasTraditionalOnly = false

        var i = 0
        while (i < cleaned.length) {
            val ch = cleaned[i]
            val code = ch.code
            when {
                isKana(code) -> kanaCount++
                isHangul(code) -> hangulCount++
                isHan(code) -> {
                    hanCount++
                    if (ch in TRAD_TO_SIMP_MAP) {
                        hasTraditionalOnly = true
                    }
                }

                isCyrillic(code) -> cyrillicCount++
                isArabic(code) -> arabicCount++
                isThai(code) -> thaiCount++
                isDevanagari(code) -> devanagariCount++
                isGreek(code) -> greekCount++
                isHebrew(code) -> hebrewCount++
                ch in 'A'..'Z' || ch in 'a'..'z' -> latinCount++
            }
            i++
        }

        val detected = linkedSetOf<String>()
        val prefersTraditional = hasTraditionalOnly || isTraditionalChineseTag(appLanguageTag)
        if (kanaCount > 0) {
            detected.add("ja")
        } else if (hangulCount > 0) {
            detected.add("ko")
        } else if (hanCount > 0) {
            detected.add(if (prefersTraditional) "zh-TW" else "zh-CN")
        }
        if (cyrillicCount > 0) detected.add("ru")
        if (arabicCount > 0) detected.add("ar")
        if (thaiCount > 0) detected.add("th")
        if (devanagariCount > 0) detected.add("hi")
        if (greekCount > 0) detected.add("el")
        if (hebrewCount > 0) detected.add("he")
        if (latinCount > 0) {
            detected.add("en")
        }

        val primaryLanguage = when {
            kanaCount > 0 -> "ja"
            hangulCount > 0 -> "ko"
            hanCount > 0 -> if (prefersTraditional) "zh-TW" else "zh-CN"
            cyrillicCount > 0 -> "ru"
            arabicCount > 0 -> "ar"
            thaiCount > 0 -> "th"
            devanagariCount > 0 -> "hi"
            greekCount > 0 -> "el"
            hebrewCount > 0 -> "he"
            latinCount > 0 -> "en"
            else -> normalizeAppLanguageFallback(appLanguageTag)
        }

        val isMixedZhEn = kanaCount == 0 && hangulCount == 0 && hanCount > 0 && latinCount >= 2

        return TextAnalysis(
            cleanedText = cleaned,
            primaryLanguage = primaryLanguage,
            detectedLanguages = detected,
            isMixedZhEn = isMixedZhEn,
            hasTraditionalChinese = hasTraditionalOnly
        )
    }

    /**
     * 结合用户 TTS 语言偏好与应用语言，推导本次朗读的目标语言标签。
     */
    fun resolveTargetLanguage(
        analysis: TextAnalysis, option: TtsLanguageOption, appLanguageTag: String
    ): String {
        option.languageTag?.let { return it }
        if (option == TtsLanguageOption.FOLLOW_APP) {
            val appFallback = normalizeAppLanguageFallback(appLanguageTag)
            val appBucket = canonicalLanguageBucket(appFallback)
            // 如果文本明显属于另一种脚本（例如中文界面下输入了日文或纯英文短语），优先按文本脚本路由
            if (analysis.detectedLanguages.isNotEmpty() && analysis.detectedLanguages.none {
                    canonicalLanguageBucket(
                        it
                    ) == appBucket
                }) {
                return analysis.primaryLanguage
            }
            return appFallback
        }
        return analysis.primaryLanguage
    }

    /**
     * 将常见繁体中文字符转换为简体中文，供仅覆盖简体字表的端侧中文模型使用。
     */
    fun toSimplifiedChinese(text: String): String {
        if (text.isEmpty()) return text
        var changed = false
        val sb = StringBuilder(text.length)
        for (ch in text) {
            val mapped = TRAD_TO_SIMP_MAP[ch]
            if (mapped != null) {
                sb.append(mapped)
                changed = true
            } else {
                sb.append(ch)
            }
        }
        return if (changed) sb.toString() else text
    }

    private fun looksLikeKaomoji(segment: String): Boolean {
        val inner = segment.substringAfter('(').substringAfter('（').substringBeforeLast(')')
            .substringBeforeLast('）').trim()
        if (inner.isEmpty()) return false
        var signalCount = 0
        var wordCount = 0
        for (ch in inner) {
            when {
                ch in KAOMOJI_SIGNAL_CHARS -> signalCount++
                isHan(ch.code) || isKana(ch.code) -> wordCount++
                ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' -> wordCount++
            }
        }
        if (signalCount == 0) return false
        // 如果包含颜文字元且正常文字极少，认定为颜文字
        return wordCount <= 2 || signalCount >= wordCount
    }

    private fun isNonSpeechCodePoint(cp: Int): Boolean {
        return when (cp) {
            0x200D, // Zero Width Joiner
            0x20E3, // Combining Enclosing Keycap
            0xFE0E, 0xFE0F, // Variation Selectors
            0x200B, 0x200C, 0xFEFF -> true

            in 0x1F000..0x1FAFF, // Emoji / Pictographs / Emoticons / Symbols
            in 0x2300..0x23FF,   // Misc Technical (⌚⏰ etc.)
            in 0x2500..0x257F,   // Box Drawing (┻━┻ etc.)
            in 0x25A0..0x25FF,   // Geometric Shapes (★☆●■)
            in 0x2600..0x27BF,   // Misc Symbols & Dingbats (☀✨❤✔)
            in 0x2B00..0x2BFF,   // Misc Symbols & Arrows (⭐⬇)
            in 0xE0020..0xE007F -> true

            else -> false
        }
    }

    private fun isKana(code: Int): Boolean {
        return code in 0x3040..0x309F || // Hiragana
                code in 0x30A0..0x30FF ||    // Katakana
                code in 0x31F0..0x31FF ||    // Katakana Phonetic Extensions
                code in 0xFF66..0xFF9F       // Halfwidth Katakana
    }

    private fun isHan(code: Int): Boolean {
        return code in 0x3400..0x4DBF || code in 0x4E00..0x9FFF
    }

    private fun isHangul(code: Int): Boolean {
        return code in 0xAC00..0xD7AF || code in 0x1100..0x11FF || code in 0x3130..0x318F
    }

    private fun isCyrillic(code: Int): Boolean = code in 0x0400..0x04FF

    private fun isArabic(code: Int): Boolean = code in 0x0600..0x06FF

    private fun isThai(code: Int): Boolean = code in 0x0E00..0x0E7F

    private fun isDevanagari(code: Int): Boolean = code in 0x0900..0x097F

    private fun isGreek(code: Int): Boolean = code in 0x0370..0x03FF

    private fun isHebrew(code: Int): Boolean = code in 0x0590..0x05FF

    private fun isTraditionalChineseTag(tag: String): Boolean {
        val normalized = tag.replace('_', '-').lowercase(Locale.ROOT)
        return normalized == "zh-tw" || normalized == "zh-hk" || normalized == "zh-mo" || normalized.contains(
            "hant"
        )
    }

    private fun normalizeAppLanguageFallback(appLanguageTag: String): String {
        val normalized = appLanguageTag.replace('_', '-').trim()
        if (normalized.isEmpty()) return "en"
        val lower = normalized.lowercase(Locale.ROOT)
        return when {
            lower == "zh-tw" || lower == "zh-hk" || lower.contains("hant") -> "zh-TW"
            lower == "zh" || lower.startsWith("zh-") -> "zh-CN"
            lower == "ja" || lower.startsWith("ja-") -> "ja"
            lower == "en" || lower.startsWith("en-") -> "en"
            else -> normalized
        }
    }

    // 高频繁简对照表（严格 1-to-1 字符映射，覆盖日常沟通、Kig 社交互动及界面高频词）
    private val TRAD_TO_SIMP_PAIRS: List<Pair<Char, Char>> = listOf(
        // 高频核心繁简对照（精选去重，严格验证）
        '萬' to '万',
        '與' to '与',
        '專' to '专',
        '業' to '业',
        '務' to '务',
        '東' to '东',
        '絲' to '丝',
        '丟' to '丢',
        '兩' to '两',
        '嚴' to '严',
        '喪' to '丧',
        '個' to '个',
        '豐' to '丰',
        '臨' to '临',
        '為' to '为',
        '麗' to '丽',
        '舉' to '举',
        '麼' to '么',
        '義' to '义',
        '烏' to '乌',
        '樂' to '乐',
        '喬' to '乔',
        '習' to '习',
        '鄉' to '乡',
        '書' to '书',
        '買' to '买',
        '亂' to '乱',
        '爭' to '争',
        '於' to '于',
        '虧' to '亏',
        '雲' to '云',
        '亞' to '亚',
        '產' to '产',
        '畝' to '亩',
        '親' to '亲',
        '億' to '亿',
        '僅' to '仅',
        '從' to '从',
        '倉' to '仓',
        '儀' to '仪',
        '們' to '们',
        '價' to '价',
        '眾' to '众',
        '優' to '优',
        '會' to '会',
        '傘' to '伞',
        '偉' to '伟',
        '傳' to '传',
        '傷' to '伤',
        '倫' to '伦',
        '偽' to '伪',
        '體' to '体',
        '餘' to '余',
        '傭' to '佣',
        '併' to '并',
        '來' to '来',
        '俠' to '侠',
        '侶' to '侣',
        '側' to '侧',
        '偵' to '侦',
        '備' to '备',
        '債' to '债',
        '傾' to '倾',
        '僑' to '侨',
        '僕' to '仆',
        '儉' to '俭',
        '償' to '偿',
        '儲' to '储',
        '兌' to '兑',
        '兒' to '儿',
        '黨' to '党',
        '內' to '内',
        '蘭' to '兰',
        '關' to '关',
        '興' to '兴',
        '養' to '养',
        '獸' to '兽',
        '冊' to '册',
        '寫' to '写',
        '軍' to '军',
        '農' to '农',
        '沖' to '冲',
        '決' to '决',
        '況' to '况',
        '涼' to '凉',
        '減' to '减',
        '湊' to '凑',
        '凜' to '凛',
        '幾' to '几',
        '鳳' to '凤',
        '憑' to '凭',
        '凱' to '凯',
        '鑿' to '凿',
        '劃' to '划',
        '劉' to '刘',
        '則' to '则',
        '剛' to '刚',
        '創' to '创',
        '刪' to '删',
        '別' to '别',
        '劑' to '剂',
        '勁' to '劲',
        '動' to '动',
        '勛' to '勋',
        '勝' to '胜',
        '勞' to '劳',
        '勢' to '势',
        '勸' to '劝',
        '匯' to '汇',
        '區' to '区',
        '醫' to '医',
        '華' to '华',
        '協' to '协',
        '單' to '单',
        '賣' to '卖',
        '佔' to '占',
        '衛' to '卫',
        '卻' to '却',
        '廠' to '厂',
        '歷' to '历',
        '厲' to '厉',
        '壓' to '压',
        '厭' to '厌',
        '廁' to '厕',
        '廂' to '厢',
        '廈' to '厦',
        '廚' to '厨',
        '參' to '参',
        '雙' to '双',
        '發' to '发',
        '變' to '变',
        '敘' to '叙',
        '疊' to '叠',
        '葉' to '叶',
        '號' to '号',
        '嘆' to '叹',
        '後' to '后',
        '嚇' to '吓',
        '聽' to '听',
        '啟' to '启',
        '吳' to '吴',
        '吶' to '呐',
        '嘔' to '呕',
        '員' to '员',
        '嗆' to '呛',
        '嗚' to '呜',
        '嗎' to '吗',
        '鹹' to '咸',
        '響' to '响',
        '啞' to '哑',
        '喚' to '唤',
        '唸' to '念',
        '問' to '问',
        '噴' to '喷',
        '嘗' to '尝',
        '嘩' to '哗',
        '噸' to '吨',
        '噹' to '当',
        '嚐' to '尝',
        '囉' to '啰',
        '團' to '团',
        '園' to '园',
        '圍' to '围',
        '國' to '国',
        '圖' to '图',
        '圓' to '圆',
        // 日常高频动词/名词/形容词/功能词
        '這' to '这',
        '裡' to '里',
        '裏' to '里',
        '邊' to '边',
        '點' to '点',
        '對' to '对',
        '錯' to '错',
        '請' to '请',
        '謝' to '谢',
        '歡' to '欢',
        '愛' to '爱',
        '開' to '开',
        '說' to '说',
        '語' to '语',
        '聲' to '声',
        '見' to '见',
        '讀' to '读',
        '幫' to '帮',
        '給' to '给',
        '讓' to '让',
        '過' to '过',
        '還' to '还',
        '經' to '经',
        '現' to '现',
        '時' to '时',
        '鐘' to '钟',
        '週' to '周',
        '樣' to '样',
        '誰' to '谁',
        '係' to '系',
        '沒' to '没',
        '煩' to '烦',
        '題' to '题',
        '當' to '当',
        '氣' to '气',
        '興' to '兴',
        '歡' to '欢',
        '帥' to '帅',
        '簽' to '签',
        '擁' to '拥',
        '貼' to '贴',
        '轉' to '转',
        '揮' to '挥',
        '頭' to '头',
        '搖' to '摇',
        '緊' to '紧',
        '張' to '张',
        '餓' to '饿',
        '熱' to '热',
        '馬' to '马',
        '來' to '来',
        '台' to '台',
        '階' to '阶',
        '擠' to '挤',
        // 应用 & 社交 & TTS 领域高频字
        '聯' to '联',
        '繫' to '系',
        '絡' to '络',
        '紅' to '红',
        '書' to '书',
        '賬' to '账',
        '帳' to '帐',
        '掃' to '扫',
        '碼' to '码',
        '維' to '维',
        '像' to '像',
        '暱' to '昵',
        '稱' to '称',
        '讚' to '赞',
        '評' to '评',
        '論' to '论',
        '訊' to '讯',
        '視' to '视',
        '頻' to '频',
        '音' to '音',
        '設' to '设',
        '選' to '选',
        '項' to '项',
        '換' to '换',
        '閉' to '闭',
        '顯' to '显',
        '隱' to '隐',
        '調' to '调',
        '編' to '编',
        '輯' to '辑',
        '匯' to '汇',
        '導' to '导',
        '載' to '载',
        '裝' to '装',
        '級' to '级',
        '暫' to '暂',
        '繼' to '继',
        '續' to '续',
        '試' to '试',
        '錄' to '录',
        '現' to '现',
        '離' to '离',
        '線' to '线',
        '網' to '网',
        '雲' to '云',
        '藍' to '蓝',
        '機' to '机',
        '揚' to '扬',
        '麥' to '麦',
        '風' to '风',
        '備' to '备',
        '連' to '连',
        '斷' to '断',
        '電' to '电',
        '螢' to '荧',
        '鎖' to '锁',
        '鏡' to '镜',
        '冊' to '册',
        '庫' to '库',
        '檔' to '档',
        '資' to '资',
        '夾' to '夹',
        '緩' to '缓',
        '誌' to '志',
        '錯' to '错',
        '敗' to '败',
        '準' to '准',
        '進' to '进',
        '儲' to '储',
        '確' to '确',
        '認' to '认',
        '躍' to '跃',
        '繁' to '繁',
        '簡' to '简',
        '漢' to '汉',
        '粵' to '粤',
        '韓' to '韩',
        '詞' to '词',
        '線' to '线',
        '預' to '预',
        '訂' to '订',
        '義' to '义',
        '溝' to '沟',
        '輔' to '辅',
        '軟' to '软',
        '應' to '应',
        '許' to '许',
        '協' to '协',
        '議' to '议',
        '源' to '源',
        '費' to '费',
        '單' to '单',
        '搜' to '搜',
        '尋' to '寻',
        '篩' to '筛',
        '標' to '标',
        '籤' to '签',
        '類' to '类',
        '說' to '说',
        '簡' to '简',
        '註' to '注',
        '狀' to '状',
        '態' to '态',
        '數' to '数',
        '長' to '长',
        '寬' to '宽',
        '質' to '质',
        '流' to '流',
        '暢' to '畅',
        '穩' to '稳',
        '隱' to '隐',
        '權' to '权',
        '統' to '统',
        '計' to '计',
        '顏' to '颜',
        '風' to '风',
        '淺' to '浅',
        '隨' to '随',
        '區' to '区',
        '點' to '点',
        '節' to '节',
        '動' to '动',
        '會' to '会',
        '場' to '场',
        '館' to '馆',
        '攝' to '摄',
        '師' to '师',
        '妝' to '妆',
        '殼' to '壳',
        '裝' to '装',
        '髮' to '发',
        '動' to '动',
        '體' to '体',
        '驗' to '验',
        '願' to '愿',
        '夢' to '梦',
        '劃' to '划',
        '達' to '达',
        '結' to '结',
        '歸' to '归',
        // 常用补充
        '實' to '实',
        '際' to '际',
        '該' to '该',
        '須' to '须',
        '覺' to '觉',
        '為' to '为',
        '瞭' to '了',
        '記' to '记',
        '現' to '现',
        '聞' to '闻',
        '學' to '学',
        '練' to '练',
        '娛' to '娱',
        '遊' to '游',
        '戲' to '戏',
        '畫' to '画',
        '繪' to '绘',
        '製' to '制',
        '組' to '组',
        '維' to '维',
        '護' to '护',
        '潔' to '洁',
        '攜' to '携',
        '帶' to '带',
        '勵' to '励',
        '諒' to '谅',
        '關' to '关',
        '顧' to '顾',
        '尋' to '寻',
        '擇' to '择',
        '決' to '决',
        '較' to '较',
        '區' to '区',
        '響' to '响',
        '條' to '条',
        '況' to '况',
        '難' to '难',
        '辦' to '办',
        '經' to '经',
        '識' to '识',
        '準' to '准',
        '規' to '规',
        '則' to '则',
        '習' to '习',
        '慣' to '惯',
        '變' to '变',
        '發' to '发',
        '進' to '进',
        '處' to '处',
        '達' to '达',
        '滿' to '满',
        '適' to '适',
        '複' to '复',
        '雜' to '杂',
        '輕' to '轻',
        '鬆' to '松',
        '專' to '专',
        '細' to '细',
        '誠' to '诚',
        '擔' to '担',
        '傷' to '伤',
        '夠' to '够',
        '麼' to '么',
        '無' to '无',
        '舊' to '旧',
        '新' to '新',
        '將' to '将',
        '總' to '总',
        '結' to '结',
        '與' to '与',
        '並' to '并',
        '雖' to '虽',
        '卻' to '却',
        '讓' to '让',
        '給' to '给',
        '對' to '对',
        '於' to '于',
        '從' to '从',
        '向' to '向',
        '往' to '往',
        '剛' to '刚',
        '著' to '着',
        '嗎' to '吗',
        '將' to '将',
        '賣' to '卖',
        '買' to '买',
        '車' to '车',
        '門' to '门',
        '間' to '间',
        '開' to '开',
        '關' to '关',
        '問' to '问',
        '題' to '题',
        '頁' to '页',
        '項' to '项',
        '順' to '顺',
        '須' to '须',
        '預' to '预',
        '領' to '领',
        '頭' to '头',
        '顏' to '颜',
        '願' to '愿',
        '類' to '类',
        '顧' to '顾',
        '顯' to '显',
        '風' to '风',
        '飛' to '飞',
        '飲' to '饮',
        '飯' to '饭',
        '館' to '馆',
        '餓' to '饿',
        '馬' to '马',
        '驚' to '惊',
        '驗' to '验',
        '體' to '体',
        '魚' to '鱼',
        '鳥' to '鸟',
        '點' to '点',
        '齊' to '齐',
        '龍' to '龙',
        '寶' to '宝',
        '貝' to '贝',
        '貴' to '贵',
        '貼' to '贴',
        '費' to '费',
        '賀' to '贺',
        '資' to '资',
        '贈' to '赠',
        '贊' to '赞',
        '贏' to '赢',
        '趕' to '赶',
        '趙' to '赵',
        '軟' to '软',
        '輕' to '轻',
        '載' to '载',
        '較' to '较',
        '輔' to '辅',
        '輛' to '辆',
        '輩' to '辈',
        '輝' to '辉',
        '輪' to '轮',
        '輸' to '输',
        '轉' to '转',
        '辦' to '办',
        '辭' to '辞',
        '農' to '农',
        '邊' to '边',
        '達' to '达',
        '違' to '违',
        '連' to '连',
        '週' to '周',
        '進' to '进',
        '運' to '运',
        '過' to '过',
        '適' to '适',
        '選' to '选',
        '遺' to '遗',
        '還' to '还',
        '邁' to '迈',
        '鄰' to '邻',
        '鄭' to '郑',
        '醫' to '医',
        '釋' to '释',
        '針' to '针',
        '釣' to '钓',
        '鈴' to '铃',
        '銀' to '银',
        '銅' to '铜',
        '銷' to '销',
        '鎖' to '锁',
        '鍋' to '锅',
        '鍵' to '键',
        '鐘' to '钟',
        '鐵' to '铁',
        '鑑' to '鉴',
        '長' to '长',
        '閃' to '闪',
        '閉' to '闭',
        '閒' to '闲',
        '悶' to '闷',
        '閘' to '闸',
        '鬧' to '闹',
        '閱' to '阅',
        '隊' to '队',
        '陽' to '阳',
        '陰' to '阴',
        '陣' to '阵',
        '階' to '阶',
        '際' to '际',
        '陸' to '陆',
        '陳' to '陈',
        '險' to '险',
        '隨' to '随',
        '隱' to '隐',
        '難' to '难',
        '雲' to '云',
        '電' to '电',
        '靈' to '灵',
        '靜' to '静',
        '響' to '响',
        '頂' to '顶',
        '頃' to '顷',
        '預' to '预',
        '頑' to '顽',
        '頓' to '顿',
        '頗' to '颇',
        '頻' to '频',
        '顆' to '颗',
        '題' to '题',
        '額' to '额',
        '顏' to '颜',
        '願' to '愿'
    ).filter { (trad, simp) -> trad != simp }

    internal val TRAD_TO_SIMP_MAP: Map<Char, Char> = TRAD_TO_SIMP_PAIRS.toMap()
}
