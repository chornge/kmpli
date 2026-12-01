package io.chornge.kmpli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TuiWizardTest {

    @Test
    fun everyPlatformTheGeneratorAcceptsHasADisplayName() {
        assertEquals(ProjectRules.UI_OPTIONS.keys, TuiWizard.PLATFORM_NAMES.keys)
    }

    @Test
    fun everyUiChoiceHasALabel() {
        for (ui in ProjectRules.UI_OPTIONS.values.flatten()) {
            assertTrue(ui in TuiWizard.UI_LABELS, "no label for '$ui'")
        }
    }
}
