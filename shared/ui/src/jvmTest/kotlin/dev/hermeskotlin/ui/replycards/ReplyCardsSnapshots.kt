package dev.hermeskotlin.ui.replycards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.designsystem.components.LocalReplyFenceRenderers
import dev.hermeskotlin.designsystem.components.MarkdownText
import dev.hermeskotlin.ui.magpie.magpieSnapshot
import kotlin.test.Test
import kotlin.test.assertTrue

/** Pictures of the reply cards (build/magpie-snapshots/replycards-*.png), drawn from fenced blocks as a reply holds them. */
class ReplyCardsSnapshots {
    private val reply = """
        Here is the flow:

        ```mermaid
        flowchart TD
          A[Start] --> B{Tests pass?}
          B -->|yes| C(Ship it)
          B -->|no| D[[Fix it]]
          D -.-> B
          C ==> E((Done))
        ```

        ```mermaid
        sequenceDiagram
          participant P as Phone
          P->>Gateway: prompt.submit
          Gateway-->>P: message.delta
          Note over P,Gateway: streamed
        ```

        ```chart
        {"type":"bar","title":"Tokens per day","labels":["Mon","Tue","Wed","Thu"],"series":[{"name":"in","values":[12,18,9,22]},{"name":"out","values":[4,6,3,8]}],"unit":"k tokens"}
        ```

        ```progress
        Budget: 60%
        Tasks: 3/5
        ```

        ```timeline
        2026-09-01 · Alpha [x]
        2026-10-15 · Beta
        2026-12-24 · Launch
        ```

        ```swatch
        accent: #3366FF
        warm: #FF8800
        ```

        ```card
        {"type":"stats","title":"This week","stats":[{"label":"Cost","value":"$4.20","delta":"+12%","trend":"up"},{"label":"Turns","value":"318","delta":"-3%","trend":"down"}]}
        ```

        ```tree
        app/
        ├── src
        │   ├── main.kt  # entry
        │   └── util.kt
        └── README.md
        ```

        ```html
        <!doctype html><html><head><title>Tip calculator</title></head><body><h1>Tips</h1></body></html>
        ```

        ```email
        To: Ann <ann@example.org>
        Subject: Friday lunch

        Hi Ann, see you at 12.
        ```

        ```tsx
        import React, { useState } from "react";
        export default function TipCalculator() {
          const [n, setN] = useState(0);
          return (<button onClick={() => setN(n + 1)}>{n}</button>);
        }
        ```
    """.trimIndent()

    @Test
    fun replyCards() {
        for (dark in listOf(false, true)) {
            val file = magpieSnapshot("replycards-${if (dark) "dark" else "light"}", widthDp = 400, heightDp = 2900, dark = dark) {
                CompositionLocalProvider(LocalReplyFenceRenderers provides ReplyCardsFenceRenderers + dev.hermeskotlin.designsystem.components.DefaultReplyFenceRenderers) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { MarkdownText(reply) }
                }
            }
            assertTrue(file.exists())
        }
    }
}
