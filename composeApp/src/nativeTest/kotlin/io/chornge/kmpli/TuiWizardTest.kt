package io.chornge.kmpli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Covers the pure label/id logic behind the wizard's selection prompts. These run on
 * every host, so they must not touch a Terminal: CI executes them headlessly.
 */
class TuiWizardTest {

    @Test
    fun templateLabel_roundTripsForEveryTemplate() {
        for (option in TuiWizard.TEMPLATES) {
            val label = TuiWizard.templateLabel(option)
            assertEquals(
                option.id,
                TuiWizard.resolveTemplateId(label),
                "label '$label' must resolve back to '${option.id}'"
            )
        }
    }

    @Test
    fun templateLabel_showsBothIdAndDescription() {
        val option = TuiWizard.TemplateOption("some-id", "Some description")
        val label = TuiWizard.templateLabel(option)
        assertTrue(label.startsWith("some-id"), "label was '$label'")
        assertTrue(label.endsWith("Some description"), "label was '$label'")
    }

    @Test
    fun resolveTemplateId_returnsNullForLabelsThatAreNotTemplates() {
        assertNull(TuiWizard.resolveTemplateId(""))
        assertNull(TuiWizard.resolveTemplateId("not-a-template"))
        assertNull(TuiWizard.resolveTemplateId("← Back"))
        assertNull(TuiWizard.resolveTemplateId("✓ Done"))
    }

    /** shared-ui is a prefix of shared-ui-toolchain; exact matching must not conflate them. */
    @Test
    fun resolveTemplateId_distinguishesPrefixOverlappingIds() {
        val shorter = TuiWizard.TEMPLATES.first { it.id == "shared-ui" }
        val longer = TuiWizard.TEMPLATES.first { it.id == "shared-ui-toolchain" }
        assertEquals("shared-ui", TuiWizard.resolveTemplateId(TuiWizard.templateLabel(shorter)))
        assertEquals("shared-ui-toolchain", TuiWizard.resolveTemplateId(TuiWizard.templateLabel(longer)))
    }

    /**
     * Guards the bug class the exact-match resolver replaced: a substringBefore parse
     * would have truncated an id containing the separator to its first segment.
     */
    @Test
    fun resolveTemplateId_doesNotTruncateAnIdContainingTheSeparator() {
        val label = TuiWizard.templateLabel(TuiWizard.TemplateOption("weird - id", "desc"))
        assertNull(TuiWizard.resolveTemplateId(label))
    }

    /** Every template the wizard offers must be one the CLI can actually resolve. */
    @Test
    fun everyWizardTemplateIsKnownToTheCli() {
        for (option in TuiWizard.TEMPLATES) {
            assertNotNull(
                Template.fromId(option.id),
                "wizard offers '${option.id}' but Template.fromId does not know it"
            )
        }
    }

    @Test
    fun resolveUiFramework_mapsEveryRealIosOption() {
        assertEquals("compose", TuiWizard.resolveUiFramework(TuiWizard.IOS_UI_OPTIONS[0]))
        assertEquals("swiftui", TuiWizard.resolveUiFramework(TuiWizard.IOS_UI_OPTIONS[1]))
    }

    @Test
    fun resolveUiFramework_mapsEveryRealWebOption() {
        assertEquals("compose", TuiWizard.resolveUiFramework(TuiWizard.WEB_UI_OPTIONS[0]))
        assertEquals("react", TuiWizard.resolveUiFramework(TuiWizard.WEB_UI_OPTIONS[1]))
    }

    @Test
    fun resolveUiFramework_neverFallsThroughForARealOption() {
        val valid = setOf("compose", "swiftui", "react")
        for (label in TuiWizard.IOS_UI_OPTIONS + TuiWizard.WEB_UI_OPTIONS) {
            assertTrue(TuiWizard.resolveUiFramework(label) in valid, "unmapped label '$label'")
        }
    }

    @Test
    fun resolveUiFramework_defaultsToComposeForNullOrUnknown() {
        assertEquals("compose", TuiWizard.resolveUiFramework(null))
        assertEquals("compose", TuiWizard.resolveUiFramework(""))
        assertEquals("compose", TuiWizard.resolveUiFramework("Vue - not offered"))
    }

    // --- wizard to generator handoff --------------------------------------------------

    @Test
    fun aTemplateResultBecomesATemplateRequest() {
        val request = TuiWizard.WizardResult("My Project", "org.example.app", templateId = "library", includeTests = false)
            .toRequest()
        assertEquals(ProjectSource.FromTemplate(Template.Library), request.source)
        assertEquals("My Project", request.name)
        assertEquals("org.example.app", request.packageId)
    }

    @Test
    fun aPlatformResultKeepsEveryChoice() {
        val platforms = listOf(PlatformConfig("ios", "swiftui"), PlatformConfig("server", null))
        val request = TuiWizard.WizardResult(
            "P", "org.p.app", platforms = platforms, includeTests = true, buildSystem = BuildSystem.KOTLIN
        ).toRequest()
        assertEquals(ProjectSource.FromPlatforms(platforms, includeTests = true, BuildSystem.KOTLIN), request.source)
    }
}
