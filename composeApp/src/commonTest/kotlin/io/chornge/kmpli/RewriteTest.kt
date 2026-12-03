package io.chornge.kmpli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RewriteTest {

    private val identity = ProjectIdentity("My App_X-y", "com.acme.my_app")

    private fun upstreamIdentifiers(template: Template) = with(template.upstream) {
        listOfNotNull(packageId, rootProjectName, resourcePackage, appName, group, androidNamespace)
    }

    private fun withoutUrls(text: String) = text.replace(Regex("""https?://\S+"""), "")

    private fun rewrite(template: Template, files: Map<String, String>, id: ProjectIdentity = identity) =
        files.mapValues { (name, text) -> rewriteText(name, text, templateRewrite(template, id).replacements) }

    private fun assertNoUpstreamIdentifiers(template: Template, files: Map<String, String>) {
        for ((name, text) in files) {
            for (identifier in upstreamIdentifiers(template)) {
                assertTrue(identifier !in withoutUrls(text), "$name still mentions '$identifier':\n$text")
            }
        }
    }

    // Lines taken from the pinned KMP-App-Template archive.
    private val sharedUiFiles = mapOf(
        "settings.gradle.kts" to "rootProject.name = \"KMP-App-Template\"\n",
        "Config.xcconfig" to "TEAM_ID=\nBUNDLE_ID=com.jetbrains.kmpapp.KMP-App-Template\nAPP_NAME=KMP App\n",
        "EmptyScreenContent.kt" to "package com.jetbrains.kmpapp.screens\n" +
            "import kmp_app_template.shared.generated.resources.Res\n",
        "MuseumApi.kt" to "\"https://raw.githubusercontent.com/Kotlin/KMP-App-Template/main/list.json\"\n",
        "main.kt" to "title = \"KMP-App-Template\",\n",
        "strings.xml" to "<string name=\"app_name\">KMP App</string>\n",
        "build.gradle.kts" to "namespace = \"com.jetbrains.kmpapp\"\napplicationId = \"com.jetbrains.kmpapp\"\n",
        "README.md" to "available [with native UI](https://github.com/kotlin/KMP-App-Template-Native).\n"
    )

    @Test
    fun sharedUi_rewritesEveryIdentifier() {
        val out = rewrite(Template.SharedUi, sharedUiFiles)

        assertEquals("rootProject.name = \"MyApp_X-y\"\n", out["settings.gradle.kts"])
        assertEquals("TEAM_ID=\nBUNDLE_ID=com.acme.my-app.MyApp-X-y\nAPP_NAME=My App_X-y\n", out["Config.xcconfig"])
        assertEquals(
            "package com.acme.my_app.screens\nimport myapp_x_y.shared.generated.resources.Res\n",
            out["EmptyScreenContent.kt"]
        )
        assertEquals("title = \"My App_X-y\",\n", out["main.kt"])
        assertEquals("<string name=\"app_name\">My App_X-y</string>\n", out["strings.xml"])
        assertEquals("namespace = \"com.acme.my_app\"\napplicationId = \"com.acme.my_app\"\n", out["build.gradle.kts"])
        assertNoUpstreamIdentifiers(Template.SharedUi, out)
    }

    @Test
    fun sharedUi_leavesUrlsPointingUpstream() {
        val out = rewrite(Template.SharedUi, sharedUiFiles)
        assertEquals(sharedUiFiles["MuseumApi.kt"], out["MuseumApi.kt"], "the app fetches its data from this URL")
        assertEquals(sharedUiFiles["README.md"], out["README.md"])
    }

    @Test
    fun nativeUi_rewritesItsOwnRootNameAndNpmPackage() {
        val files = mapOf(
            "settings.gradle.kts" to "rootProject.name = \"KMP-App-Template-Native\"\n",
            "package.json" to "{\n  \"name\": \"KMP-App-Template-Native\",\n  \"private\": true\n}\n",
            "Config.xcconfig" to "BUNDLE_ID=com.jetbrains.kmpapp.KMP-App-Template-Native\n",
            "DetailScreen.kt" to "import kmp_app_template_native.sharedui.generated.resources.Res\n",
            "index.html" to "<title>KMP-App-Template-Native</title>\n"
        )
        val out = rewrite(Template.NativeUi, files)

        assertEquals("rootProject.name = \"MyApp_X-y\"\n", out["settings.gradle.kts"])
        assertEquals("{\n  \"name\": \"myapp_x-y\",\n  \"private\": true\n}\n", out["package.json"])
        assertEquals("BUNDLE_ID=com.acme.my-app.MyApp-X-y\n", out["Config.xcconfig"])
        assertEquals("import myapp_x_y.sharedui.generated.resources.Res\n", out["DetailScreen.kt"])
        assertEquals("<title>My App_X-y</title>\n", out["index.html"])
        assertNoUpstreamIdentifiers(Template.NativeUi, out)
    }

    @Test
    fun toolchainTemplates_rewriteTheDeclaredResourcePackage() {
        val files = mapOf(
            "module.yaml" to "    applicationId: com.jetbrains.kmpapp\n" +
                "      packageName: kmp_app_template.shared.generated.resources\n"
        )
        val out = rewrite(Template.SharedUiToolchain, files)
        assertEquals(
            "    applicationId: com.acme.my_app\n      packageName: myapp_x_y.shared.generated.resources\n",
            out["module.yaml"]
        )
    }

    @Test
    fun library_rewritesGroupNamespaceAndPackage() {
        val files = mapOf(
            "settings.gradle.kts" to "rootProject.name = \"multiplatform-library-template\"\n",
            "build.gradle.kts" to "group = \"io.github.kotlin\"\n" +
                "namespace = \"org.jetbrains.kotlinx.multiplatform.library.template\"\n" +
                "url = \"https://github.com/kotlin/multiplatform-library-template/\"\n",
            "CustomFibi.kt" to "package io.github.kotlin.fibonacci\n"
        )
        val out = rewrite(Template.Library, files, ProjectIdentity("MyLib", "com.acme.mylib"))

        assertEquals("rootProject.name = \"MyLib\"\n", out["settings.gradle.kts"])
        assertEquals(
            "group = \"com.acme.mylib\"\nnamespace = \"com.acme.mylib\"\n" +
                "url = \"https://github.com/kotlin/multiplatform-library-template/\"\n",
            out["build.gradle.kts"]
        )
        assertEquals("package com.acme.mylib\n", out["CustomFibi.kt"])
        assertNoUpstreamIdentifiers(Template.Library, out)
    }

    // The project's package ID extends the template's group, so a second pass would turn it into
    // io.github.kotlin.foo.foo.
    @Test
    fun replacementsAreAppliedInASinglePass() {
        val text = "group = \"io.github.kotlin\"\npackage io.github.kotlin.fibonacci\n"
        val out = rewriteText(
            "build.gradle.kts",
            text,
            templateRewrite(Template.Library, ProjectIdentity("Foo", "io.github.kotlin.foo")).replacements
        )
        assertEquals("group = \"io.github.kotlin.foo\"\npackage io.github.kotlin.foo\n", out)
    }

    @Test
    fun theLongestKeyWins() {
        assertEquals("long!", replaceOutsideUrls("KMP-App-Template-Native", listOf("KMP-App-Template" to "short", "KMP-App-Template-Native" to "long!")))
    }

    @Test
    fun keysInsideUrlsAreLeftAlone() {
        val text = "see https://github.com/Kotlin/KMP-App-Template and KMP-App-Template."
        assertEquals("see https://github.com/Kotlin/KMP-App-Template and MyApp.", replaceOutsideUrls(text, listOf("KMP-App-Template" to "MyApp")))
    }

    @Test
    fun bundleIds_keepOnlyCharactersAppleAllows() {
        assertEquals("com.acme.my-app.MyApp-X-y", sanitizeBundleId("com.acme.my_app.MyApp_X-y"))
        assertEquals("org.example.App", sanitizeBundleId("org..example.App"))
    }

    // kmp.jetbrains.com writes the package ID straight into the bundle ID, underscores included.
    @Test
    fun generatedXcconfigBundleIdsAreSanitizedAndKeepTheirTeamSuffix() {
        val xcconfig = "PRODUCT_NAME=My App_X-y\nPRODUCT_BUNDLE_IDENTIFIER=com.acme.my_app.MyApp_X-y\$(TEAM_ID)\n"
        assertEquals(
            "PRODUCT_NAME=My App_X-y\nPRODUCT_BUNDLE_IDENTIFIER=com.acme.my-app.MyApp-X-y\$(TEAM_ID)\n",
            rewriteText("Config.xcconfig", xcconfig, emptyList())
        )
        assertEquals(xcconfig, rewriteText("notes.txt", xcconfig, emptyList()), "only xcconfig files carry bundle IDs")
    }

    @Test
    fun identity_followsTheGeneratorsNaming() {
        assertEquals("MyApp_X-y", identity.rootProjectName)
        assertEquals("myapp_x_y", identity.resourcePackage)
        assertEquals("com.acme.my-app.MyApp-X-y", identity.bundleId)
    }

    @Test
    fun everyAppTemplateDropsTheCleanupWorkflow() {
        for (template in Template.all.filter { it.upstream.appName != null }) {
            assertTrue(".github" in template.scaffolding.remove, template.id)
            assertTrue("list.json" in template.scaffolding.remove, template.id)
        }
    }
}
