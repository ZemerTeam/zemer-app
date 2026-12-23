package com.jtech.zemer.yidscreen

import com.jtech.zemer.yidscreen.YidScreenAddress.normalize
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class YidScreenPairingTest {
    @Test
    fun `an address is https, with or without being typed so`() {
        assertEquals("https://home.example", normalize(" home.example/ "))
        assertEquals("https://home.example", normalize("https://home.example"))
        assertEquals("https://home.example", normalize("HTTPS://Home.Example/?a=1#b"))
        assertEquals("https://home.example:8443/screen", normalize("home.example:8443/screen/"))
    }

    @Test
    fun `anything that would send the key in the clear or elsewhere is refused`() {
        listOf("http://home.example", "http://localhost:8787", "https://user:pw@home.example", "ftp://home.example", "", "not an address")
            .forEach { assertNull(it, normalize(it)) }
    }

    @Test
    fun `requests go under the API path`() {
        assertEquals(
            "https://home.example/screen/zemer/v1/commands?wait=25",
            YidScreenAddress.endpoint("https://home.example/screen", "commands?wait=25").toString(),
        )
    }

    @Test
    fun `a typed code keeps its digits only`() {
        assertEquals("48210937", YidScreenAddress.code("4821 0937"))
        assertEquals("48210937", YidScreenAddress.code("4821-0937-55"))
        assertEquals("", YidScreenAddress.code("abc"))
    }

    @Test
    fun `a pairing link becomes a route, whatever it carries`() {
        assertEquals("settings/yidscreen?url=https%3A%2F%2Fhome.example&code=48210937", YidScreenAddress.route("https://home.example", "48210937"))
        assertEquals("settings/yidscreen?url=a%20b%26code%3D1&code=", YidScreenAddress.route("a b&code=1", null))
    }

    @Test
    fun `the pairing survives storage and never prints itself`() {
        val pairing = YidScreenPairing("https://home.example", "ys_zemer_abc", "Home")
        assertEquals(pairing, YidScreenPairing.decode(YidScreenPairing.encode(pairing)))
        assertNull(YidScreenPairing.decode("damaged"))
        assertFalse("home.example" in "$pairing" || "ys_zemer" in "$pairing")
    }

    @Test
    fun `a pairing answer needs a token that fits a header`() {
        fun parse(text: String) = YidScreenProtocol.pairing("https://home.example", YidScreenProtocol.json.parseToJsonElement(text) as JsonObject)
        assertEquals("Home", parse("""{"token":"ys_zemer_abc","phoneId":"k","home":"Home","version":1}""")?.home)
        assertEquals("", parse("""{"token":"ys_zemer_abc"}""")?.home)
        assertNull(parse("""{"home":"Home"}"""))
        assertNull(parse("""{"token":"a\r\nX-Evil: 1"}"""))
        assertNull(parse("""{"token":""}"""))
    }

    @Test
    fun `a refused pairing says why`() {
        fun failure(status: Int?, isHub: Boolean = false) = YidScreenLink.pairFailure(HubAnswer.Failed(status, isHub = isHub))
        assertEquals(YidScreenPairResult.WRONG_CODE, failure(403, isHub = true))
        assertEquals("a filter's block page", YidScreenPairResult.NOT_YID_SCREEN, failure(403))
        assertEquals(YidScreenPairResult.TOO_MANY_TRIES, failure(429, isHub = true))
        assertEquals(YidScreenPairResult.NOT_REACHED, failure(null))
        assertEquals(YidScreenPairResult.NOT_REACHED, failure(502))
        assertEquals("an older YidScreen", YidScreenPairResult.NOT_YID_SCREEN, failure(404, isHub = true))
    }
}
