use crate::types::{Category, UtcMs};

pub const CAT_DEV: &str = "dev";
pub const CAT_STUDY: &str = "study";
pub const CAT_WORK: &str = "work";
pub const CAT_COMM: &str = "comm";
pub const CAT_SOCIAL: &str = "social";
pub const CAT_ENT: &str = "ent";
pub const CAT_GAMES: &str = "games";
pub const CAT_READ: &str = "read";
pub const CAT_BROWSE: &str = "browse";
pub const CAT_FAITH: &str = "faith";
pub const CAT_CREATE: &str = "create";
pub const CAT_UTIL: &str = "util";
pub const CAT_UNCATEGORIZED: &str = "uncategorized";

pub fn default_categories(seed_utc_ms: UtcMs) -> Vec<Category> {
    let specs: &[(&str, &str, &str, &str, &str, i32)] = &[
        (CAT_DEV, "Development", "cat_dev", "#5E8BFF", "#3B6EF5", 1),
        (CAT_STUDY, "Study", "cat_study", "#34D399", "#10A372", 2),
        (CAT_WORK, "Work", "cat_work", "#22D3EE", "#0891B2", 3),
        (CAT_COMM, "Communication", "cat_comm", "#F5B041", "#D98218", 4),
        (CAT_SOCIAL, "Social", "cat_social", "#F46A85", "#E13B60", 5),
        (CAT_ENT, "Entertainment", "cat_ent", "#A78BFA", "#7C58EB", 6),
        (CAT_GAMES, "Games", "cat_games", "#FB7D5B", "#EA5838", 7),
        (CAT_READ, "Reading", "cat_read", "#D9BE8A", "#9F7F40", 8),
        (CAT_BROWSE, "Browsing", "cat_browse", "#56B4E9", "#1D8CC8", 9),
        (CAT_FAITH, "Faith", "cat_faith", "#E9C85B", "#B58D14", 10),
        (CAT_CREATE, "Creativity", "cat_create", "#E273D9", "#C03CB5", 11),
        (CAT_UTIL, "Utilities", "cat_util", "#7E869A", "#606778", 12),
        (
            CAT_UNCATEGORIZED,
            "Uncategorized",
            "cat_none",
            "#4B5060",
            "#949BAD",
            999,
        ),
    ];

    specs
        .iter()
        .map(|&(id, name, icon_key, dark, light, order)| Category {
            category_id: id.to_string(),
            name: name.to_string(),
            icon_key: icon_key.to_string(),
            color_dark: dark.to_string(),
            color_light: light.to_string(),
            sort_order: order,
            is_system: true,
            version: 1,
            deleted: false,
            updated_utc_ms: seed_utc_ms,
        })
        .collect()
}

pub fn normalize_app_id(raw_exe_or_pkg: &str) -> String {
    let trimmed = raw_exe_or_pkg.trim();
    if trimmed.is_empty() {
        return "unknown".to_string();
    }

    let basename = trimmed
        .rsplit(|c| c == '\\' || c == '/')
        .next()
        .unwrap_or(trimmed);

    let lower = basename.to_ascii_lowercase();
    let stripped = lower
        .strip_suffix(".exe")
        .or_else(|| lower.strip_suffix(".app"))
        .or_else(|| lower.strip_suffix(".lnk"))
        .unwrap_or(&lower);

    if let Some(canonical) = canonical_alias(stripped) {
        return canonical.to_string();
    }

    let mut out = String::with_capacity(stripped.len());
    let mut prev_dot = false;
    for ch in stripped.chars() {
        if ch.is_ascii_alphanumeric() || ch == '-' || ch == '_' {
            out.push(ch);
            prev_dot = false;
        } else if ch == '.' || ch.is_whitespace() {
            if !out.is_empty() && !prev_dot {
                out.push('.');
                prev_dot = true;
            }
        }
    }
    let out = out.trim_end_matches('.').to_string();
    if out.is_empty() {
        "unknown".to_string()
    } else {
        out
    }
}

fn canonical_alias(key: &str) -> Option<&'static str> {
    match key {
        // Development
        "idea64" | "idea" | "com.jetbrains.intellij" | "jetbrains.intellij" => {
            Some("jetbrains.intellij")
        }
        "pycharm64" | "pycharm" | "com.jetbrains.pycharm" | "jetbrains.pycharm" => {
            Some("jetbrains.pycharm")
        }
        "webstorm64" | "webstorm" | "com.jetbrains.webstorm" | "jetbrains.webstorm" => {
            Some("jetbrains.webstorm")
        }
        "clion64" | "clion" | "com.jetbrains.clion" | "jetbrains.clion" => Some("jetbrains.clion"),
        "rustrover64" | "rustrover" | "com.jetbrains.rustrover" | "jetbrains.rustrover" => {
            Some("jetbrains.rustrover")
        }
        "goland64" | "goland" | "com.jetbrains.goland" | "jetbrains.goland" => {
            Some("jetbrains.goland")
        }
        "rider64" | "rider" | "com.jetbrains.rider" | "jetbrains.rider" => Some("jetbrains.rider"),
        "datagrip64" | "datagrip" | "com.jetbrains.datagrip" | "jetbrains.datagrip" => {
            Some("jetbrains.datagrip")
        }
        "studio64" | "androidstudio" | "com.google.android.studio" | "google.androidstudio" => {
            Some("google.androidstudio")
        }
        "code" | "code - insiders" | "com.microsoft.vscode" | "microsoft.vscode" => {
            Some("microsoft.vscode")
        }
        "cursor" | "com.todesktop.230313mzl4w4u92" => Some("cursor.ide"),
        "windsurf" => Some("codeium.windsurf"),
        "zed" | "dev.zed.zed" => Some("dev.zed"),
        "devenv" => Some("microsoft.visualstudio"),
        "windowsterminal" | "wt" => Some("microsoft.terminal"),
        "powershell" | "pwsh" => Some("microsoft.powershell"),
        "cmd" => Some("microsoft.cmd"),
        "alacritty" | "org.alacritty" => Some("org.alacritty"),
        "wezterm-gui" | "wezterm" => Some("org.wezterm"),
        "iterm2" | "com.googlecode.iterm2" => Some("com.iterm2"),
        "com.apple.terminal" => Some("apple.terminal"),
        "docker desktop" | "docker" => Some("docker.desktop"),
        "postman" => Some("postman.app"),
        "dbeaver" => Some("io.dbeaver"),
        "githubdesktop" => Some("github.desktop"),
        "antigravity" => Some("google.antigravity"),
        "sublime_text" | "subl" => Some("sublimetext.app"),

        // Study
        "obsidian" | "md.obsidian" => Some("md.obsidian"),
        "anki" | "com.ichi2.anki" | "net.ankiweb.dtop" => Some("net.ankiweb.anki"),
        "logseq" | "com.electron.logseq" => Some("com.logseq"),
        "zotero" | "org.zotero.zotero" => Some("org.zotero"),
        "pleco" | "com.pleco.chinesesystem" => Some("com.pleco"),
        "duolingo" | "com.duolingo" => Some("com.duolingo"),
        "quizlet" | "com.quizlet.quizletandroid" => Some("com.quizlet"),
        "remnote" => Some("io.remnote"),
        "goodnotes" | "com.goodnotesapp.x" => Some("com.goodnotes"),

        // Work
        "notion" | "notion.id" | "com.notion.id" => Some("so.notion"),
        "todoist" | "com.todoist" => Some("com.todoist"),
        "ticktick" | "com.ticktick.task" => Some("com.ticktick"),
        "winword" | "com.microsoft.word" => Some("microsoft.word"),
        "excel" | "com.microsoft.excel" => Some("microsoft.excel"),
        "powerpnt" | "com.microsoft.powerpoint" => Some("microsoft.powerpoint"),
        "onenote" | "com.microsoft.onenote" => Some("microsoft.onenote"),
        "outlook" | "olk" | "com.microsoft.outlook" => Some("microsoft.outlook"),
        "wps" | "wpsoffice" | "cn.wps.moffice_eng" => Some("kingsoft.wps"),
        "feishu" | "lark" | "com.ss.android.lark" => Some("bytedance.lark"),
        "dingtalk" | "com.alibaba.android.rimet" => Some("alibaba.dingtalk"),
        "linear" => Some("app.linear"),

        // Communication
        "telegram" | "org.telegram.messenger" | "org.telegram.desktop" | "org.telegram" => {
            Some("org.telegram")
        }
        "wechat" | "weixin" | "com.tencent.mm" | "com.tencent.xinwechat" | "com.tencent.wechat" => {
            Some("com.tencent.wechat")
        }
        "discord" | "com.discord" | "com.hnc.discord" => Some("com.discord"),
        "whatsapp" | "com.whatsapp" => Some("com.whatsapp"),
        "slack" | "com.tinyspeck.slackmacgap" | "com.slack" => Some("com.slack"),
        "zoom" | "us.zoom.xos" | "us.zoom.videomeetings" => Some("us.zoom"),
        "ms-teams" | "teams" | "com.microsoft.teams" => Some("microsoft.teams"),
        "qq" | "com.tencent.mobileqq" => Some("com.tencent.qq"),
        "signal" | "org.thoughtcrime.securesms" => Some("org.signal"),
        "thunderbird" => Some("mozilla.thunderbird"),

        // Social
        "instagram" | "com.instagram.android" => Some("com.instagram"),
        "twitter" | "com.twitter.android" => Some("com.x"),
        "reddit" | "com.reddit.frontpage" => Some("com.reddit"),
        "tiktok" | "com.zhiliaoapp.musically" | "com.ss.android.ugc.aweme" | "douyin" => {
            Some("bytedance.tiktok")
        }
        "xiaohongshu" | "com.xingin.xhs" => Some("com.xiaohongshu"),
        "facebook" | "com.facebook.katana" => Some("com.facebook"),
        "linkedin" | "com.linkedin.android" => Some("com.linkedin"),
        "threads" | "com.instagram.barcelona" => Some("com.threads"),
        "weibo" | "com.sina.weibo" => Some("com.weibo"),
        "vk" | "com.vkontakte.android" => Some("com.vk"),
        "pinterest" | "com.pinterest" => Some("com.pinterest"),

        // Entertainment
        "youtube" | "com.google.android.youtube" | "google.youtube" => Some("google.youtube"),
        "bilibili" | "tv.danmaku.bili" | "bilibili.app" => Some("bilibili.app"),
        "spotify" | "com.spotify.music" | "com.spotify.client" | "com.spotify" => {
            Some("com.spotify")
        }
        "netflix" | "com.netflix.mediaclient" => Some("com.netflix"),
        "twitch" | "tv.twitch.android.app" => Some("tv.twitch"),
        "vlc" | "org.videolan.vlc" => Some("org.videolan.vlc"),
        "mpv" | "io.mpv" => Some("io.mpv"),
        "potplayermini64" | "potplayermini" | "potplayer" => Some("daum.potplayer"),
        "cloudmusic" | "com.netease.cloudmusic" => Some("netease.cloudmusic"),
        "qqmusic" | "com.tencent.qqmusic" => Some("tencent.qqmusic"),
        "youtubemusic" | "com.google.android.apps.youtube.music" => Some("google.youtubemusic"),
        "applemusic" | "com.apple.music" => Some("apple.music"),

        // Games
        "steam" | "steamwebhelper" | "com.valvesoftware.android.steam.community"
        | "valve.steam" => Some("valve.steam"),
        "epicgameslauncher" => Some("epicgames.launcher"),
        "riotclientservices" | "riotclientux" => Some("riot.client"),
        "leagueclient" | "leagueclientux" => Some("riot.leagueoflegends"),
        "valorant" | "valorant-win64-shipping" => Some("riot.valorant"),
        "cs2" | "csgo" => Some("valve.cs2"),
        "dota2" => Some("valve.dota2"),
        "minecraft" | "javaw" | "com.mojang.minecraftpe" => Some("mojang.minecraft"),
        "genshinimpact" | "yuanshen" | "com.mihoyo.genshinimpact" => Some("hoyoverse.genshin"),
        "starrail" | "com.hoyoverse.hkrpgoversea" => Some("hoyoverse.starrail"),
        "battle.net" | "battlenet" => Some("blizzard.battlenet"),
        "robloxplayerbeta" | "com.roblox.client" => Some("roblox.player"),
        "playnite.desktopapp" | "playnite" => Some("playnite.app"),

        // Reading
        "kindle" | "com.amazon.kindle" => Some("amazon.kindle"),
        "calibre" | "ebook-viewer" => Some("calibre.ebook"),
        "sumatrapdf" => Some("sumatrapdf.reader"),
        "acrobat" | "acrord32" | "com.adobe.reader" => Some("adobe.acrobat"),
        "foxitpdfreader" | "foxitreader" => Some("foxit.reader"),
        "com.flyersoft.moonreader" | "com.flyersoft.moonreaderp" => Some("moonreader.app"),
        "com.tencent.weread" | "weread" => Some("tencent.weread"),
        "com.apple.ibooks" => Some("apple.books"),

        // Browsing
        "chrome" | "com.android.chrome" | "com.google.chrome" | "google.chrome" => {
            Some("google.chrome")
        }
        "msedge" | "com.microsoft.emmx" | "com.microsoft.edgemac" | "microsoft.edge" => {
            Some("microsoft.edge")
        }
        "firefox" | "org.mozilla.firefox" | "mozilla.firefox" => Some("mozilla.firefox"),
        "brave" | "com.brave.browser" => Some("brave.browser"),
        "arc" | "company.thebrowser.browser" => Some("arc.browser"),
        "opera" | "com.opera.browser" => Some("opera.browser"),
        "vivaldi" | "com.vivaldi.browser" => Some("vivaldi.browser"),
        "safari" | "com.apple.safari" => Some("apple.safari"),
        "zen" | "app.zen-browser.zen" => Some("zen.browser"),
        "yandex" | "com.yandex.browser" => Some("yandex.browser"),

        // Faith
        "praytime" | "com.octa.praytime" | "octa.praytime" => Some("octa.praytime"),
        "com.quran.labs.androidquran" | "quran" => Some("quran.app"),
        "com.bitsmedia.android.muslimpro" | "muslimpro" => Some("muslimpro.app"),
        "com.pillars.app" | "pillars" => Some("pillars.app"),
        "com.tarteel.app" | "tarteel" => Some("tarteel.app"),

        // Creativity
        "figma" | "com.figma.desktop" | "com.figma.mirror" => Some("figma.app"),
        "capcut" | "jianyingpro" | "com.lemon.lvoverseas" | "com.lemon.lv"
        | "bytedance.capcut" => Some("bytedance.capcut"),
        "resolve" | "davinciresolve" => Some("blackmagic.resolve"),
        "adobe premiere pro" | "premiere" => Some("adobe.premiere"),
        "afterfx" => Some("adobe.aftereffects"),
        "photoshop" => Some("adobe.photoshop"),
        "illustrator" => Some("adobe.illustrator"),
        "lightroom" => Some("adobe.lightroom"),
        "blender" => Some("blender.app"),
        "obs64" | "obs32" | "obs" => Some("obsproject.studio"),
        "audacity" => Some("audacity.app"),
        "fl64" | "fl" => Some("imageline.flstudio"),
        "ableton live" => Some("ableton.live"),
        "canva" | "com.canva.editor" => Some("canva.app"),
        "gimp-2.10" | "gimp" => Some("gimp.app"),
        "inkscape" => Some("inkscape.app"),
        "krita" => Some("krita.app"),
        "aseprite" => Some("aseprite.app"),

        // Utilities
        "explorer" | "microsoft.explorer" => Some("microsoft.explorer"),
        "taskmgr" => Some("microsoft.taskmgr"),
        "systemsettings" => Some("microsoft.settings"),
        "clash-verge" | "clash verge" | "clash.verge" => Some("clash.verge"),
        "v2rayn" => Some("v2rayn.app"),
        "tailscale-ipn" | "tailscale" | "com.tailscale.ipn" => Some("tailscale.app"),
        "wireguard" => Some("wireguard.app"),
        "1password" | "com.1password.android" => Some("1password.app"),
        "bitwarden" | "com.x8bit.bitwarden" => Some("bitwarden.app"),
        "keepassxc" => Some("keepassxc.app"),
        "everything" => Some("voidtools.everything"),
        "powertoys" => Some("microsoft.powertoys"),
        "7zfm" => Some("7zip.app"),
        "winrar" => Some("winrar.app"),
        "notepad" | "notepad++" => Some("util.notepad"),
        "calculatorapp" | "calc" => Some("microsoft.calculator"),
        "snippingtool" | "screenclippinghost" => Some("microsoft.snippingtool"),
        "sharex" => Some("sharex.app"),
        "scrcpy" => Some("genymobile.scrcpy"),
        "phoneexperiencehost" | "yourphone" => Some("microsoft.phonelink"),
        "finder" | "com.apple.finder" => Some("apple.finder"),
        "sqrn" => Some("sqrn.app"),
        "sqrn.private" => Some("sqrn.private"),
        _ => None,
    }
}

pub fn suggest_category(app_id: &str, app_name: &str) -> &'static str {
    let norm = normalize_app_id(app_id);
    if let Some(cat) = exact_category_lookup(&norm) {
        return cat;
    }

    let id_lower = norm.as_str();
    let name_lower = app_name.to_ascii_lowercase();
    let haystack = format!("{id_lower} {name_lower}");

    let keyword_rules: &[(&[&str], &str)] = &[
        (
            &[
                "jetbrains",
                "intellij",
                "pycharm",
                "webstorm",
                "clion",
                "rustrover",
                "goland",
                "datagrip",
                "rider",
                "android studio",
                "vscode",
                "visual studio",
                "cursor",
                "windsurf",
                "zed",
                "sublime",
                "neovim",
                "nvim",
                "terminal",
                "powershell",
                "alacritty",
                "wezterm",
                "iterm",
                "warp",
                "docker",
                "postman",
                "insomnia",
                "dbeaver",
                "github",
                "gitkraken",
                "sourcetree",
                "xcode",
                "antigravity",
                "wsl",
            ],
            CAT_DEV,
        ),
        (
            &[
                "obsidian",
                "anki",
                "logseq",
                "remnote",
                "quizlet",
                "duolingo",
                "pleco",
                "zotero",
                "mendeley",
                "goodnotes",
                "marginnote",
                "coursera",
                "khan academy",
                "matlab",
                "wolfram",
                "geogebra",
                "overleaf",
            ],
            CAT_STUDY,
        ),
        (
            &[
                "notion",
                "todoist",
                "ticktick",
                "linear",
                "jira",
                "trello",
                "asana",
                "clickup",
                "miro",
                "microsoft word",
                "microsoft excel",
                "powerpoint",
                "onenote",
                "outlook",
                "wps",
                "libreoffice",
                "feishu",
                "lark",
                "dingtalk",
                "calendar",
            ],
            CAT_WORK,
        ),
        (
            &[
                "telegram",
                "wechat",
                "weixin",
                "whatsapp",
                "discord",
                "slack",
                "zoom",
                "teams",
                "signal",
                "viber",
                "skype",
                "thunderbird",
                "facetime",
                "messenger",
                "element",
            ],
            CAT_COMM,
        ),
        (
            &[
                "instagram",
                "twitter",
                "reddit",
                "tiktok",
                "douyin",
                "xiaohongshu",
                "rednote",
                "facebook",
                "threads",
                "linkedin",
                "weibo",
                "vkontakte",
                "snapchat",
                "pinterest",
            ],
            CAT_SOCIAL,
        ),
        (
            &[
                "youtube",
                "bilibili",
                "netflix",
                "twitch",
                "spotify",
                "apple music",
                "vlc",
                "mpv",
                "potplayer",
                "iina",
                "cloudmusic",
                "qqmusic",
                "disney+",
                "crunchyroll",
                "plex",
                "jellyfin",
                "soundcloud",
            ],
            CAT_ENT,
        ),
        (
            &[
                "steam",
                "epic games",
                "riot",
                "league of legends",
                "valorant",
                "counter-strike",
                "dota",
                "minecraft",
                "genshin",
                "star rail",
                "battle.net",
                "blizzard",
                "ubisoft",
                "gog galaxy",
                "playnite",
                "roblox",
                "xbox",
            ],
            CAT_GAMES,
        ),
        (
            &[
                "kindle",
                "calibre",
                "sumatrapdf",
                "acrobat",
                "foxit",
                "moon+ reader",
                "moonreader",
                "koreader",
                "readwise",
                "weread",
                "apple books",
            ],
            CAT_READ,
        ),
        (
            &[
                "chrome",
                "msedge",
                "microsoft edge",
                "firefox",
                "brave",
                "opera",
                "vivaldi",
                "safari",
                "zen browser",
                "chromium",
                "tor browser",
                "yandex browser",
                "arc browser",
            ],
            CAT_BROWSE,
        ),
        (
            &[
                "praytime",
                "quran",
                "muslim pro",
                "athan",
                "adhan",
                "pillars",
                "tarteel",
                "dhikr",
                "salah",
            ],
            CAT_FAITH,
        ),
        (
            &[
                "figma",
                "capcut",
                "jianying",
                "davinci",
                "premiere",
                "after effects",
                "photoshop",
                "illustrator",
                "lightroom",
                "blender",
                "audacity",
                "fl studio",
                "ableton",
                "obs studio",
                "canva",
                "gimp",
                "inkscape",
                "krita",
                "aseprite",
            ],
            CAT_CREATE,
        ),
        (
            &[
                "explorer",
                "finder",
                "task manager",
                "taskmgr",
                "settings",
                "control panel",
                "clash",
                "v2ray",
                "tailscale",
                "wireguard",
                "1password",
                "bitwarden",
                "keepass",
                "everything",
                "powertoys",
                "7-zip",
                "7zip",
                "winrar",
                "notepad",
                "calculator",
                "snipping",
                "sharex",
                "scrcpy",
                "phone link",
                "cloudflare warp",
            ],
            CAT_UTIL,
        ),
    ];

    for &(keywords, category) in keyword_rules {
        if keywords.iter().any(|kw| haystack.contains(kw)) {
            return category;
        }
    }

    CAT_UNCATEGORIZED
}

fn exact_category_lookup(canonical_id: &str) -> Option<&'static str> {
    match canonical_id {
        // Development (23)
        "jetbrains.intellij"
        | "jetbrains.pycharm"
        | "jetbrains.webstorm"
        | "jetbrains.clion"
        | "jetbrains.rustrover"
        | "jetbrains.goland"
        | "jetbrains.rider"
        | "jetbrains.datagrip"
        | "google.androidstudio"
        | "microsoft.vscode"
        | "cursor.ide"
        | "codeium.windsurf"
        | "dev.zed"
        | "microsoft.visualstudio"
        | "microsoft.terminal"
        | "microsoft.powershell"
        | "microsoft.cmd"
        | "org.alacritty"
        | "org.wezterm"
        | "com.iterm2"
        | "apple.terminal"
        | "docker.desktop"
        | "postman.app"
        | "io.dbeaver"
        | "github.desktop"
        | "google.antigravity"
        | "sublimetext.app" => Some(CAT_DEV),

        // Study (9)
        "md.obsidian"
        | "net.ankiweb.anki"
        | "com.logseq"
        | "org.zotero"
        | "com.pleco"
        | "com.duolingo"
        | "com.quizlet"
        | "io.remnote"
        | "com.goodnotes" => Some(CAT_STUDY),

        // Work (12)
        "so.notion"
        | "com.todoist"
        | "com.ticktick"
        | "microsoft.word"
        | "microsoft.excel"
        | "microsoft.powerpoint"
        | "microsoft.onenote"
        | "microsoft.outlook"
        | "kingsoft.wps"
        | "bytedance.lark"
        | "alibaba.dingtalk"
        | "app.linear" => Some(CAT_WORK),

        // Communication (10)
        "org.telegram"
        | "com.tencent.wechat"
        | "com.discord"
        | "com.whatsapp"
        | "com.slack"
        | "us.zoom"
        | "microsoft.teams"
        | "com.tencent.qq"
        | "org.signal"
        | "mozilla.thunderbird" => Some(CAT_COMM),

        // Social (11)
        "com.instagram"
        | "com.x"
        | "com.reddit"
        | "bytedance.tiktok"
        | "com.xiaohongshu"
        | "com.facebook"
        | "com.linkedin"
        | "com.threads"
        | "com.weibo"
        | "com.vk"
        | "com.pinterest" => Some(CAT_SOCIAL),

        // Entertainment (12)
        "google.youtube"
        | "bilibili.app"
        | "com.spotify"
        | "com.netflix"
        | "tv.twitch"
        | "org.videolan.vlc"
        | "io.mpv"
        | "daum.potplayer"
        | "netease.cloudmusic"
        | "tencent.qqmusic"
        | "google.youtubemusic"
        | "apple.music" => Some(CAT_ENT),

        // Games (13)
        "valve.steam"
        | "epicgames.launcher"
        | "riot.client"
        | "riot.leagueoflegends"
        | "riot.valorant"
        | "valve.cs2"
        | "valve.dota2"
        | "mojang.minecraft"
        | "hoyoverse.genshin"
        | "hoyoverse.starrail"
        | "blizzard.battlenet"
        | "roblox.player"
        | "playnite.app" => Some(CAT_GAMES),

        // Reading (8)
        "amazon.kindle"
        | "calibre.ebook"
        | "sumatrapdf.reader"
        | "adobe.acrobat"
        | "foxit.reader"
        | "moonreader.app"
        | "tencent.weread"
        | "apple.books" => Some(CAT_READ),

        // Browsing (10)
        "google.chrome"
        | "microsoft.edge"
        | "mozilla.firefox"
        | "brave.browser"
        | "arc.browser"
        | "opera.browser"
        | "vivaldi.browser"
        | "apple.safari"
        | "zen.browser"
        | "yandex.browser" => Some(CAT_BROWSE),

        // Faith (5)
        "octa.praytime"
        | "quran.app"
        | "muslimpro.app"
        | "pillars.app"
        | "tarteel.app" => Some(CAT_FAITH),

        // Creativity (18)
        "figma.app"
        | "bytedance.capcut"
        | "blackmagic.resolve"
        | "adobe.premiere"
        | "adobe.aftereffects"
        | "adobe.photoshop"
        | "adobe.illustrator"
        | "adobe.lightroom"
        | "blender.app"
        | "obsproject.studio"
        | "audacity.app"
        | "imageline.flstudio"
        | "ableton.live"
        | "canva.app"
        | "gimp.app"
        | "inkscape.app"
        | "krita.app"
        | "aseprite.app" => Some(CAT_CREATE),

        // Utilities (21)
        "microsoft.explorer"
        | "microsoft.taskmgr"
        | "microsoft.settings"
        | "clash.verge"
        | "v2rayn.app"
        | "tailscale.app"
        | "wireguard.app"
        | "1password.app"
        | "bitwarden.app"
        | "keepassxc.app"
        | "voidtools.everything"
        | "microsoft.powertoys"
        | "7zip.app"
        | "winrar.app"
        | "util.notepad"
        | "microsoft.calculator"
        | "microsoft.snippingtool"
        | "sharex.app"
        | "genymobile.scrcpy"
        | "microsoft.phonelink"
        | "apple.finder"
        | "sqrn.app" => Some(CAT_UTIL),

        "sqrn.private" => Some(CAT_UNCATEGORIZED),
        _ => None,
    }
}

pub fn is_mirror_app(app_id: &str, app_name: &str) -> bool {
    let norm = normalize_app_id(app_id);
    if matches!(norm.as_str(), "genymobile.scrcpy" | "microsoft.phonelink") {
        return true;
    }
    let name_lower = app_name.to_ascii_lowercase();
    name_lower.contains("scrcpy")
        || name_lower.contains("phone link")
        || name_lower.contains("vysor")
}

pub fn is_browser_app(app_id: &str, app_name: &str) -> bool {
    suggest_category(app_id, app_name) == CAT_BROWSE
}
