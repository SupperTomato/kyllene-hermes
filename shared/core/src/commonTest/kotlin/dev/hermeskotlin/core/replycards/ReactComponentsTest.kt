package dev.hermeskotlin.core.replycards

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReactComponentsTest {
    private val counter = """
        import React, { useState } from "react";
        export default function TipCalculator() {
          const [n, setN] = useState(0);
          return (<button onClick={() => setN(n + 1)}>Clicked {n}</button>);
        }
    """.trimIndent()

    @Test
    fun componentsAreFoundAndNamed() {
        val c = ReactComponents.detect("tsx", counter)!!
        assertEquals("TipCalculator", c.name)
        assertEquals("Tip Calculator", c.title)
        assertEquals("Widget", ReactComponents.detect("jsx", "const Widget = () => <div/>;\nexport default Widget;")?.name)
    }

    @Test
    fun notComponents() {
        assertNull(ReactComponents.detect("tsx", "export const x = 1;"))
        assertNull(ReactComponents.detect("kotlin", counter))
        assertNull(ReactComponents.detect("tsx", "import x from \"lodash\";\n$counter"))
        assertNull(ReactComponents.detect("js", "export default function f() { return 1 }"))
    }

    @Test
    fun thePageCantCloseItsScript() {
        val c = ReactComponents.detect("tsx", counter.replace("Clicked", "</script><img src=x onerror=alert(1)>"))!!
        val page = ReactComponents.page(c, "var React={}; // </script>")
        assertEquals(2, Regex("</script>").findAll(page).count())
        assertTrue("\\u003c/script>" in page)
    }

    @Test
    fun longLines() {
        ReactComponents.detect("tsx", "export default function A() { return (<div>" + "a".repeat(50_000) + "</div>) }")
        ReactComponents.jsonString("\"".repeat(50_000))
        ReactComponents.words("A".repeat(50_000))
    }
}
