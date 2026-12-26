package com.hiusers.mc.lensui.assets

internal object LensVersion {
    val current: String by lazy {
        requireNotNull(javaClass.getResourceAsStream("/lens-version.txt")).bufferedReader().use { it.readText().trim() }
    }

    private val stableVersion = Regex("(?:0|[1-9][0-9]{0,5})(?:[.](?:0|[1-9][0-9]{0,5})){2}")

    fun requireAtLeast(required: Any?, pack: String) {
        require(required is String && stableVersion.matches(required)) {
            "$pack/manifest.json: minLensUI must be a major.minor.patch version"
        }
        val installed = current.split('.').map(String::toInt)
        val minimum = required.split('.').map(String::toInt)
        val firstDifference = installed.indices.firstOrNull { installed[it] != minimum[it] }
        require(firstDifference == null || installed[firstDifference] > minimum[firstDifference]) {
            "$pack requires LensUI $required or newer; running $current"
        }
    }
}
