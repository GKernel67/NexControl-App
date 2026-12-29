package com.nexcontrol.core.model

import kotlinx.serialization.json.Json

/**
 * JSON settings for persisted model fragments (connection configs, routine definitions, backups).
 * Unknown keys are ignored so newer versions can add fields without breaking older data.
 */
val ModelJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    classDiscriminator = "type"
}
