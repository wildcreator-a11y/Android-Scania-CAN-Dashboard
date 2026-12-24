package com.scania.gauges.data.json

import org.json.JSONArray
import org.json.JSONObject

/** Parses one newline-delimited JSON object and preserves every field, including nested values and nulls. */
class ScaniaJsonParser {
    fun parse(line: String): Map<String, Any?> = jsonObjectToMap(JSONObject(line))

    private fun jsonObjectToMap(json: JSONObject): Map<String, Any?> {
        val result = LinkedHashMap<String, Any?>()
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            result[key] = convert(json.get(key))
        }
        return result
    }

    private fun convert(value: Any?): Any? = when (value) {
        null, JSONObject.NULL -> null
        is JSONObject -> jsonObjectToMap(value)
        is JSONArray -> ArrayList<Any?>().also { list ->
            for (i in 0 until value.length()) list.add(convert(value.get(i)))
        }
        is Number, is String, is Boolean -> value
        else -> value.toString()
    }
}
