package dev.hermeskotlin.designsystem.components

private val openUiDirective = Regex("""(?m)^ {0,3}::openui\{id="([a-z0-9][a-z0-9-]{0,63})"\}[ \t]*\r?$""")

/** Expose standalone plugin directives to the reply fence dispatch, leaving examples and code untouched. */
internal fun openUiDirectiveFences(markdown: String): String {
    if ("::openui" !in markdown) return markdown
    var count = 0
    return mapProseBlocks(markdown) { block ->
        if ("::openui" !in block) return@mapProseBlocks block
        val protected = protectedRanges(block, protectUrls = false)
        openUiDirective.replace(block) { match ->
            if (count >= 3 || protected.any { it.first <= match.range.last && it.last >= match.range.first }) match.value
            else {
                count++
                "\n```luna-openui-ref\n${match.groupValues[1]}\n```\n"
            }
        }
    }
}
