package app.farman.home

import app.farman.core.HomeDevice

/** Finds what the user calls a device. */
internal class DeviceFinder(private val rank: NameRanker) {
    /** [sure] is false if the best name differs noticeably from what was said. */
    class Found(val devices: List<HomeDevice>, val sure: Boolean)

    fun find(devices: List<HomeDevice>, name: String, room: String?): Found {
        // Chosen from a list before; the id says which one it was.
        devices.firstOrNull { it.id == name }?.let { return Found(listOf(it), true) }

        if (room != null) {
            // "lamp" in "bedroom" may be stored as a device called "bedroom lamp".
            val full = listOf("$name $room", "$room $name").flatMap { score(devices, it) }.filter { it.second >= EXACT }
            if (full.isNotEmpty()) return Found(full.map { it.first }.distinct(), true)
        }
        val candidates = score(if (room == null) devices else inRoom(devices, room), name)
        val best = candidates.maxOfOrNull { it.second } ?: return Found(emptyList(), true)
        val limit = if (best >= EXACT) EXACT else best - ABOUT_EQUAL
        return Found(candidates.filter { it.second >= limit }.map { it.first }, best >= SURE)
    }

    /**
     * Devices called "کولر", for air conditioner commands: an evaporative cooler is only a relay. Those called exactly
     * that come before e.g. "کولر آبی".
     */
    fun coolers(devices: List<HomeDevice>, room: String?): List<HomeDevice> {
        val named = (if (room == null) devices else inRoom(devices, room)).filter { device ->
            device.names.any { COOLER in words(it) }
        }
        return named.filter { device -> device.names.any { words(it) == listOf(COOLER) } }.ifEmpty { named }
    }

    fun isInRoom(device: HomeDevice, room: String) =
        device.room?.let { stored -> rank(room, listOf(stored)).any { it.second >= SURE } } ?: false

    /** Those stored with this room, else those stored without any. */
    private fun inRoom(devices: List<HomeDevice>, room: String) =
        devices.filter { isInRoom(it, room) }.ifEmpty { devices.filter { it.room.isNullOrBlank() } }

    private fun score(devices: List<HomeDevice>, name: String): List<Pair<HomeDevice, Double>> {
        val names = devices.flatMap { device -> device.names.map { device to it } }
        return rank(name, names.map { it.second }).groupBy({ names[it.first].first }, { it.second })
            .map { (device, scores) -> device to scores.max() }
    }

    private val HomeDevice.names get() = (listOf(name) + aliases).filter { it.isNotBlank() }

    private companion object {
        const val COOLER = "کولر"
        const val EXACT = 0.999
        const val SURE = 0.8
        const val ABOUT_EQUAL = 0.08
    }
}
