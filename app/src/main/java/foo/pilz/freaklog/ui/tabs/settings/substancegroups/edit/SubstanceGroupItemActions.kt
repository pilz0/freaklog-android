package foo.pilz.freaklog.ui.tabs.settings.substancegroups.edit

import foo.pilz.freaklog.data.room.experiences.entities.SubstanceGroupItem

data class SubstanceGroupItemActions(
    val onAdd: (() -> Unit)?,
    val onEdit: (SubstanceGroupItem) -> Unit,
    val onRemove: (SubstanceGroupItem) -> Unit,
)
