package runee.`fun`.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test
import runee.`fun`.keyboard.ime.KeyboardLayoutMetrics

/**
 * Regresi: lebar keyboard mengambang harus tetap 70% dari lebar potret layar,
 * di potret maupun landscape. Data sintetis (ukuran layar umum).
 */
class FloatingWidthTest {

    @Test
    fun fractionIsSeventyPercent() {
        assertEquals(0.70, KeyboardLayoutMetrics.FLOATING_WIDTH_FRACTION.toDouble(), 1e-6)
    }

    @Test
    fun portraitPhoneIsSeventyPercentOfWidth() {
        // 1080 x 2400 potret: 0.70 x 1080 = 756
        assertEquals(756.0, KeyboardLayoutMetrics.floatingWidthPx(1080, 2400).toDouble(), 0.01)
    }

    @Test
    fun landscapePhoneKeepsSameWidth() {
        // 2400 x 1080 landscape harus tetap 756, bukan 70% dari 2400
        assertEquals(756.0, KeyboardLayoutMetrics.floatingWidthPx(2400, 1080).toDouble(), 0.01)
    }

    @Test
    fun tabletPortraitAndLandscapeMatch() {
        // 1600 x 2560: 0.70 x 1600 = 1120
        assertEquals(1120.0, KeyboardLayoutMetrics.floatingWidthPx(1600, 2560).toDouble(), 0.01)
        assertEquals(1120.0, KeyboardLayoutMetrics.floatingWidthPx(2560, 1600).toDouble(), 0.01)
    }
}
