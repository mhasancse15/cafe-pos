package com.devsstream.pos.domain

/** All money in the app is a Long number of poisha. 1 BDT = 100 poisha. */
const val POISHA_PER_BDT = 100L

private const val BASIS_POINTS = 10_000L // 100% = 10,000 bp, so 5% = 500 bp

/** [basisPoints] of this amount, rounded half-up to the nearest poisha. */
fun Long.percentHalfUp(basisPoints: Long): Long {
    require(this >= 0) { "Half-up rounding here is only defined for non-negative amounts" }
    return (this * basisPoints + BASIS_POINTS / 2) / BASIS_POINTS
}

/** Rounds poisha half-up to a whole number of BDT; the result is still in poisha. */
fun Long.roundHalfUpToBdt(): Long {
    require(this >= 0) { "Half-up rounding here is only defined for non-negative amounts" }
    return (this + POISHA_PER_BDT / 2) / POISHA_PER_BDT * POISHA_PER_BDT
}

/** "1,094.31" */
fun Long.formatBdt(): String {
    val abs = kotlin.math.abs(this)
    val whole = (abs / POISHA_PER_BDT).toString().reversed().chunked(3).joinToString(",").reversed()
    val fraction = (abs % POISHA_PER_BDT).toString().padStart(2, '0')
    return "${if (this < 0) "-" else ""}$whole.$fraction"
}

/** Parses cashier input such as "600" or "600.50" to poisha; null when it is not a valid amount. */
fun parseBdt(text: String): Long? {
    val match = Regex("""(\d{1,9})(?:\.(\d{1,2}))?""").matchEntire(text.trim()) ?: return null
    val (whole, fraction) = match.destructured
    return whole.toLong() * POISHA_PER_BDT + fraction.padEnd(2, '0').toLong()
}
