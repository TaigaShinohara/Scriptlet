package app.scriptlet.ui

/** Pages the store listing points at too. Source: the gh-pages branch. */
internal object PublicLinks {
    const val PRIVACY_POLICY = "https://taigashinohara.github.io/Scriptlet/privacy.html"
    const val SUPPORT = "https://taigashinohara.github.io/Scriptlet/support.html"
}

internal data class DataSource(val name: String, val usedFor: String, val url: String)

/** Every outside service the bundled samples talk to. A test keeps it complete. */
internal val bundledDataSources = listOf(
    DataSource("Open-Meteo（CC BY 4.0）", "天気・UV・日の出・不快指数", "https://open-meteo.com/"),
    DataSource("P2P地震情報", "地震", "https://www.p2pquake.net/"),
    DataSource("Frankfurter（欧州中央銀行の参照レート）", "為替", "https://frankfurter.dev/"),
    DataSource("CoinGecko API", "ビットコイン・金の目安", "https://www.coingecko.com/en/api/"),
    DataSource("Where the ISS at?", "国際宇宙ステーションの位置", "https://wheretheiss.at/"),
    DataSource("ウィキペディア日本語版（CC BY-SA 4.0）", "今日は何の日", "https://ja.wikipedia.org/"),
)
