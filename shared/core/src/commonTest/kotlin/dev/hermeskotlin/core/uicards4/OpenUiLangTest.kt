package dev.hermeskotlin.core.uicards4

import kotlin.test.*

class OpenUiLangTest {
    @Test fun hoistingAndAllPluginComponents() {
        val source = """
            root = Stack([Heading("Trip", "Estimate"), Row([Text("Sample"), Badge("New", "info")]), grid, form, more, charts,
              Callout("warning", "Watch the dates"), Table(["Cost"], [[10]]), KeyValue([{label: "Currency", value: "USD"}]),
              Checklist([{label: "Book rail", done: true, note: "Friday"}], "plans"), FollowUps(["Show trains"]), Button("Next", "Show trains")])
            grid = Grid([Card([Stat("Total", "$12", "+3%"), Link("More", "https://fixture.example/")])], 2)
            more = Collapsible("More", [Separator()], true)
            form = Form("trip", "Your trip", [Input("to", "To", "City", true), Select("stay", "Stay", ["Two nights"], true),
              Choice("activities", "Activities", ["Walk"], true), Slider("seats", "Seats", 1, 10, 1, "seats")], "Plan")
            charts = Stack([LineChart(labels, series, true), BarChart(labels, series, true), BarList([{label: "Rail", value: 1}]),
              DonutChart([{label: "Rail", value: 1}], "Total"), Sparkline([1, -2e1, 3])])
            labels = ["Mon", "Tue"]
            series = [{name: "Rail", values: [1, 2]}]
        """.trimIndent()
        val root = assertNotNull(OpenUiLang.parse(source))
        assertEquals("Stack", root.name)
        assertEquals("Trip", root.children(0).first().string(0))
        assertEquals("Form", root.children(0)[3].name)
    }

    @Test fun rejectsUnsupportedMalformedOrUnboundedPrograms() {
        val invalid = listOf(
            "root = Stack([Unknown()])", "root = Stack([Text(42)])", "root = Stack([Text('partial",
            "root = Stack([missing])", "root = Stack([root])", "root = Stack([Input('field', 'Field')])",
            "root = Stack([Text('ok')])\nstray = Unknown()", "root = Stack([Query('https://fixture.example')])",
            "root = Stack([" + "Stack([".repeat(64) + "Text('nested')" + "])".repeat(65),
        )
        invalid.forEach { assertNull(OpenUiLang.parse(it), it) }
    }
}
