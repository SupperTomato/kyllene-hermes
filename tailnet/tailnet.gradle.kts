// Luna's built-in tailnet node (tailnet/README.md): a Go library built with gomobile, in the `full` flavour only.
// -Pluna.tailnet=true builds it (tailnet/build-aar.sh, needs Go and an NDK) and puts it in the APK; without the
// property a library built earlier is used if there is one, and otherwise the app simply has no built-in node
// (TailnetNodeAndroid finds no class and the feature stays hidden).
val lunaTailnetAar = rootProject.layout.buildDirectory.file("tailnet/luna-tailnet.aar")
val lunaTailnetReport = layout.buildDirectory.dir("magpie-snapshots/tailnet")
val lunaTailnetBuild = tasks.register<Exec>("buildTailnetAar") {
    group = "build"
    description = "Builds the built-in tailnet node (Go, gomobile) for the full flavour."
    val dir = rootProject.file("tailnet")
    workingDir = dir
    inputs.files(fileTree(dir) { include("*.go", "go.mod", "go.sum", "build-aar.sh") })
    outputs.file(lunaTailnetAar)
    commandLine("bash", "build-aar.sh", lunaTailnetAar.get().asFile.absolutePath, lunaTailnetReport.get().asFile.absolutePath)
}
if (providers.gradleProperty("luna.tailnet").orNull == "true") {
    dependencies.add("fullImplementation", files(lunaTailnetAar).builtBy(lunaTailnetBuild))
} else if (lunaTailnetAar.get().asFile.exists()) {
    dependencies.add("fullImplementation", files(lunaTailnetAar))
}
