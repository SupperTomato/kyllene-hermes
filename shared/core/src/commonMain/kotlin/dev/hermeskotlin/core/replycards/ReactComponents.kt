package dev.hermeskotlin.core.replycards

/**
 * A React component a reply wrote in a ```tsx / ```jsx block (or a ```js/```ts one holding JSX): one file that
 * exports a component by default, whose JSX the app can run in the sandboxed viewer on a tap. Detected by hand,
 * line by line: no regex loops.
 */
object ReactComponents {
    data class Component(val name: String, val title: String, val lines: Int, val code: String)

    const val MAX_SOURCE = 100_000
    private val LANGUAGES = setOf("tsx", "jsx", "react")
    private val MAYBE = setOf("js", "javascript", "ts", "typescript")

    fun detect(language: String?, code: String): Component? {
        val lang = language?.lowercase()?.trim().orEmpty()
        if (lang !in LANGUAGES && lang !in MAYBE) return null
        if (code.length > MAX_SOURCE || "export default" !in code) return null
        // JSX: a `<Tag` or `<>` after `return` or `=>` somewhere.
        val hasJsx = "return (" in code && "<" in code || "return <" in code || "=> (" in code && "<" in code || "=> <" in code
        if (!hasJsx) return null
        // Imports other than react's can't be had in the sandbox.
        for (line in code.lineSequence()) {
            val t = line.trim()
            if (t.startsWith("import ") && " from " in t) {
                val from = t.substringAfter(" from ").trim().trim(';').trim('"', '\'')
                if (from != "react" && from != "react-dom" && from != "react-dom/client") return null
            }
        }
        val name = componentName(code) ?: "Component"
        var lines = 1
        for (c in code) if (c == '\n') lines++
        return Component(name, words(name), lines, code)
    }

    /** `export default function Name`, `export default Name`, or the first `function Name(` / `const Name =` in capitals. */
    fun componentName(code: String): String? {
        val after = code.substringAfter("export default", "").trimStart()
        val direct = after.removePrefix("function").removePrefix("class").trimStart().takeWhile { it.isLetterOrDigit() || it == '_' }
        if (direct.firstOrNull()?.isUpperCase() == true) return direct
        for (line in code.lineSequence()) {
            val t = line.trim().removePrefix("export ")
            val candidate = when {
                t.startsWith("function ") -> t.removePrefix("function ").takeWhile { it.isLetterOrDigit() || it == '_' }
                t.startsWith("const ") -> t.removePrefix("const ").takeWhile { it.isLetterOrDigit() || it == '_' }
                else -> ""
            }
            if (candidate.firstOrNull()?.isUpperCase() == true) return candidate
        }
        return null
    }

    /** `TipCalculator` → `Tip Calculator`. */
    fun words(name: String): String = buildString {
        name.forEachIndexed { i, c ->
            if (i > 0 && c.isUpperCase() && !name[i - 1].isUpperCase()) append(' ')
            append(c)
        }
    }

    /**
     * The page that runs [component] with [runtime] (React, ReactDOM, Sucrase): the source goes in as a JSON string,
     * is transpiled there, and runs as an inline script (the viewer allows inline scripts, not eval). An error shows
     * on the page; `react` is the only import served.
     */
    fun page(component: Component, runtime: String): String {
        val src = jsonString(component.code)
        val boot = """
            (function(){
              var root=document.getElementById('root');
              function fail(e){root.innerHTML='';var p=document.createElement('pre');p.className='herald-error';p.textContent=String(e&&e.stack||e);root.appendChild(p);}
              window.addEventListener('error',function(e){fail(e.error||e.message)});
              try{
                var code=HeraldSucrase.transform($src,{transforms:['typescript','jsx','imports'],production:true}).code;
                window.__heraldModule={exports:{}};
                window.__heraldRequire=function(n){if(n==='react')return React;if(n==='react-dom'||n==='react-dom/client')return ReactDOM;throw new Error('Only react can be imported here, not '+n)};
                window.__heraldMount=function(){var m=window.__heraldModule.exports;var C=m&&(m.default||m);
                  if(typeof C!=='function')throw new Error('No component is exported by default');
                  ReactDOM.createRoot(root).render(React.createElement(C));};
                var s=document.createElement('script');
                s.text='(function(module,exports,require){'+code+'\n})(window.__heraldModule,window.__heraldModule.exports,window.__heraldRequire);window.__heraldMount();';
                document.body.appendChild(s);
              }catch(e){fail(e)}
            })();
        """.trimIndent()
        return "<style>body{padding:12px}.herald-error{white-space:pre-wrap;color:var(--foreground);opacity:.85;font:12px monospace}</style>" +
            "<div id=\"root\"></div><script>" + scriptSafe(runtime) + "</script><script>" + scriptSafe(boot) + "</script>"
    }

    /** [text] as a JavaScript string literal that can't close its `<script>`. */
    fun jsonString(text: String): String = buildString(text.length + 16) {
        append('"')
        for (c in text) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '<' -> append("\\u003c")
                '\u2028' -> append("\\u2028")
                '\u2029' -> append("\\u2029")
                else -> if (c < ' ') append("\\u").append(c.code.toString(16).padStart(4, '0')) else append(c)
            }
        }
        append('"')
    }

    private fun scriptSafe(js: String): String = js.replace("</script", "<\\/script", ignoreCase = true)
}
