package com.hexeditor.data

/**
 * Byte-to-character mapping used by the ASCII column of the hex grid.
 * Each encoding returns a visible glyph per byte; bytes with no glyph
 * (control codes, non-mapped high bytes) fall back to '·'.
 */
object ByteCharMap {

    fun charOf(b: Byte, enc: AsciiEncoding): Char {
        val v = b.toInt() and 0xFF
        return when (enc) {
            AsciiEncoding.PRINTABLE -> if (v in 0x20..0x7E) v.toChar() else '·'
            AsciiEncoding.LATIN1 -> when {
                v in 0x20..0x7E -> v.toChar()
                v in 0xA0..0xFF -> v.toChar()
                else -> '·'
            }
            AsciiEncoding.CP437 -> cp437[v]
        }
    }

    /**
     * IBM Code Page 437 (original IBM PC). Position 0..0x1F are the
     * iconic glyphs (☺ ☻ ♥ …); position 0x20..0x7E match ASCII;
     * 0x7F..0xFF are box-drawing, Greek, math and accented letters.
     */
    private val cp437: CharArray = charArrayOf(
        '·','☺','☻','♥','♦','♣','♠','•','◘','○','◙','♂','♀','♪','♫','☼',
        '►','◄','↕','‼','¶','§','▬','↨','↑','↓','→','←','∟','↔','▲','▼',
        ' ','!','"','#','$','%','&','\'','(',')','*','+',',','-','.','/',
        '0','1','2','3','4','5','6','7','8','9',':',';','<','=','>','?',
        '@','A','B','C','D','E','F','G','H','I','J','K','L','M','N','O',
        'P','Q','R','S','T','U','V','W','X','Y','Z','[','\\',']','^','_',
        '`','a','b','c','d','e','f','g','h','i','j','k','l','m','n','o',
        'p','q','r','s','t','u','v','w','x','y','z','{','|','}','~','⌂',
        'Ç','ü','é','â','ä','à','å','ç','ê','ë','è','ï','î','ì','Ä','Å',
        'É','æ','Æ','ô','ö','ò','û','ù','ÿ','Ö','Ü','¢','£','¥','₧','ƒ',
        'á','í','ó','ú','ñ','Ñ','ª','º','¿','⌐','¬','½','¼','¡','«','»',
        '░','▒','▓','│','┤','╡','╢','╖','╕','╣','║','╗','╝','╜','╛','┐',
        '└','┴','┬','├','─','┼','╞','╟','╚','╔','╩','╦','╠','═','╬','╧',
        '╨','╤','╥','╙','╘','╒','╓','╫','╪','┘','┌','█','▄','▌','▐','▀',
        'α','ß','Γ','π','Σ','σ','µ','τ','Φ','Θ','Ω','δ','∞','φ','ε','∩',
        '≡','±','≥','≤','⌠','⌡','÷','≈','°','∙','·','√','ⁿ','²','■','·',
    )
}
