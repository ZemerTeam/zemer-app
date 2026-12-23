package com.jtech.zemer.yidscreen

import com.jtech.zemer.yidscreen.YidScreenProtocol.json
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URLEncoder

/** The one YidScreen home this phone is paired with. [token] and [address] never leave the encrypted file. */
@Serializable
internal data class YidScreenPairing(val address: String, val token: String, val home: String) {
    // Never let a log line or a crash report print the credential or the house address.
    override fun toString() = "YidScreenPairing"

    companion object {
        fun decode(text: String): YidScreenPairing? = runCatching { json.decodeFromString<YidScreenPairing>(text) }.getOrNull()

        fun encode(pairing: YidScreenPairing): String = json.encodeToString(serializer(), pairing)
    }
}

/** What the user types, or a `zemer://pair` link carries, to pair with a YidScreen home. */
internal object YidScreenAddress {
    const val CODE_LENGTH = 8

    /** The home's address without a trailing slash, or null when it is not an https address. */
    fun normalize(text: String): String? {
        val typed = text.trim()
        val url = (if ("://" in typed) typed else "https://$typed").toHttpUrlOrNull() ?: return null
        if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        return url.newBuilder().query(null).fragment(null).build().toString().trimEnd('/')
    }

    /** The digits of a typed code ("4821 0937"), at most [CODE_LENGTH]. */
    fun code(text: String): String = text.filter { it in '0'..'9' }.take(CODE_LENGTH)

    /** [address] + `/zemer/v1/` + [path]; the address was checked by [normalize]. */
    fun endpoint(address: String, path: String): HttpUrl =
        requireNotNull("$address/zemer/v1/$path".toHttpUrlOrNull()) { "bad address" }

    /** The settings screen with a pairing link's address and code filled in; the user still presses Connect. */
    fun route(url: String?, code: String?): String =
        "$YID_SCREEN_ROUTE?url=${encode(url)}&code=${encode(code)}"

    private fun encode(value: String?) = URLEncoder.encode(value.orEmpty(), "UTF-8").replace("+", "%20")
}

const val YID_SCREEN_ROUTE = "settings/yidscreen"

/** The destination itself; [YidScreenAddress.route] fills it in. */
const val YID_SCREEN_ROUTE_PATTERN = "$YID_SCREEN_ROUTE?url={url}&code={code}"
