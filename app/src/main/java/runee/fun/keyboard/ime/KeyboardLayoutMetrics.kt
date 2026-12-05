package runee.`fun`.keyboard.ime

/**
 * Sumber tunggal geometri tinggi keyboard. Badan grid (QWERTY dan simbol) dan panel utilitas
 * (clipboard) sama-sama memakai angka di sini, supaya tinggi kartu tidak berubah saat panel dibuka.
 */
internal object KeyboardLayoutMetrics {
    /** Jumlah baris tombol di badan grid. */
    const val GRID_ROWS = 4

    /** Jarak antar baris tombol di badan grid. */
    const val GRID_ROW_GAP_DP = 6f

    /** Padding vertikal badan grid: 4dp atas + 4dp bawah. */
    const val GRID_VERTICAL_PADDING_DP = 8f

    /** Tinggi bar atas (saran dan utilitas) pada mode tetap. */
    const val TOP_BAR_HEIGHT_DP = 44f

    /** Tinggi badan grid tombol, tanpa bar atas. */
    fun gridBodyHeightDp(keyHeightDp: Float): Float =
        GRID_ROWS * keyHeightDp + (GRID_ROWS - 1) * GRID_ROW_GAP_DP + GRID_VERTICAL_PADDING_DP

    /** Tinggi total keyboard: bar atas ditambah badan grid. */
    fun totalHeightDp(keyHeightDp: Float): Float =
        TOP_BAR_HEIGHT_DP + gridBodyHeightDp(keyHeightDp)

    /** Lebar kartu mengambang sebagai bagian dari lebar potret layar. */
    const val FLOATING_WIDTH_FRACTION = 0.70f

    /**
     * Lebar kartu mengambang dalam px. Lebar potret = sisi pendek layar, jadi nilainya
     * sama di orientasi potret maupun landscape.
     */
    fun floatingWidthPx(displayWidthPx: Int, displayHeightPx: Int): Float =
        minOf(displayWidthPx, displayHeightPx) * FLOATING_WIDTH_FRACTION
}
