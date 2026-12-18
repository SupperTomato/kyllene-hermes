package dev.hermeskotlin.core.uicards4

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

/** The data-only portion of OpenUI Lang used by hermes-openui's published component library. */
object OpenUiLang {
    const val MAX_SOURCE = 200_000
    const val MAX_EXPRESSIONS = 8_000
    const val MAX_DEPTH = 24
    val documentId = Regex("[a-z0-9][a-z0-9-]{0,63}")

    sealed interface Value {
        data object Null : Value
        data class Str(val text: String) : Value
        data class Num(val number: Double) : Value
        data class Bool(val checked: Boolean) : Value
        data class ListOf(val values: List<Value>) : Value
        data class Record(val fields: Map<String, Value>) : Value {
            operator fun get(name: String): Value = fields[name] ?: Null
        }
        data class Block(val name: String, val args: List<Value>) : Value {
            operator fun get(index: Int): Value = args.getOrNull(index) ?: Null
            fun children(index: Int): List<Block> = this[index].items().map { it as Block }
            fun string(index: Int): String = this[index].text()
            fun number(index: Int): Double? = (this[index] as? Num)?.number
            fun flag(index: Int): Boolean = (this[index] as? Bool)?.checked == true
        }
    }

    fun parse(source: String): Value.Block? {
        if (source.length > MAX_SOURCE) return null
        return runCatching { Reader(source).program() }.getOrNull()
    }

    private sealed interface Expr {
        data class Literal(val value: Value) : Expr
        data class Ref(val name: String) : Expr
        data class Call(val name: String, val args: List<Expr>) : Expr
        data class ArrayOf(val values: List<Expr>) : Expr
        data class ObjectOf(val fields: Map<String, Expr>) : Expr
    }

    private class Reader(private val source: String) {
        private var at = 0
        private var parsed = 0
        private var resolved = 0
        private val statements = linkedMapOf<String, Expr>()
        private val visiting = mutableSetOf<String>()

        fun program(): Value.Block {
            while (true) {
                space(true)
                if (at == source.length) break
                val name = identifier()
                expect('=', false)
                require(statements.put(name, expression(0, false)) == null)
                space(false)
                require(at == source.length || peek() == '\n')
            }
            val root = resolve(Expr.Ref("root"), 0) as? Value.Block ?: error("root is not a block")
            require(root.name == "Stack")
            // Validate even detached definitions, and count expanded references before rendering.
            for (name in statements.keys - "root") resolve(Expr.Ref(name), 0)
            validateStructure(root, false)
            return root
        }

        private fun expression(depth: Int, newlines: Boolean = true): Expr {
            require(depth <= MAX_DEPTH && ++parsed <= MAX_EXPRESSIONS)
            space(newlines)
            return when (peek()) {
                '"', '\'' -> Expr.Literal(Value.Str(string()))
                '[' -> { at++; Expr.ArrayOf(sequence(']') { expression(depth + 1) }) }
                '{' -> {
                    at++
                    val fields = linkedMapOf<String, Expr>()
                    sequence('}') {
                        val key = if (peek() == '"' || peek() == '\'') string() else identifier()
                        expect(':')
                        require(fields.put(key, expression(depth + 1)) == null)
                    }
                    Expr.ObjectOf(fields)
                }
                '-', in '0'..'9' -> {
                    val match = NUMBER.matchAt(source, at) ?: error("invalid number")
                    at = match.range.last + 1
                    val number = match.value.toDouble()
                    require(number.isFinite() && kotlin.math.abs(number) <= 1e100)
                    Expr.Literal(Value.Num(number))
                }
                else -> {
                    val name = identifier()
                    space(newlines)
                    when {
                        peek() == '(' -> { at++; Expr.Call(name, sequence(')') { expression(depth + 1) }) }
                        name == "true" -> Expr.Literal(Value.Bool(true))
                        name == "false" -> Expr.Literal(Value.Bool(false))
                        name == "null" -> Expr.Literal(Value.Null)
                        else -> Expr.Ref(name)
                    }
                }
            }
        }

        private fun resolve(expr: Expr, depth: Int): Value {
            require(depth <= MAX_DEPTH && ++resolved <= MAX_EXPRESSIONS)
            return when (expr) {
                is Expr.Literal -> expr.value
                is Expr.Ref -> {
                    require(visiting.add(expr.name))
                    val result = resolve(statements.getValue(expr.name), depth + 1)
                    visiting.remove(expr.name)
                    result
                }
                is Expr.ArrayOf -> Value.ListOf(expr.values.map { resolve(it, depth + 1) })
                is Expr.ObjectOf -> Value.Record(expr.fields.mapValues { resolve(it.value, depth + 1) })
                is Expr.Call -> Value.Block(expr.name, expr.args.map { resolve(it, depth + 1) }).also(::validateArgs)
            }
        }

        private fun identifier(): String {
            val start = at
            require(peek().isLetterAscii() || peek() == '_')
            at++
            while (peek().isLetterAscii() || peek() in '0'..'9' || peek() == '_') at++
            require(at - start <= 96)
            return source.substring(start, at)
        }

        private fun string(): String {
            val start = at
            val quote = source[at++]
            val single = StringBuilder()
            while (at < source.length) {
                val char = source[at++]
                if (char == quote) {
                    val value = if (quote == '\'') single.toString() else (Json.parseToJsonElement(source.substring(start, at)) as JsonPrimitive).content
                    require(value.length <= UiFenceCards.MAX_TEXT)
                    return value
                }
                require(char >= ' ')
                if (char == '\\') {
                    require(at < source.length)
                    val escaped = source[at++]
                    if (quote == '\'') single.append(when (escaped) {
                        'n' -> '\n'
                        'r' -> '\r'
                        't' -> '\t'
                        '\\', '\'' -> escaped
                        else -> error("invalid escape")
                    })
                } else if (quote == '\'') single.append(char)
            }
            error("unclosed string")
        }

        private fun <T> sequence(end: Char, item: () -> T): List<T> = buildList {
            space(true)
            while (peek() != end) {
                require(size < 256)
                add(item())
                space(true)
                if (peek() == end) break
                expect(',')
                space(true)
            }
            at++
        }

        private fun expect(char: Char, newlines: Boolean = true) {
            space(newlines)
            require(peek() == char)
            at++
        }

        private fun space(newlines: Boolean) {
            while (at < source.length) when (peek()) {
                ' ', '\t', '\r' -> at++
                '\n' -> if (newlines) at++ else return
                '#', '/' -> {
                    if (peek() == '/' && source.getOrNull(at + 1) != '/') return
                    while (at < source.length && peek() != '\n') at++
                }
                else -> return
            }
        }

        private fun peek() = source.getOrNull(at) ?: '\u0000'
    }

    private val NUMBER = Regex("-?[0-9]+(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?")
    private val fields = setOf("Input", "Select", "Choice", "Slider")

    private fun validateStructure(block: Value.Block, inForm: Boolean) {
        require(block.name !in fields || inForm)
        require(block.name != "Form" || !inForm)
        for (arg in block.args) if (arg is Value.ListOf) {
            arg.values.filterIsInstance<Value.Block>().forEach { validateStructure(it, inForm || block.name == "Form") }
        }
    }

    private fun validateArgs(block: Value.Block) {
        // Each letter is one positional type. `?` starts the optional suffix.
        val signature = when (block.name) {
            "Stack", "Row", "Card" -> "b?s"
            "Grid" -> "b?n"
            "Collapsible" -> "sb?f"
            "Separator" -> ""
            "Heading", "Text", "Badge" -> "s?s"
            "Link" -> "ss"
            "Callout", "Stat", "Button" -> "ss?s"
            "Table" -> "lt"
            "Checklist" -> "c?s"
            "KeyValue" -> "k"
            "LineChart", "BarChart" -> "ld?f"
            "BarList" -> "h"
            "DonutChart" -> "h?s"
            "Sparkline" -> "v?s"
            "FollowUps" -> "l"
            "Form" -> "ssb?s"
            "Input" -> "ss?sf"
            "Select", "Choice" -> "ssl?f"
            "Slider" -> "ssnn?ns"
            else -> error("unknown component")
        }
        val required = signature.substringBefore('?').length
        val types = signature.replace("?", "")
        require(block.args.size in required..types.length)
        for ((index, arg) in block.args.withIndex()) {
            if (arg == Value.Null && index >= required) continue
            require(accepts(types[index], arg))
        }
    }

    private fun accepts(type: Char, value: Value): Boolean = when (type) {
        's' -> value is Value.Str
        'f' -> value is Value.Bool
        'n' -> value is Value.Num
        'b' -> value is Value.ListOf && value.values.all { it is Value.Block }
        'l' -> value is Value.ListOf && value.values.all { it is Value.Str }
        'v' -> value is Value.ListOf && value.values.all { it is Value.Num }
        't' -> value is Value.ListOf && value.values.all { row -> row is Value.ListOf && row.values.all(::cell) }
        'c' -> records(value) { it["label"] is Value.Str && optional(it["done"], 'f') && optional(it["note"], 's') }
        'k' -> records(value) { it["label"] is Value.Str && cell(it["value"]) }
        'd' -> records(value) { it["name"] is Value.Str && accepts('v', it["values"]) }
        'h' -> records(value) { it["label"] is Value.Str && it["value"] is Value.Num && optional(it["note"], 's') }
        else -> false
    }

    private fun cell(value: Value) = value is Value.Str || value is Value.Num
    private fun optional(value: Value, type: Char) = value == Value.Null || accepts(type, value)
    private fun records(value: Value, test: (Value.Record) -> Boolean) = value is Value.ListOf && value.values.all { it is Value.Record && test(it) }
    private fun Char.isLetterAscii() = this in 'a'..'z' || this in 'A'..'Z'
}

fun OpenUiLang.Value.items(): List<OpenUiLang.Value> = (this as? OpenUiLang.Value.ListOf)?.values.orEmpty()
fun OpenUiLang.Value.text(): String = when (this) {
    is OpenUiLang.Value.Str -> text
    is OpenUiLang.Value.Num -> if (number == number.toLong().toDouble()) number.toLong().toString() else number.toString()
    else -> ""
}
