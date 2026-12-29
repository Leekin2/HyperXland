package io.github.leekin2.xhyperisland.compose.page.apps.channel

import io.github.leekin2.xhyperisland.compose.data.channel.ChannelSettings
import io.github.leekin2.xhyperisland.compose.data.channel.ChannelSettingsPatch
import io.github.leekin2.xhyperisland.compose.data.channel.FILTER_WHITELIST
import io.github.leekin2.xhyperisland.compose.data.channel.ICON_APP
import io.github.leekin2.xhyperisland.compose.data.channel.OPTION_ON
import io.github.leekin2.xhyperisland.compose.data.channel.RENDERER_IMAGE_TEXT_WRAP
import io.github.leekin2.xhyperisland.compose.data.channel.TEMPLATE_PROGRESS
import io.github.leekin2.xhyperisland.compose.data.channel.toFullPatch
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelSettingsFormTest {

    @Test
    fun singleModeDefaultPatchStaysCollapsed() {
        val patch = ChannelSettings().toFullPatch()
        assertFalse(hasAdvancedChannelChanges(patch, ChannelSettingsFormMode.Single))
    }

    @Test
    fun singleModeBasicFiveChangesStayCollapsed() {
        val patch = ChannelSettings(
            template = TEMPLATE_PROGRESS,
            islandEnabled = false,
            timeout = "12",
            firstFloat = OPTION_ON,
            enableFloat = OPTION_ON,
        ).toFullPatch()
        assertFalse(hasAdvancedChannelChanges(patch, ChannelSettingsFormMode.Single))
    }

    @Test
    fun singleModeAdvancedFieldChangeExpands() {
        val baseline = ChannelSettings().toFullPatch()
        assertTrue(
            hasAdvancedChannelChanges(
                baseline.copy(renderer = RENDERER_IMAGE_TEXT_WRAP),
                ChannelSettingsFormMode.Single,
            ),
        )
        assertTrue(
            hasAdvancedChannelChanges(
                baseline.copy(iconMode = ICON_APP),
                ChannelSettingsFormMode.Single,
            ),
        )
        assertTrue(
            hasAdvancedChannelChanges(
                baseline.copy(filterMode = FILTER_WHITELIST),
                ChannelSettingsFormMode.Single,
            ),
        )
        assertTrue(
            hasAdvancedChannelChanges(
                baseline.copy(aodText = "custom"),
                ChannelSettingsFormMode.Single,
            ),
        )
    }

    @Test
    fun singleModeExtraCustomJsonExpands() {
        val patch = ChannelSettings().toFullPatch()
        assertTrue(
            hasAdvancedChannelChanges(
                patch,
                ChannelSettingsFormMode.Single,
                hasExtraCustomization = true,
            ),
        )
    }

    @Test
    fun batchModeBasicOnlyStaysCollapsedAndAdvancedExpands() {
        assertFalse(hasAdvancedChannelChanges(ChannelSettingsPatch(), ChannelSettingsFormMode.Batch))
        assertFalse(
            hasAdvancedChannelChanges(
                ChannelSettingsPatch(
                    template = TEMPLATE_PROGRESS,
                    islandEnabled = false,
                    timeout = "8",
                    firstFloat = OPTION_ON,
                    enableFloat = OPTION_ON,
                ),
                ChannelSettingsFormMode.Batch,
            ),
        )
        assertTrue(
            hasAdvancedChannelChanges(
                ChannelSettingsPatch(outerGlow = OPTION_ON),
                ChannelSettingsFormMode.Batch,
            ),
        )
    }
}
