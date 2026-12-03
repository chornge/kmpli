package io.chornge.kmpli

// scripts/template_pins.py rewrites pins when upstream moves, so keep their named-argument shape.
class Pin(val repo: String, val branch: String, val commit: String, val sha256: String) {
    // codeload rather than github.com/<repo>/archive: the github.com redirect carries a header
    // of about 9 KB, which is past the curl engine's header line limit.
    val url: String get() = "https://codeload.github.com/$repo/zip/$commit"

    val label: String get() = "$repo at commit ${commit.take(SHORT_COMMIT)} ($branch)"

    private companion object {
        const val SHORT_COMMIT = 12
    }
}

/** The identifiers a template uses upstream, each of which the generated project replaces. */
class Upstream(
    val packageId: String,
    val rootProjectName: String,
    val resourcePackage: String? = null,
    val appName: String? = null,
    val group: String? = null,
    val androidNamespace: String? = null
)

/** Template repository scaffolding that a generated project must not keep. */
class Scaffolding(val readme: String? = null, val remove: List<String> = emptyList())

// template-cleanup.yml deletes LICENSE and .github on the first push to any repository not
// named after the template, and every other .github workflow only runs in Kotlin's own repository.
private val APP_TEMPLATE_SCAFFOLDING = listOf(".github", "list.json")

class Template(
    val id: String,
    val description: String,
    val source: Pin,
    val upstream: Upstream,
    val scaffolding: Scaffolding = Scaffolding()
) {
    companion object {
        val SharedUi = Template(
            id = "shared-ui",
            description = "Shared UI App (Compose)",
            source = Pin(
                repo = "Kotlin/KMP-App-Template",
                branch = "main",
                commit = "6b6d09e4f3f5e845116422d59b658791ed6149c6",
                sha256 = "5149d7b60793b4073ba64038d6897bea95da9652e338569aa9f43012aa4ba5cc"
            ),
            upstream = Upstream(
                packageId = "com.jetbrains.kmpapp",
                rootProjectName = "KMP-App-Template",
                resourcePackage = "kmp_app_template",
                appName = "KMP App"
            ),
            scaffolding = Scaffolding(
                readme = ".github/CLEAN_README.md",
                // The README that replaces upstream's is the only one that never showed these images.
                remove = APP_TEMPLATE_SCAFFOLDING + "images"
            )
        )

        val NativeUi = Template(
            id = "native-ui",
            description = "Native UI App (Compose + SwiftUI)",
            source = Pin(
                repo = "Kotlin/KMP-App-Template-Native",
                branch = "main",
                commit = "128b3a9cabb3a47428e5ab50302d7589bc9b2046",
                sha256 = "e647ca4a48a955cab949dbf6fa85a659a0637f51820bd84e56dad2ce86d1f4e3"
            ),
            upstream = Upstream(
                packageId = "com.jetbrains.kmpapp",
                rootProjectName = "KMP-App-Template-Native",
                resourcePackage = "kmp_app_template_native",
                appName = "KMP App"
            ),
            scaffolding = Scaffolding(readme = ".github/CLEAN_README.md", remove = APP_TEMPLATE_SCAFFOLDING + "images")
        )

        val Library = Template(
            id = "library",
            description = "Bare-bones Multiplatform Library",
            source = Pin(
                repo = "Kotlin/multiplatform-library-template",
                branch = "main",
                commit = "226096493bde3c37595a968759ae2cf2c7618139",
                sha256 = "bfcfc2bc99a95bad31a2b1836b857588a882062dc42ffa68a7e0f5a47520dfd2"
            ),
            upstream = Upstream(
                packageId = "io.github.kotlin.fibonacci",
                rootProjectName = "multiplatform-library-template",
                group = "io.github.kotlin",
                androidNamespace = "org.jetbrains.kotlinx.multiplatform.library.template"
            )
        )

        val SharedUiToolchain = Template(
            id = "shared-ui-toolchain",
            description = "Shared UI App (configured with Kotlin Toolchain)",
            source = Pin(
                repo = "Kotlin/KMP-App-Template",
                branch = "kotlin-toolchain",
                commit = "738b102542675ed0fd7ba912cfcfa54357cf1e8b",
                sha256 = "8a003cba09537d8a85a6285fce83bf6dda0415998e677341a3cbf428eba6d818"
            ),
            upstream = Upstream(
                packageId = "com.jetbrains.kmpapp",
                rootProjectName = "KMP-App-Template",
                resourcePackage = "kmp_app_template",
                appName = "KMP App"
            ),
            scaffolding = Scaffolding(remove = APP_TEMPLATE_SCAFFOLDING)
        )

        val NativeUiToolchain = Template(
            id = "native-ui-toolchain",
            description = "Native UI App (configured with Kotlin Toolchain)",
            source = Pin(
                repo = "Kotlin/KMP-App-Template-Native",
                branch = "kotlin-toolchain",
                commit = "34c2dbc3c58343d0632ed1a46dfe4a007818f6d0",
                sha256 = "58397028add1cfba4116b2ccc59fc51b9e3da2170565d1adb4401cf20f1acba3"
            ),
            upstream = Upstream(
                packageId = "com.jetbrains.kmpapp",
                rootProjectName = "KMP-App-Template-Native",
                resourcePackage = "kmp_app_template_native",
                appName = "KMP App"
            ),
            scaffolding = Scaffolding(remove = APP_TEMPLATE_SCAFFOLDING)
        )

        val all: List<Template> = listOf(SharedUi, NativeUi, Library, SharedUiToolchain, NativeUiToolchain)

        fun fromId(id: String): Template? = all.find { it.id.equals(id, ignoreCase = true) }

        fun availableTemplates(): String = all.joinToString(", ") { it.id }
    }
}
