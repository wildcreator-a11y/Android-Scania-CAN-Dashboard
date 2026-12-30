package com.scania.gauges

object DbcCodec {

    fun encode(defs: List<SignalDef>): String {
        val sb = StringBuilder()
        sb.appendLine("VERSION \"ScaniaGauges 1.0\"")
        sb.appendLine()
        sb.appendLine("NS_ :")
        sb.appendLine("\tCM_")
        sb.appendLine()
        sb.appendLine("BS_:")
        sb.appendLine()
        sb.appendLine("BU_: ECU")
        sb.appendLine()

        val canSignals = defs.filter { it.source == "CAN" }
        val grouped = canSignals.groupBy { it.canId }
        for ((canId, list) in grouped) {
            sb.appendLine("BO_ $canId Msg_${Integer.toHexString(canId)}: 8 ECU")
            for (d in list) {
                val startBit: Int
                val lengthBits: Int
                if (d.bitLength > 0) {
                    startBit = d.startByte * 8 + d.bitStart
                    lengthBits = d.bitLength
                } else {
                    startBit = d.startByte * 8
                    lengthBits = d.length * 8
                }
                val order = if (d.littleEndian) "1" else "0"
                sb.appendLine(" SG_ ${sanitize(d.id)} : $startBit|$lengthBits@$order+ (${d.scale},${d.offset}) [0|0] \"${escapeQuotes(d.unit)}\" ECU")
            }
            sb.appendLine()
        }

        for ((canId, list) in grouped) {
            for (d in list) {
                val comment = buildString {
                    append("id=").append(d.id)
                    append("|title=").append(d.title)
                    append("|mode=").append(d.updateMode)
                    append("|en=").append(if (d.enabled) 1 else 0)
                    append("|tlm=").append(d.tlmName)
                    append("|send=").append(if (d.sendToEsp) 1 else 0)
                    append("|selB=").append(d.selectorByte)
                    append("|selV=").append(d.selectorValue)
                }
                sb.appendLine("CM_ SG_ $canId ${sanitize(d.id)} \"${escapeQuotes(comment)}\";")
            }
        }

        val espSignals = defs.filter { it.source == "ESP" }
        if (espSignals.isNotEmpty()) {
            sb.appendLine("BO_ 0 Msg_ESP: 8 ECU")
            for (d in espSignals) {
                sb.appendLine(" SG_ ${sanitize(d.id)} : 0|8@1+ (1,0) [0|0] \"\" ECU")
            }
            sb.appendLine()
            for (d in espSignals) {
                val comment = buildString {
                    append("id=").append(d.id)
                    append("|title=").append(d.title)
                    append("|key=").append(d.espKey)
                    append("|unit=").append(d.unit)
                    append("|mode=").append(d.updateMode)
                    append("|en=").append(if (d.enabled) 1 else 0)
                    append("|tlm=").append(d.tlmName)
                    append("|send=").append(if (d.sendToEsp) 1 else 0)
                }
                sb.appendLine("CM_ SG_ 0 ${sanitize(d.id)} \"${escapeQuotes(comment)}\";")
            }
        }

        return sb.toString()
    }

    fun decode(text: String): List<SignalDef>? {
        try {
            val defs = mutableListOf<SignalDef>()
            val sigDefs = mutableMapOf<Pair<Int, String>, SignalDef>()
            var currentCanId = -1
            val sgRegex = Regex("""^SG_\s+(\S+)\s*:\s*(\d+)\|(\d+)@([01])([+-])\s*\(([^,]+),([^)]+)\)\s*\[\s*[^|]*\|[^]]*]\s*"([^"]*)"\s*(.*)$""")
            val cmSgRegex = Regex("""^CM_\s+SG_\s+(\d+)\s+(\S+)\s+"([^"]*)"""")

            for (rawLine in text.lines()) {
                val t = rawLine.trim()
                if (t.isEmpty()) continue
                when {
                    t.startsWith("BO_ ") -> {
                        val parts = t.removePrefix("BO_ ").trim().split(" ")
                        currentCanId = parts.getOrNull(0)?.toIntOrNull() ?: -1
                    }
                    t.startsWith("SG_ ") -> {
                        if (currentCanId < 0) continue
                        val m = sgRegex.find(t) ?: continue
                        val name = m.groupValues[1]
                        val startBit = m.groupValues[2].toIntOrNull() ?: continue
                        val lengthBits = m.groupValues[3].toIntOrNull() ?: continue
                        val order = m.groupValues[4]
                        val scale = m.groupValues[6].toFloatOrNull() ?: 1f
                        val offset = m.groupValues[7].toFloatOrNull() ?: 0f
                        val unit = m.groupValues[8]

                        val source = if (currentCanId == 0) "ESP" else "CAN"
                        val d = SignalDef(
                            id = name,
                            title = name,
                            source = source,
                            canId = currentCanId,
                            littleEndian = order == "1",
                            scale = scale,
                            offset = offset,
                            unit = unit
                        )
                        if (source == "CAN") {
                            if (lengthBits % 8 == 0 && startBit % 8 == 0) {
                                d.startByte = startBit / 8
                                d.length = lengthBits / 8
                            } else {
                                d.startByte = startBit / 8
                                d.bitStart = startBit % 8
                                d.bitLength = lengthBits
                            }
                        }
                        defs.add(d)
                        sigDefs[Pair(currentCanId, name)] = d
                    }
                    t.startsWith("CM_ SG_ ") -> {
                        val m = cmSgRegex.find(t) ?: continue
                        val canId = m.groupValues[1].toIntOrNull() ?: continue
                        val name = m.groupValues[2]
                        val comment = m.groupValues[3]
                        val d = sigDefs[Pair(canId, name)] ?: continue
                        parseComment(comment, d)
                    }
                }
            }
            return if (defs.isEmpty()) null else defs
        } catch (_: Exception) {
            return null
        }
    }

    private fun parseComment(comment: String, d: SignalDef) {
        comment.split("|").forEach { part ->
            val kv = part.split("=", limit = 2)
            if (kv.size != 2) return@forEach
            when (kv[0]) {
                "id" -> d.id = kv[1]
                "title" -> d.title = kv[1]
                "key" -> d.espKey = kv[1]
                "unit" -> d.unit = kv[1]
                "mode" -> d.updateMode = kv[1]
                "en" -> d.enabled = kv[1] == "1"
                "tlm" -> d.tlmName = kv[1]
                "send" -> d.sendToEsp = kv[1] == "1"
                "selB" -> d.selectorByte = kv[1].toIntOrNull() ?: -1
                "selV" -> d.selectorValue = kv[1].toIntOrNull() ?: 0
            }
        }
    }

    private fun sanitize(s: String): String =
        s.replace(Regex("[^A-Za-z0-9_]"), "_").ifEmpty { "sig" }

    private fun escapeQuotes(s: String): String = s.replace("\"", "'")
}