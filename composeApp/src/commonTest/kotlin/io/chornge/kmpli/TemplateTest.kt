package io.chornge.kmpli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TemplateTest {

    @Test
    fun everyTemplateIsPinnedToACommitAndAHash() {
        for (template in Template.all) {
            val pin = template.source
            assertTrue(Regex("[0-9a-f]{40}").matches(pin.commit), "${template.id} commit '${pin.commit}'")
            assertTrue(Regex("[0-9a-f]{64}").matches(pin.contentSha256), "${template.id} hash '${pin.contentSha256}'")
        }
    }

    // A branch name in the URL would make the download mutable.
    @Test
    fun everyTemplateDownloadsItsCommitNotItsBranch() {
        for (template in Template.all) {
            val pin = template.source
            assertEquals("https://codeload.github.com/${pin.repo}/zip/${pin.commit}", pin.url)
            assertTrue(pin.branch !in pin.url, pin.url)
        }
    }

    @Test
    fun idsAreUnique() {
        assertEquals(Template.all.size, Template.all.map { it.id }.toSet().size)
    }
}
