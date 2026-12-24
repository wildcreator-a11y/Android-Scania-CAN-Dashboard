package com.scania.hud.data.json

import org.json.JSONObject

/** Parses one ESP32 JSON line. Unknown scalar keys are preserved for forward compatibility. */
class ScaniaJsonParser {
    fun parse(line: String): Map<String, Any> {
        val json = JSONObject(line)
        val result = LinkedHashMap<String, Any>()
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            when (val value = json.get(key)) {
                JSONObject.NULL -> Unit
                is Number, is String, is Boolean -> result[key] = value
                else -> result[key] = value.toString()
            }
        }
        require(result.isNotEmpty()) { "JSON packet contains no usable fields" }
        return result
    }
} 
