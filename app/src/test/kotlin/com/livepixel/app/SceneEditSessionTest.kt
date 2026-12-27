package com.livepixel.app

import com.livepixel.app.data.AmbientConfig
import com.livepixel.app.data.IconSourceKind
import com.livepixel.app.data.LivePixelPreset
import com.livepixel.app.data.MediaConfig
import com.livepixel.app.data.MediaKind
import com.livepixel.app.data.PixelIconBinding
import com.livepixel.app.data.SceneEditSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneEditSessionTest {

    @Test
    fun unchangedDraftAndTimestampOnlyChangeReportNoUnsavedChanges() {
        val original = LivePixelPreset(id = "p1", name = "My Scene", updatedAtEpochMs = 100L)
        val session = SceneEditSession(originalPreset = original)
        assertFalse(session.hasUnsavedChanges)

        val touchedTimestampOnly = session.withDraft(original.copy(updatedAtEpochMs = 999L))
        assertFalse(touchedTimestampOnly.hasUnsavedChanges)
    }

    @Test
    fun editingSceneFieldsOrIconsReportsUnsavedChangesAndRevertingClearsIt() {
        val icon = PixelIconBinding(id = "i1", label = "Minji", normX = 0.5f, normY = 0.45f, clickable = false)
        val original = LivePixelPreset(
            id = "p1",
            name = "Base",
            media = MediaConfig(dimAmount = 0.1f),
            ambient = AmbientConfig(enabled = false),
            icons = listOf(icon),
        )
        val base = SceneEditSession(originalPreset = original)

        assertTrue(base.withDraft(original.copy(name = "Renamed")).hasUnsavedChanges)
        assertTrue(base.withDraft(original.copy(media = original.media.copy(dimAmount = 0.4f))).hasUnsavedChanges)
        assertTrue(base.withDraft(original.copy(ambient = original.ambient.copy(enabled = true))).hasUnsavedChanges)

        val moved = base.withDraft(original.copy(icons = listOf(icon.copy(normX = 0.7f))))
        assertTrue(moved.hasUnsavedChanges)

        val toggledClickable = base.withDraft(original.copy(icons = listOf(icon.copy(clickable = true))))
        assertTrue(toggledClickable.hasUnsavedChanges)

        val reverted = moved.withDraft(original.copy(updatedAtEpochMs = original.updatedAtEpochMs + 5_000L))
        assertFalse(reverted.hasUnsavedChanges)
    }

    @Test
    fun orphanFilesToDeleteOnDiscardOnlyReturnsUnreferencedSessionFiles() {
        val existingIcon = PixelIconBinding(
            id = "orig_icon",
            sourceKind = IconSourceKind.CUSTOM_IMAGE,
            spriteRef = "icon_orig.png",
        )
        val original = LivePixelPreset(
            id = "p1",
            name = "Saved Scene",
            media = MediaConfig(kind = MediaKind.VIDEO, sourceRef = "bg_orig.mp4"),
            icons = listOf(existingIcon),
        )
        val session = SceneEditSession(originalPreset = original).withDraft(
            updated = original.copy(
                media = MediaConfig(kind = MediaKind.VIDEO, sourceRef = "bg_2.mp4"),
                icons = listOf(
                    existingIcon,
                    PixelIconBinding(
                        id = "new_icon",
                        sourceKind = IconSourceKind.CUSTOM_IMAGE,
                        spriteRef = "icon_new.png",
                    ),
                ),
            ),
            newlyAddedFiles = listOf(
                "bg_orig.mp4",
                "icon_orig.png",
                "icon_orig.json",
                "bg_2.mp4",
                "icon_new.png",
                "icon_new.json",
            ),
        )

        assertEquals(
            setOf("bg_2.mp4", "icon_new.png", "icon_new.json"),
            session.orphanFilesToDeleteOnDiscard(),
        )
    }
}
