package app.goke.ui.screens

import android.content.Context
import androidx.core.content.edit
import app.goke.core.jxfw.ClassroomBuilding
import app.goke.core.jxfw.ClassroomRoom
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

internal enum class BuildingCategory(
    val order: Int,
) {
    TEACHING(0),
    ENGINEERING(1),
    LAB(2),
    OTHER(3),
}

@Serializable
internal data class ClassroomHotspot(
    val buildingCode: String,
    val buildingName: String,
    val campusName: String,
    val count: Int,
    val lastUsedMs: Long,
)

internal object ClassroomPickerLogic {
    private val NaturalTokenRegex = Regex("""(\d+|\D+)""")
    private val TeachingPrefixRegex = Regex("""^教\d""")
    private val EngineeringPrefixRegex = Regex("""^工\d""")
    private val LabPrefixRegex = Regex("""^实\d""")
    private val ChineseNumRegex = Regex("""[一二三四五六七八九十]+""")
    private val ArabicNumRegex = Regex("""\d+""")

    private val ChineseDigits =
        mapOf(
            '一' to 1,
            '二' to 2,
            '三' to 3,
            '四' to 4,
            '五' to 5,
            '六' to 6,
            '七' to 7,
            '八' to 8,
            '九' to 9,
        )

    private fun campusOrder(
        campusCode: String,
        campusName: String,
    ): Int {
        val code = campusCode.trim()
        return when {
            code == "1" || campusName.contains("大学城") -> 0
            code == "2" || campusName.contains("龙洞") -> 1
            code == "3" || campusName.contains("东风路") -> 2
            code == "4" || campusName.contains("番禺") -> 3
            code == "108291461" || campusName.contains("揭阳") -> 4
            else -> 5
        }
    }

    fun sortedCampuses(buildings: List<ClassroomBuilding>): List<String> =
        buildings
            .filter { it.campusName.isNotBlank() }
            .groupBy { it.campusName }
            .entries
            .sortedWith(
                compareBy<Map.Entry<String, List<ClassroomBuilding>>>(
                    { (_, list) -> campusOrder(list.first().campusCode, list.first().campusName) },
                    { (name, _) -> name },
                ),
            ).map { it.key }

    fun classifyBuilding(name: String): BuildingCategory {
        val trimmed = name.trim()
        return when {
            trimmed.contains("教学") || TeachingPrefixRegex.containsMatchIn(trimmed) -> BuildingCategory.TEACHING
            trimmed.contains("工学") || EngineeringPrefixRegex.containsMatchIn(trimmed) -> BuildingCategory.ENGINEERING
            trimmed.contains("实验") || LabPrefixRegex.containsMatchIn(trimmed) -> BuildingCategory.LAB
            else -> BuildingCategory.OTHER
        }
    }

    fun categoriesForCampus(
        buildings: List<ClassroomBuilding>,
        campusName: String?,
    ): List<Pair<BuildingCategory, List<ClassroomBuilding>>> {
        val scoped =
            if (campusName == null) {
                buildings
            } else {
                buildings.filter { it.campusName == campusName }
            }
        return scoped
            .groupBy { classifyBuilding(it.name) }
            .entries
            .sortedBy { it.key.order }
            .map { (cat, list) -> cat to sortBuildings(list) }
    }

    fun sortBuildings(buildings: List<ClassroomBuilding>): List<ClassroomBuilding> =
        buildings.sortedWith { a, b ->
            val catCmp = classifyBuilding(a.name).order.compareTo(classifyBuilding(b.name).order)
            if (catCmp != 0) return@sortedWith catCmp
            val numA = extractBuildingNumber(a.name)
            val numB = extractBuildingNumber(b.name)
            if (numA != null && numB != null && numA != numB) {
                return@sortedWith numA.compareTo(numB)
            }
            if ((numA != null) != (numB != null)) {
                return@sortedWith if (numA != null) -1 else 1
            }
            val nameCmp = compareNatural(a.name, b.name)
            if (nameCmp != 0) return@sortedWith nameCmp
            compareNatural(a.number.ifBlank { a.code }, b.number.ifBlank { b.code })
        }

    fun sortRooms(rooms: List<ClassroomRoom>): List<ClassroomRoom> =
        rooms.sortedWith { a, b ->
            val cmp = compareNatural(a.name, b.name)
            if (cmp != 0) cmp else compareNatural(a.code, b.code)
        }

    fun extractBuildingNumber(name: String): Int? {
        val arabic = ArabicNumRegex.find(name)?.value?.toIntOrNull()
        if (arabic != null) return arabic
        val chinese = ChineseNumRegex.find(name)?.value ?: return null
        return parseChineseNumber(chinese)
    }

    fun parseChineseNumber(raw: String): Int? {
        if (raw.isEmpty()) return null
        val idx = raw.indexOf('十')
        if (idx == -1) {
            return if (raw.length == 1) ChineseDigits[raw[0]] else null
        }
        val tens =
            if (idx == 0) {
                1
            } else {
                ChineseDigits[raw[idx - 1]] ?: return null
            }
        val ones =
            if (idx == raw.lastIndex) {
                0
            } else {
                ChineseDigits[raw[idx + 1]] ?: return null
            }
        return tens * 10 + ones
    }

    fun compareNatural(
        a: String,
        b: String,
    ): Int {
        val tokensA = NaturalTokenRegex.findAll(a.trim()).map { it.value }.toList()
        val tokensB = NaturalTokenRegex.findAll(b.trim()).map { it.value }.toList()
        val limit = minOf(tokensA.size, tokensB.size)
        for (i in 0 until limit) {
            val ta = tokensA[i]
            val tb = tokensB[i]
            val na = ta.toIntOrNull()
            val nb = tb.toIntOrNull()
            val cmp =
                if (na != null && nb != null) {
                    na.compareTo(nb)
                } else {
                    ta.compareTo(tb, ignoreCase = true)
                }
            if (cmp != 0) return cmp
        }
        return tokensA.size.compareTo(tokensB.size)
    }

    fun recordHotspot(
        current: List<ClassroomHotspot>,
        building: ClassroomBuilding,
        nowMs: Long,
        maxStored: Int = 32,
    ): List<ClassroomHotspot> {
        val existing = current.firstOrNull { it.buildingCode == building.code }
        val updated =
            ClassroomHotspot(
                buildingCode = building.code,
                buildingName = building.name,
                campusName = building.campusName,
                count = (existing?.count ?: 0) + 1,
                lastUsedMs = nowMs,
            )
        return (listOf(updated) + current.filterNot { it.buildingCode == building.code })
            .sortedWith(compareByDescending<ClassroomHotspot> { it.count }.thenByDescending { it.lastUsedMs })
            .take(maxStored)
    }

    fun topHotspots(
        current: List<ClassroomHotspot>,
        validBuildingCodes: Set<String>,
        limit: Int = 6,
    ): List<ClassroomHotspot> =
        current
            .filter { it.buildingCode in validBuildingCodes }
            .sortedWith(compareByDescending<ClassroomHotspot> { it.count }.thenByDescending { it.lastUsedMs })
            .take(limit)
}

internal class ClassroomHotspotStore(
    context: Context,
) {
    private val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val listSer = ListSerializer(ClassroomHotspot.serializer())

    fun loadHotspots(): List<ClassroomHotspot> {
        val raw = sp.getString(KEY_HOTSPOTS, null) ?: return emptyList()
        return runCatching { json.decodeFromString(listSer, raw) }.getOrDefault(emptyList())
    }

    fun lastCampus(): String? = sp.getString(KEY_LAST_CAMPUS, null)

    fun lastBuildingCode(): String? = sp.getString(KEY_LAST_BUILDING, null)

    fun recordSelection(
        building: ClassroomBuilding,
        nowMs: Long = System.currentTimeMillis(),
    ): List<ClassroomHotspot> {
        val updated = ClassroomPickerLogic.recordHotspot(loadHotspots(), building, nowMs)
        sp.edit {
            putString(KEY_HOTSPOTS, json.encodeToString(listSer, updated))
            putString(KEY_LAST_CAMPUS, building.campusName)
            putString(KEY_LAST_BUILDING, building.code)
        }
        return updated
    }

    companion object {
        private const val PREFS_NAME = "classroom_hotspots"
        private const val KEY_HOTSPOTS = "hotspots_json"
        private const val KEY_LAST_CAMPUS = "last_campus"
        private const val KEY_LAST_BUILDING = "last_building"
    }
}
