package com.unquietmile.app.story

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/** Small helpers for reading package JSON without a class for every schema shape. */
fun JsonObject.s(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
fun JsonObject.o(k: String): JsonObject? = this[k] as? JsonObject
fun JsonObject.a(k: String): JsonArray = (this[k] as? JsonArray) ?: JsonArray(emptyList())
fun JsonObject.b(k: String): Boolean = (this[k] as? JsonPrimitive)?.booleanOrNull ?: false
fun JsonObject.i(k: String): Int? = (this[k] as? JsonPrimitive)?.intOrNull
fun JsonObject.d(k: String): Double? = (this[k] as? JsonPrimitive)?.doubleOrNull
fun JsonArray.objs(): List<JsonObject> = mapNotNull { it as? JsonObject }
fun JsonArray.strs(): List<String> = mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
fun JsonElement?.prim(): String? = (this as? JsonPrimitive)?.contentOrNull

/** A condition or effect: an object with exactly one key. */
fun JsonElement?.single(): Pair<String, JsonElement>? =
    (this as? JsonObject)?.entries?.firstOrNull()?.let { it.key to it.value }

val INTENSITIES = listOf("gentle", "standard", "intense")

/**
 * Picks the variant of a text or asset for the player's intensity: the closest one at or below
 * the setting, falling back to standard.
 */
fun pickVariant(el: JsonElement?, intensity: String): String? {
    return when (el) {
        null -> null
        is JsonPrimitive -> el.contentOrNull
        is JsonObject -> {
            val idx = INTENSITIES.indexOf(intensity).coerceAtLeast(0)
            for (i in idx downTo 0) el.s(INTENSITIES[i])?.let { return it }
            el.s("standard")
        }
        else -> null
    }
}
