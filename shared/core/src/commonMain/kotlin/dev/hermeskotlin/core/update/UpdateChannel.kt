package dev.hermeskotlin.core.update

/**
 * Which releases the update check follows: [Stable] only full releases (GitHub's `releases/latest`), [PreRelease]
 * the newest of any, pre-releases included.
 */
enum class UpdateChannel { Stable, PreRelease }

/**
 * A SHA-256 as 64 lowercase hex digits, from the forms a release gives it in: GitHub's asset `digest`
 * (`sha256:<hex>`), or a `.sha256` file as `sha256sum` writes it (`<hex>  <name>`). Null for anything else.
 */
fun parseSha256(text: String?): String? {
    val raw = text?.trim().orEmpty()
    if (raw.isEmpty()) return null
    val first = raw.removePrefix("sha256:").trim().split(Regex("\\s+")).firstOrNull().orEmpty().removePrefix("*")
    return first.lowercase().takeIf { SHA256_HEX.matches(it) }
}

/** Whether [actualHex] (the downloaded file's digest) is the [expected] one; false when either is missing. */
fun sha256Matches(expected: String?, actualHex: String?): Boolean {
    val want = parseSha256(expected) ?: return false
    val got = parseSha256(actualHex) ?: return false
    return want == got
}

/** [bytes] as lowercase hex. */
fun hexOf(bytes: ByteArray): String = buildString(bytes.size * 2) {
    for (b in bytes) {
        val v = b.toInt() and 0xff
        append(HEX[v ushr 4]).append(HEX[v and 0x0f])
    }
}

private const val HEX = "0123456789abcdef"
private val SHA256_HEX = Regex("^[0-9a-f]{64}$")

/** What the network allows an update download to do now. */
enum class UpdateNetwork { Go, WaitForWifi }

/**
 * Whether an update may download now: always, unless [wifiOnly] is on and the network is metered (mobile data, a
 * hotspot) or Data Saver is on, when it waits for Wi-Fi.
 */
fun updateNetworkDecision(wifiOnly: Boolean, unmetered: Boolean, dataSaver: Boolean): UpdateNetwork =
    if (!wifiOnly || (unmetered && !dataSaver)) UpdateNetwork.Go else UpdateNetwork.WaitForWifi

/**
 * True when [candidate] is a later release than [current], pre-releases counted: numbers first, then a version
 * without a `-suffix` beats the same with one (`1.3.0` > `1.3.0-beta.2`), and two suffixes compare part by part,
 * numbers as numbers (`beta.10` > `beta.2`). A leading `v` and any `+build` are ignored.
 */
fun isNewerRelease(candidate: String, current: String): Boolean {
    val a = splitRelease(candidate) ?: return false
    val b = splitRelease(current) ?: return false
    for (i in 0 until maxOf(a.first.size, b.first.size)) {
        val x = a.first.getOrElse(i) { 0 }
        val y = b.first.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    val sa = a.second
    val sb = b.second
    return when {
        sa == null && sb == null -> false
        sa == null -> true
        sb == null -> false
        else -> compareSuffix(sa, sb) > 0
    }
}

private fun splitRelease(text: String): Pair<List<Int>, String?>? {
    val trimmed = text.trim().removePrefix("v").substringBefore('+')
    val numbers = trimmed.substringBefore('-').split('.').map { it.toIntOrNull() ?: return null }.takeIf { it.isNotEmpty() } ?: return null
    val suffix = trimmed.substringAfter('-', "").ifEmpty { null }
    return numbers to suffix
}

private fun compareSuffix(a: String, b: String): Int {
    val pa = a.split('.')
    val pb = b.split('.')
    for (i in 0 until maxOf(pa.size, pb.size)) {
        val x = pa.getOrNull(i) ?: return -1
        val y = pb.getOrNull(i) ?: return 1
        val nx = x.toIntOrNull()
        val ny = y.toIntOrNull()
        val c = when {
            nx != null && ny != null -> nx.compareTo(ny)
            nx != null -> -1
            ny != null -> 1
            else -> x.compareTo(y)
        }
        if (c != 0) return c
    }
    return 0
}
