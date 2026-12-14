package com.unquietmile.app.story

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Read-only, indexed view of a world pack. */
class WorldDef(val json: JsonObject) {
    val id = json.s("id") ?: ""
    val townName = json.o("town")?.s("name") ?: "the town"
    val places: Map<String, JsonObject> = json.a("places").objs().associateBy { it.s("id") ?: "" }
    val districts: Map<String, JsonObject> = json.a("districts").objs().associateBy { it.s("id") ?: "" }
    val characters: Map<String, JsonObject> = json.a("characters").objs().associateBy { it.s("id") ?: "" }
    val commendations: Map<String, JsonObject> = json.a("commendations").objs().associateBy { it.s("id") ?: "" }
}

/** Read-only, indexed view of an unsealed case. */
class CaseDef(val json: JsonObject, val cover: JsonObject) {
    val id = json.s("id") ?: cover.s("id") ?: ""
    val title = cover.s("title") ?: id
    val isTest = cover.b("testCase")
    val statements = json.a("statements").objs().associateBy { it.s("id") ?: "" }
    val proofs = json.a("proofs").objs()
    val characters = json.a("characters").objs().associateBy { it.s("id") ?: "" }
    val evidence = json.a("evidence").objs().associateBy { it.s("id") ?: "" }
    val chapters = json.a("chapters").objs()
    val beats = json.a("beats").objs()
    val lines = json.a("lines").objs().associateBy { it.s("id") ?: "" }
    val letters = json.a("letters").objs().associateBy { it.s("id") ?: "" }
    val dialogues = json.a("dialogues").objs().associateBy { it.s("id") ?: "" }
    val puzzles = json.a("puzzles").objs().associateBy { it.s("id") ?: "" }
    val placeStates = json.a("placeStates").objs()
    val encounters = json.a("encounters").objs()
    val encountersById = encounters.associateBy { it.s("id") ?: "" }
    val rivals = json.a("rivals").objs()
    val conclusion: JsonObject? = json.o("conclusion")
    val exports: JsonObject? = json.o("exports")

    /** Lines that nothing else references and that have a `when`: played when their condition holds. */
    val ambientLines: List<JsonObject> by lazy {
        val referenced = HashSet<String>()
        fun scan(el: JsonElement, inLines: Boolean) {
            when (el) {
                is JsonPrimitive -> if (!inLines && el.isString && lines.containsKey(el.content)) referenced += el.content
                is JsonArray -> el.forEach { scan(it, inLines) }
                is JsonObject -> el.forEach { (k, v) -> scan(v, inLines || k == "lines") }
            }
        }
        scan(json, false)
        lines.values.filter { it["when"] != null && (it.s("id") ?: "") !in referenced }
    }
}
