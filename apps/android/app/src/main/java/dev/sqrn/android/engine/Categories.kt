package dev.sqrn.android.engine

import dev.sqrn.android.data.db.CategoryEntity
import dev.sqrn.android.data.model.CategoryModel

val MODERN_PALETTE_DARK: List<String> = listOf(
    "#5E8BFF",
    "#34D399",
    "#22D3EE",
    "#F5B041",
    "#F46A85",
    "#A78BFA",
    "#FB7D5B",
    "#D9BE8A",
    "#56B4E9",
    "#E9C85B",
    "#E273D9",
    "#7E869A",
)

val MODERN_PALETTE_LIGHT: List<String> = listOf(
    "#3B6EF5",
    "#10A372",
    "#0891B2",
    "#D98218",
    "#E13B60",
    "#7C58EB",
    "#EA5838",
    "#9F7F40",
    "#1D8CC8",
    "#B58D14",
    "#C03CB5",
    "#606778",
)

val DEFAULT_UNCATEGORIZED: CategoryModel = CategoryModel(
    categoryId = "uncategorized",
    name = "Uncategorized",
    iconKey = "cat_uncategorized",
    colorDark = "#4B5060",
    colorLight = "#949BAD",
    sortOrder = 99,
    isSystem = true,
)

val SEEDED_CATEGORIES: List<CategoryModel> = listOf(
    CategoryModel(
        categoryId = "dev",
        name = "Development",
        iconKey = "cat_dev",
        colorDark = "#5E8BFF",
        colorLight = "#3B6EF5",
        sortOrder = 1,
        isSystem = true,
    ),
    CategoryModel(
        categoryId = "study",
        name = "Study",
        iconKey = "cat_study",
        colorDark = "#34D399",
        colorLight = "#10A372",
        sortOrder = 2,
        isSystem = true,
    ),
    CategoryModel(
        categoryId = "work",
        name = "Work",
        iconKey = "cat_work",
        colorDark = "#22D3EE",
        colorLight = "#0891B2",
        sortOrder = 3,
        isSystem = true,
    ),
    CategoryModel(
        categoryId = "comm",
        name = "Communication",
        iconKey = "cat_comm",
        colorDark = "#F5B041",
        colorLight = "#D98218",
        sortOrder = 4,
        isSystem = true,
    ),
    CategoryModel(
        categoryId = "social",
        name = "Social",
        iconKey = "cat_social",
        colorDark = "#F46A85",
        colorLight = "#E13B60",
        sortOrder = 5,
        isSystem = true,
    ),
    CategoryModel(
        categoryId = "ent",
        name = "Entertainment",
        iconKey = "cat_ent",
        colorDark = "#A78BFA",
        colorLight = "#7C58EB",
        sortOrder = 6,
        isSystem = true,
    ),
    CategoryModel(
        categoryId = "games",
        name = "Games",
        iconKey = "cat_games",
        colorDark = "#FB7D5B",
        colorLight = "#EA5838",
        sortOrder = 7,
        isSystem = true,
    ),
    CategoryModel(
        categoryId = "read",
        name = "Reading",
        iconKey = "cat_read",
        colorDark = "#D9BE8A",
        colorLight = "#9F7F40",
        sortOrder = 8,
        isSystem = true,
    ),
    CategoryModel(
        categoryId = "browse",
        name = "Browsing",
        iconKey = "cat_browse",
        colorDark = "#56B4E9",
        colorLight = "#1D8CC8",
        sortOrder = 9,
        isSystem = true,
    ),
    CategoryModel(
        categoryId = "faith",
        name = "Faith",
        iconKey = "cat_faith",
        colorDark = "#E9C85B",
        colorLight = "#B58D14",
        sortOrder = 10,
        isSystem = true,
    ),
    CategoryModel(
        categoryId = "create",
        name = "Creative",
        iconKey = "cat_create",
        colorDark = "#E273D9",
        colorLight = "#C03CB5",
        sortOrder = 11,
        isSystem = true,
    ),
    CategoryModel(
        categoryId = "util",
        name = "Utilities",
        iconKey = "cat_util",
        colorDark = "#7E869A",
        colorLight = "#606778",
        sortOrder = 12,
        isSystem = true,
    ),
    DEFAULT_UNCATEGORIZED,
)

fun seededCategoryEntities(nowUtcMs: Long): List<CategoryEntity> =
    SEEDED_CATEGORIES.map { cat ->
        CategoryEntity(
            categoryId = cat.categoryId,
            name = cat.name,
            iconKey = cat.iconKey,
            colorDark = cat.colorDark,
            colorLight = cat.colorLight,
            sortOrder = cat.sortOrder,
            isSystem = cat.isSystem,
            version = 1L,
            deleted = false,
            updatedUtcMs = nowUtcMs,
        )
    }

internal val CANONICAL_ANDROID_PACKAGE_MAP: Map<String, String> = mapOf(
    "com.google.android.youtube" to "google.youtube",
    "org.telegram.messenger" to "telegram.desktop",
    "org.telegram.messenger.web" to "telegram.desktop",
    "com.tencent.mm" to "tencent.wechat",
    "md.obsidian" to "md.obsidian",
    "com.ichi2.anki" to "anki.desktop",
    "com.android.chrome" to "google.chrome",
    "com.instagram.android" to "meta.instagram",
    "com.zhiliaoapp.musically" to "bytedance.tiktok",
    "com.ss.android.ugc.aweme" to "bytedance.tiktok",
    "com.valvesoftware.android.steam.community" to "valve.steam",
    "com.meret.praytime" to "octa.praytime",
    "dev.octa.praytime" to "octa.praytime",
)

internal val CANONICAL_APP_ID_TO_PACKAGES: Map<String, List<String>> =
    CANONICAL_ANDROID_PACKAGE_MAP.entries
        .groupBy({ it.value }, { it.key })

fun normalizeAndroidPackageToAppId(packageName: String): String {
    val normalized = packageName.trim().lowercase()
    return CANONICAL_ANDROID_PACKAGE_MAP[normalized] ?: normalized
}

private val EXACT_APP_ID_CATEGORIES: Map<String, String> = mapOf(
    "google.youtube" to "ent",
    "telegram.desktop" to "comm",
    "tencent.wechat" to "comm",
    "md.obsidian" to "study",
    "anki.desktop" to "study",
    "google.chrome" to "browse",
    "meta.instagram" to "social",
    "bytedance.tiktok" to "social",
    "valve.steam" to "games",
    "octa.praytime" to "faith",
    "sqrn.private" to "uncategorized",
)

private val DEV_KEYWORDS = listOf(
    "vscode", "visual studio", "android studio", "intellij", "pycharm", "webstorm",
    "clion", "goland", "datagrip", "jetbrains", "cursor", "windsurf", "zed", "neovim",
    "termux", "terminal", "powershell", "windowsterminal", "github", "gitlab", "docker",
    "postman", "insomnia", "sublime", "xcode", "juicessh", "termius", "acode", "spck",
    "com.openai.chatgpt", "com.anthropic.claude", "chatgpt", "claude", "copilot",
)

private val STUDY_KEYWORDS = listOf(
    "anki", "obsidian", "pleco", "duolingo", "quizlet", "coursera", "udemy", "khanacademy",
    "edx", "notion", "logseq", "zotero", "wolfram", "desmos", "geogebra", "remnote",
    "goodnotes", "onenote", "skritter", "hellochinese", "youdao", "baicizhan", "mdbg",
    "classroom", "moodle", "chaoxing", "xuexitong", "xuetangx", "rainclassroom", "study",
    "dictionary", "flashcard", "leetcode",
)

private val WORK_KEYWORDS = listOf(
    "slack", "teams", "zoom", "meet", "webex", "outlook", "gmail", "calendar", "todoist",
    "ticktick", "trello", "jira", "linear", "asana", "excel", "powerpoint", "winword",
    "docs.editors", "sheets", "slides", "drive", "dropbox", "wps", "office", "dingtalk",
    "feishu", "lark", "wework", "wecom", "acrobat", "monday", "clickup", "evernote",
    "thunderbird", "protonmail", "fastmail",
)

private val COMM_KEYWORDS = listOf(
    "telegram", "wechat", "whatsapp", "signal", "messenger", "discord", "viber", "jp.naver.line",
    "kakao", "skype", "tencent.mobileqq", "tencent.tim", "dialer", "telecom", "messaging",
    "contacts", "imo.android", "challegram", "nekogram", "plusmessenger",
)

private val SOCIAL_KEYWORDS = listOf(
    "instagram", "tiktok", "musically", "aweme", "douyin", "twitter", "com.x.android",
    "reddit", "facebook", "snapchat", "threads", "bsky", "bluesky", "mastodon", "xingin.xhs",
    "xiaohongshu", "rednote", "weibo", "vkontakte", "linkedin", "pinterest", "tumblr",
    "tinder", "bumble", "okcupid",
)

private val ENT_KEYWORDS = listOf(
    "youtube", "netflix", "twitch", "bilibili", "danmaku.bili", "spotify", "apple.android.music",
    "soundcloud", "vlc", "mpv", "mxtech", "plex", "jellyfin", "disney", "hulu", "primevideo",
    "hbo", "iqiyi", "youku", "qqlive", "crunchyroll", "kinopoisk", "rutube", "podcast",
    "music", "bandcamp", "tidal", "deezer", "yandex.music", "netease.cloudmusic", "qqmusic",
)

private val GAMES_KEYWORDS = listOf(
    "steam", "epicgames", "riotgames", "valorant", "leagueoflegends", "dota", "minecraft",
    "roblox", "mihoyo", "hoyoverse", "genshin", "honkai", "pubg", "mobile.legends",
    "supercell", "clash", "brawlstars", "chess", "lichess", "retroarch", "ppsspp",
    "dolphinemu", "play.games", "xbox", "playstation", "blizzard", "ubisoft", "ea.gp",
    "activision", "garena", "gameloft", "unity3d", "com.game", "games.",
)

private val READ_KEYWORDS = listOf(
    "kindle", "koreader", "moonreader", "readera", "pocket", "instapaper", "medium",
    "substack", "feedly", "inoreader", "books", "fbreader", "wattpad", "webtoon",
    "tachiyomi", "mihon", "kotatsu", "manga", "economist", "nytimes", "bbc.news",
    "wikipedia", "goodreads", "audible", "libby", "litres", "habr", "weread",
)

private val BROWSE_KEYWORDS = listOf(
    "chrome", "firefox", "emmx", "edge", "brave", "safari", "opera", "vivaldi", "duckduckgo",
    "sbrowser", "yandex.browser", "browser", "mark.via", "kiwibrowser", "torproject",
    "quark", "ucmobile", "arc.browser",
)

private val FAITH_KEYWORDS = listOf(
    "praytime", "quran", "qibla", "muslim", "athan", "adhan", "azan", "hisn", "dhikr",
    "tasbih", "islam", "sunnah", "hadith", "namaz", "masjid", "tarteel", "ayat",
)

private val CREATE_KEYWORDS = listOf(
    "photoshop", "lightroom", "premiere", "aftereffects", "davinci", "blender", "figma",
    "illustrator", "canva", "capcut", "lemon.lvoverseas", "inshot", "procreate", "krita",
    "gimp", "inkscape", "audacity", "flstudio", "ableton", "snapseed", "vsco", "camera",
    "gallery", "photos", "sketchbook", "ibispaint", "kinemaster", "vn.vlognow",
)

private val UTIL_KEYWORDS = listOf(
    "settings", "files", "documentsui", "calculator", "deskclock", "clock", "maps",
    "autonavi", "amap", "baidumap", "uber", "didi", "wallet", "bank", "alipay", "eg.android.alipay",
    "health", "healthync", "weather", "keep", "notes", "recorder", "translate", "vpn",
    "v2ray", "wireguard", "tailscale", "bitwarden", "onepassword", "keepass", "authenticator",
    "vending", "fdroid", "aurora", "miui.securitycenter", "compass", "flashlight", "calendar",
)

fun suggestCategory(appId: String, appName: String): String {
    val normId = appId.trim().lowercase()
    EXACT_APP_ID_CATEGORIES[normId]?.let { return it }

    val haystack = "$normId ${appName.trim().lowercase()}"

    return when {
        FAITH_KEYWORDS.any { haystack.contains(it) } -> "faith"
        DEV_KEYWORDS.any { haystack.contains(it) } -> "dev"
        STUDY_KEYWORDS.any { haystack.contains(it) } -> "study"
        BROWSE_KEYWORDS.any { haystack.contains(it) } -> "browse"
        COMM_KEYWORDS.any { haystack.contains(it) } -> "comm"
        SOCIAL_KEYWORDS.any { haystack.contains(it) } -> "social"
        GAMES_KEYWORDS.any { haystack.contains(it) } -> "games"
        ENT_KEYWORDS.any { haystack.contains(it) } -> "ent"
        READ_KEYWORDS.any { haystack.contains(it) } -> "read"
        CREATE_KEYWORDS.any { haystack.contains(it) } -> "create"
        WORK_KEYWORDS.any { haystack.contains(it) } -> "work"
        UTIL_KEYWORDS.any { haystack.contains(it) } -> "util"
        else -> "uncategorized"
    }
}

private val NOISE_EXACT_PACKAGES: Set<String> = setOf(
    "android",
    "dev.sqrn.android",
    "dev.sqrn.android.debug",
    "com.android.systemui",
    "com.android.launcher",
    "com.android.launcher2",
    "com.android.launcher3",
    "com.google.android.apps.nexuslauncher",
    "com.sec.android.app.launcher",
    "com.miui.home",
    "com.mi.android.globallauncher",
    "com.huawei.android.launcher",
    "com.hihonor.android.launcher",
    "com.oppo.launcher",
    "com.oneplus.launcher",
    "com.realme.launcher",
    "com.bbk.launcher2",
    "com.teslacoilsw.launcher",
    "com.microsoft.launcher",
    "bitpit.launcher",
    "app.lawnchair",
    "com.android.permissioncontroller",
    "com.google.android.permissioncontroller",
    "com.android.packageinstaller",
    "com.google.android.packageinstaller",
    "com.android.intentresolver",
    "com.android.keyguard",
    "com.samsung.android.app.aodservice",
    "com.miui.aod",
    "com.android.shell",
    "com.google.android.gms",
    "com.google.android.gsf",
    "com.google.android.inputmethod.latin",
    "com.samsung.android.honeyboard",
    "com.touchtype.swiftkey",
    "com.baidu.input",
    "com.sohu.inputmethod.sogou",
)

private val NOISE_SUBSTRINGS: List<String> = listOf(
    ".launcher",
    "systemui",
    "permissioncontroller",
    "packageinstaller",
    "inputmethod",
    "keyguard",
    "setupwizard",
)

fun isSystemNoisePackage(packageName: String): Boolean {
    val pkg = packageName.trim().lowercase()
    if (pkg.isEmpty()) return true
    if (pkg in NOISE_EXACT_PACKAGES) return true
    if (pkg.startsWith("dev.sqrn.android")) return true
    if (pkg.endsWith("launcher")) return true
    return NOISE_SUBSTRINGS.any { pkg.contains(it) }
}
