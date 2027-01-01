package xyz.forcequit.rdiocast.data.repository

import xyz.forcequit.rdiocast.data.prefs.PresetDto
import xyz.forcequit.rdiocast.data.protocol.SystemDto

/** System id and talkgroup id. */
typealias TalkgroupKey = Pair<Int, Int>

/** A talkgroup the saved picks don't mention, such as one just added to the server, plays. */
fun Map<Int, Map<Int, Boolean>>.isOn(system: Int, talkgroup: Int): Boolean =
    this[system]?.get(talkgroup) != false

/** Every talkgroup of [systems] that these saved picks leave on. */
fun Map<Int, Map<Int, Boolean>>.onIn(systems: List<SystemDto>): Set<TalkgroupKey> =
    systems.flatMapTo(HashSet()) { sys ->
        sys.talkgroups.filter { isOn(sys.id, it.id) }.map { sys.id to it.id }
    }

/** The preset's talkgroups that [systems] has. Empty for a preset made on another server. */
fun PresetDto.onIn(systems: List<SystemDto>): Set<TalkgroupKey> =
    systems.flatMapTo(HashSet()) { sys ->
        val ids = talkgroups[sys.id]?.toSet().orEmpty()
        sys.talkgroups.filter { it.id in ids }.map { sys.id to it.id }
    }

/**
 * Ids of the presets in use while [active] is what plays.
 *
 * An extra one is in use when all of its talkgroups are on. One that switches
 * is in use when what plays is exactly its talkgroups, or those plus the
 * extras that are on.
 */
fun presetsInUse(
    presets: List<PresetDto>,
    systems: List<SystemDto>,
    active: Set<TalkgroupKey>,
): Set<String> {
    val sets = presets.map { it to it.onIn(systems) }.filter { (_, own) -> own.isNotEmpty() && active.containsAll(own) }
    val (extras, mains) = sets.partition { (preset, _) -> preset.extra }
    val fromExtras = extras.flatMapTo(HashSet()) { (_, own) -> own }
    val fitting = mains.filter { (_, own) -> (active - own).all { it in fromExtras } }
    // With several that fit, only the one that accounts for the most.
    val most = fitting.maxOfOrNull { (_, own) -> own.size }
    return (extras + fitting.filter { (_, own) -> own.size == most }).mapTo(HashSet()) { (preset, _) -> preset.id }
}

/** What plays after a tap on [preset] while [active] is playing. */
fun afterTap(
    preset: PresetDto,
    presets: List<PresetDto>,
    systems: List<SystemDto>,
    active: Set<TalkgroupKey>,
): Set<TalkgroupKey> {
    val own = preset.onIn(systems)
    // Made on another server: switching to it would only silence this one.
    if (own.isEmpty()) return active
    if (!preset.extra) return own
    if (!active.containsAll(own)) return active + own

    // Going off: what another preset in use also has stays on.
    val inUse = presetsInUse(presets, systems, active)
    val kept = presets.filter { it.id in inUse && it.id != preset.id }.flatMapTo(HashSet()) { it.onIn(systems) }
    // When the others have all of it, keeping them would make the tap do nothing.
    val off = (own - kept).ifEmpty { own }
    return active - off
}
