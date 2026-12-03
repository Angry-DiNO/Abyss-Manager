package com.abyss.manager.util

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject

fun JsonElement?.obj(): JsonObject? =
    if (this != null && this.isJsonObject) this.asJsonObject else null

fun JsonObject.str(vararg keys: String): String? {
    for (k in keys) {
        val e = get(k)
        if (e != null && e.isJsonPrimitive) {
            val s = e.asString
            if (s.isNotBlank()) return s
        }
    }
    return null
}

fun JsonObject.long(vararg keys: String): Long? {
    for (k in keys) {
        val e = get(k)
        if (e != null && e.isJsonPrimitive) {
            val s = e.asString
            s.toLongOrNull()?.let { return it }
            s.toDoubleOrNull()?.let { return it.toLong() }
        }
    }
    return null
}

fun JsonObject.arr(vararg keys: String): JsonArray? {
    for (k in keys) {
        val e = get(k)
        if (e != null && e.isJsonArray) return e.asJsonArray
    }
    return null
}

fun JsonObject.sub(vararg keys: String): JsonObject? {
    for (k in keys) {
        val e = get(k)
        if (e != null && e.isJsonObject) return e.asJsonObject
    }
    return null
}
