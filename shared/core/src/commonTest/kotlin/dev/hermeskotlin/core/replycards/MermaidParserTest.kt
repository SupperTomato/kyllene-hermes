package dev.hermeskotlin.core.replycards

import dev.hermeskotlin.core.replycards.MermaidDiagram.Direction
import dev.hermeskotlin.core.replycards.MermaidDiagram.Shape
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MermaidParserTest {
    @Test
    fun flowchartNodesShapesAndEdges() {
        val flow = assertIs<MermaidDiagram.Flow>(MermaidParser.parse(
            """
            flowchart LR
              A[Start] --> B{Is it ok?}
              B -->|yes| C(Ship it)
              B -- no --> D[[Fix<br>it]]
              D -.-> B
              C ==> E((Done))
              classDef red fill:#f00
            """.trimIndent(),
        ))
        assertEquals(Direction.Right, flow.direction)
        assertEquals(listOf("A", "B", "C", "D", "E"), flow.nodes.map { it.id })
        assertEquals(Shape.Diamond, flow.nodes[1].shape)
        assertEquals("Fix\nit", flow.nodes[3].label)
        assertEquals(Shape.Subroutine, flow.nodes[3].shape)
        assertEquals(Shape.Circle, flow.nodes[4].shape)
        assertEquals(5, flow.edges.size)
        assertEquals("yes", flow.edges[1].label)
        assertEquals("no", flow.edges[2].label)
        assertTrue(flow.edges[3].dotted)
        assertTrue(flow.edges[4].thick)
    }

    @Test
    fun groupsChainsQuotesAndSemicolons() {
        val flow = assertIs<MermaidDiagram.Flow>(MermaidParser.parse("graph TD; A & B --> C --> D[\"a [quoted] label\"]; C --- E"))
        assertEquals(4, flow.edges.size)
        assertEquals("a [quoted] label", flow.nodes.first { it.id == "D" }.label)
        assertEquals(false, flow.edges.last().arrow)
    }

    @Test
    fun stateDiagramBecomesAFlow() {
        val flow = assertIs<MermaidDiagram.Flow>(MermaidParser.parse("stateDiagram-v2\n[*] --> Idle\nIdle --> Running : start\nRunning --> [*]\nstate \"Very idle\" as Idle"))
        assertEquals(Shape.Start, flow.nodes.first().shape)
        assertEquals("Very idle", flow.nodes.first { it.id == "Idle" }.label)
        assertEquals("start", flow.edges[1].label)
        assertTrue(flow.nodes.any { it.shape == Shape.End })
    }

    @Test
    fun sequenceDiagram() {
        val seq = assertIs<MermaidDiagram.Sequence>(MermaidParser.parse(
            "sequenceDiagram\nparticipant U as User\nU->>API: GET /x\nloop retry\nAPI-->>U: 200 OK\nend\nNote over U,API: cached",
        ))
        assertEquals(listOf("User", "API"), seq.participants.map { it.label })
        assertEquals(3, seq.steps.size)
        val reply = assertIs<MermaidDiagram.MessageStep>(seq.steps[1]).message
        assertTrue(reply.dashed)
        assertEquals("200 OK", reply.text)
    }

    @Test
    fun pieChart() {
        val pie = assertIs<MermaidDiagram.Pie>(MermaidParser.parse("pie title Pets\n\"Dogs\" : 386\n\"Cats\" : 85.5"))
        assertEquals("Pets", pie.title)
        assertEquals(listOf(386.0, 85.5), pie.slices.map { it.value })
    }

    @Test
    fun unsupportedOrBrokenStaysCode() {
        assertNull(MermaidParser.parse("gantt\ntitle x"))
        assertNull(MermaidParser.parse("classDiagram\nA <|-- B"))
        assertNull(MermaidParser.parse("graph TD\nA[unclosed --> B"))
        assertNull(MermaidParser.parse("pie\n\"a\" : lots"))
        assertNull(MermaidParser.parse(""))
    }

    @Test
    fun unlabelledBlocksAreRecognisedByTheirKeyword() {
        assertTrue(MermaidParser.looksLikeMermaid("\nflowchart TD\nA-->B"))
        assertTrue(!MermaidParser.looksLikeMermaid("graphql query"))
    }

    @Test
    fun tooManyNodesStaysCode() {
        val big = "graph TD\n" + (0..MermaidParser.MAX_NODES + 5).joinToString("\n") { "N$it --> N${it + 1}" }
        assertNull(MermaidParser.parse(big))
    }

    @Test
    fun layoutPutsLayersInOrderAndSurvivesLoops() {
        val flow = assertIs<MermaidDiagram.Flow>(MermaidParser.parse("graph TD\nA-->B\nB-->C\nC-->A\nA-->D"))
        val placed = MermaidLayout.flow(flow, size = { 40f to 20f })
        val y = placed.boxes.associate { it.node.id to it.y }
        assertTrue(y.getValue("A") < y.getValue("B"))
        assertTrue(y.getValue("B") < y.getValue("C"))
        assertEquals(4, placed.lines.size)
        assertTrue(placed.lines.any { it.back })
    }

    @Test
    fun aFiftyThousandCharacterLineIsHandledLinearly() {
        val long = "x".repeat(50_000)
        assertNull(MermaidParser.parse("graph TD\nA[$long"))
        MermaidParser.parse("graph TD\nA[$long] --> B")
        MermaidParser.parse("sequenceDiagram\nA->>B: $long")
        MermaidParser.parse("stateDiagram\nA --> B : $long")
        assertNull(MermaidParser.parse("pie\n" + "\"a\" : 1 ".repeat(7_000)))
        MermaidParser.cleanLabel("<br>".repeat(12_500))
        assertTrue(!MermaidParser.looksLikeMermaid(long))
    }
}

class ReplyArtifactsTest {
    @Test
    fun wholeHtmlDocumentsAreArtifactsSnippetsAreNot() {
        val page = ReplyArtifacts.artifact("html", "<!DOCTYPE html>\n<html><head><title>My <b>app</b></title></head><body>hi</body></html>")!!
        assertEquals(ReplyArtifacts.Kind.Html, page.kind)
        assertEquals("My app", page.title)
        assertNull(ReplyArtifacts.artifact("html", "<div class=\"x\">snippet</div>"))
        assertNull(ReplyArtifacts.artifact("js", "<!doctype html>"))
    }

    @Test
    fun svgDrawings() {
        val svg = ReplyArtifacts.artifact("svg", "<?xml version=\"1.0\"?>\n<svg xmlns=\"http://www.w3.org/2000/svg\"><title>Logo</title><circle r=\"4\"/></svg>")!!
        assertEquals(ReplyArtifacts.Kind.Svg, svg.kind)
        assertEquals("Logo", svg.title)
        assertNull(ReplyArtifacts.artifact("svg", "<circle r=\"4\"/>"))
    }

    @Test
    fun fileTrees() {
        val rows = ReplyArtifacts.fileTree(null, "app/\n├── src\n│   ├── main.kt  # entry\n│   └── util.kt\n└── README.md")!!
        assertEquals(listOf(0, 1, 2, 2, 1), rows.map { it.depth })
        assertTrue(rows[1].folder)
        assertEquals("entry", rows[2].note)
        assertEquals("main.kt", rows[2].name)
        assertNull(ReplyArtifacts.fileTree("kotlin", "├── a\n└── b"))
        assertNull(ReplyArtifacts.fileTree(null, "just\nsome\ntext"))
    }

    @Test
    fun longLinesAreLinear() {
        val long = "<".repeat(50_000)
        assertNull(ReplyArtifacts.artifact("html", long))
        assertNull(ReplyArtifacts.artifact("svg", "<svg>$long"))
        ReplyArtifacts.tagText("<title>$long</title>", "title")
        assertNull(ReplyArtifacts.fileTree("tree", "├── " + "a".repeat(50_000) + "\n└── b"))
    }
}
