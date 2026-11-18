package com.personal.edgeagent.domain.voice

import java.io.StringReader
import java.util.Properties

/**
 * What a bundle says about itself in its `asset.properties` file: `kind`, `language`, `version` and `licence`. Every
 * field is optional; a missing one reads as "unknown". The importer trusts a chosen kind over the file's, and refuses
 * a bundle whose file names a different kind.
 */
data class VoiceAssetManifest(
    val kind: VoiceAssetKind? = null,
    val language: String = UNKNOWN,
    val version: String = UNKNOWN,
    val licence: String = UNKNOWN,
) {
    companion object {
        const val FILE_NAME = "asset.properties"
        const val UNKNOWN = "unknown"

        /** Parses the file's text; text that is not a properties file gives an all-unknown manifest. */
        fun parse(text: String): VoiceAssetManifest {
            val props = Properties().apply { runCatching { load(StringReader(text)) } }
            fun value(key: String) = props.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() } ?: UNKNOWN
            val kind = props.getProperty("kind")?.trim()?.uppercase()
            return VoiceAssetManifest(
                kind = VoiceAssetKind.entries.firstOrNull { it.name == kind },
                language = value("language"),
                version = value("version"),
                licence = value("licence"),
            )
        }
    }
}
