package com.livepixel.app.data

data class SceneEditSession(
    val originalPreset: LivePixelPreset,
    val draftPreset: LivePixelPreset = originalPreset,
    val isNewScene: Boolean = false,
    val addedFiles: Set<String> = emptySet(),
) {
    val hasUnsavedChanges: Boolean
        get() = draftPreset.copy(updatedAtEpochMs = 0L) != originalPreset.copy(updatedAtEpochMs = 0L)

    fun withDraft(updated: LivePixelPreset, newlyAddedFiles: Collection<String> = emptyList()): SceneEditSession {
        return copy(
            draftPreset = updated,
            addedFiles = if (newlyAddedFiles.isEmpty()) addedFiles else addedFiles + newlyAddedFiles,
        )
    }

    /**
     * Files written into the preset directory during this edit session that are not
     * referenced by [originalPreset], safe to delete if the user discards changes.
     */
    fun orphanFilesToDeleteOnDiscard(): Set<String> {
        val protectedFiles = referencedFiles(originalPreset)
        return addedFiles.filterTo(LinkedHashSet()) { it.isNotBlank() && it !in protectedFiles }
    }

    companion object {
        fun referencedFiles(preset: LivePixelPreset): Set<String> {
            val refs = LinkedHashSet<String>()
            if (preset.media.kind == MediaKind.VIDEO || preset.media.kind == MediaKind.GIF) {
                if (preset.media.sourceRef.isNotBlank()) refs.add(preset.media.sourceRef)
            }
            for (icon in preset.icons) {
                if (icon.sourceKind == IconSourceKind.PIXELATED_APP_ICON || icon.sourceKind == IconSourceKind.CUSTOM_IMAGE) {
                    val ref = icon.spriteRef
                    if (ref.isNotBlank()) {
                        refs.add(ref)
                        val dot = ref.lastIndexOf('.')
                        if (dot > 0) {
                            refs.add("${ref.substring(0, dot)}.json")
                        }
                    }
                }
            }
            return refs
        }
    }
}
