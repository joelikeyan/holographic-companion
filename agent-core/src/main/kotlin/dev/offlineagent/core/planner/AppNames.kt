package dev.offlineagent.core.planner

data class InstalledApp(val packageName: String, val label: String)

object AppNames {
    fun match(request: String, apps: List<InstalledApp>): InstalledApp? {
        val words = " " + normalize(request) + " "
        return apps.filter {
            val name = normalize(it.label)
            name.length > 1 && words.contains(" $name ")
        }.distinctBy(InstalledApp::packageName).singleOrNull()
    }

    private fun normalize(value: String) =
        value.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter(String::isNotEmpty).joinToString(" ")
}
