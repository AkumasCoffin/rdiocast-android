package xyz.forcequit.rdiocast.data.protocol

/** One button in the talkgroup picker. */
data class PanelEntry(val system: SystemDto, val talkgroup: TalkgroupDto)

/** A titled block of the talkgroup picker. */
data class SelectorPanel(val label: String, val talkgroups: List<PanelEntry>)

/**
 * Panels for one of the config's label maps, `label -> system id -> talkgroup ids`.
 * Ids the server hid from this client are left out, and so are panels that end up empty.
 */
fun panelsFor(
    systems: List<SystemDto>,
    labels: Map<String, Map<String, List<Int>>>,
): List<SelectorPanel> {
    val visible = HashMap<Int, Map<Int, PanelEntry>>(systems.size * 2)
    for (system in systems) {
        visible[system.id] = system.talkgroups.associate { it.id to PanelEntry(system, it) }
    }

    return labels
        .map { (label, idsBySystem) -> SelectorPanel(label, entriesOf(idsBySystem, visible)) }
        .filter { it.talkgroups.isNotEmpty() }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, SelectorPanel::label).thenBy { it.label })
}

private fun entriesOf(
    idsBySystem: Map<String, List<Int>>,
    visible: Map<Int, Map<Int, PanelEntry>>,
): List<PanelEntry> = idsBySystem.entries
    .mapNotNull { (key, ids) -> key.toIntOrNull()?.let { it to ids } }
    .sortedBy { (systemId, _) -> systemId }
    .flatMap { (systemId, ids) ->
        val talkgroups = visible[systemId].orEmpty()
        ids.distinct().mapNotNull(talkgroups::get)
    }
