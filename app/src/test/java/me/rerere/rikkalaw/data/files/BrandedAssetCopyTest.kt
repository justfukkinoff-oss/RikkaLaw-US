package me.rerere.rikkalaw.data.files

import me.rerere.rikkalaw.Brand
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * Coverage for the brand rewrite applied while seeding the bundled default skills. The
 * assets are shared by both shipping flavours, so the rewrite is what lets one tree seed
 * "RikkaLaw" on pure and "RikkaLaw" on rikkalaw.
 */
class BrandedAssetCopyTest {

    private fun subst(src: String, brand: String) =
        substituteProductBrand(src.toByteArray(Charsets.UTF_8), brand).toString(Charsets.UTF_8)

    @Test fun `substitutes every occurrence`() {
        assertEquals("a RikkaLaw b RikkaLaw c", subst("a RikkaLaw b RikkaLaw c", "RikkaLaw"))
    }

    @Test fun `substitutes adjacent occurrences without dropping one`() {
        assertEquals("RikkaLawRikkaLaw", subst("RikkaLawRikkaLaw", "RikkaLaw"))
    }

    @Test fun `leaves content without the name byte-identical`() {
        val src = "nothing to see here".toByteArray(Charsets.UTF_8)
        assertSame(src, substituteProductBrand(src, "RikkaLaw"))
        assertArrayEquals(src, substituteProductBrand(src, "RikkaLaw"))
    }

    @Test fun `is the identity for the pure brand`() {
        val src = "the RikkaLaw agent".toByteArray(Charsets.UTF_8)
        assertSame(src, substituteProductBrand(src, "RikkaLaw"))
    }

    @Test fun `default brand rewrites the shipped name for the running flavour`() {
        assertEquals("the ${Brand.NAME} agent", subst("the RikkaLaw agent", Brand.NAME))
    }

    @Test fun `does not touch the lowercase slug used in URLs`() {
        val src = "https://github.com/wuyhong715/rikkalaw-agent-pure".toByteArray(Charsets.UTF_8)
        assertSame(src, substituteProductBrand(src, "RikkaLaw"))
    }

    @Test fun `keeps surrounding multi-byte utf8 intact`() {
        assertEquals("Settings → RikkaLaw ← End", subst("Settings → RikkaLaw ← End", "RikkaLaw"))
    }

    @Test fun `handles the empty input`() {
        assertArrayEquals(ByteArray(0), substituteProductBrand(ByteArray(0), "RikkaLaw"))
    }

    @Test fun `rewrites a name that appears at both ends`() {
        assertEquals("RikkaLaw mid RikkaLaw", subst("RikkaLaw mid RikkaLaw", "RikkaLaw"))
    }
}
