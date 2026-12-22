package app.picasso.tracer.monetization

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProOwnershipTest {
    private val pro = "picasso_pro"

    @Test
    fun `a paid purchase owns Pro`() {
        assertEquals(true, ownsPro(listOf(OwnedPurchase(listOf(pro), paid = true)), pro))
    }

    @Test
    fun `a refunded purchase disappears from Play and locks Pro`() {
        assertEquals(false, ownsPro(emptyList(), pro))
    }

    @Test
    fun `a pending purchase or another product does not count`() {
        assertEquals(false, ownsPro(listOf(OwnedPurchase(listOf(pro), paid = false)), pro))
        assertEquals(false, ownsPro(listOf(OwnedPurchase(listOf("other"), paid = true)), pro))
    }

    @Test
    fun `an unreachable Play decides nothing`() {
        assertNull(ownsPro(null, pro))
    }
}
