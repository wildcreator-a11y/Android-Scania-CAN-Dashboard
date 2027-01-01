package com.scania.gauges

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

object LampIcons {

    fun draw(canvas: Canvas, cx: Float, cy: Float, size: Float,
             iconName: String, color: Int, paint: Paint, textPaint: Paint) {
        val canonical = canonicalName(iconName)
        canvas.save()
        canvas.translate(cx - size / 2f, cy - size / 2f)
        canvas.scale(size / 64f, size / 64f)
        paint.color = color
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4.5f
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        textPaint.color = color
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.isFakeBoldText = true

        when (canonical) {
            "park_brake" -> drawParkBrake(canvas, paint, textPaint)
            "stop_warning" -> drawStopWarning(canvas, paint, textPaint)
            "brake_fault" -> drawBrakeFaultCircle(canvas, paint)
            "brake_fluid_plain" -> drawBrakeFaultPlain(canvas, paint)
            "brake_pedal" -> drawBrakePedal(canvas, paint)
            "cab_tilt" -> drawLock(canvas, paint)
            "seatbelt" -> drawSeatbelt(canvas, paint)
            "coolant_hot", "coolant_cold", "coolant_temp" -> drawCoolantTemp(canvas, paint)
            "oil_pressure" -> drawOilPressure(canvas, paint)
            "general_warning" -> drawGeneralWarning(canvas, paint)
            "esp_stability" -> drawEspStability(canvas, paint)
            "lift_axle_trailer" -> drawLiftAxle(canvas, paint, trailer = true)
            "lift_axle_truck", "lift_axle" -> drawLiftAxle(canvas, paint, trailer = false)
            "rear_fog" -> drawRearFog(canvas, paint)
            "diff_lock" -> drawDiffLock(canvas, paint)
            "glow_plug" -> drawGlowPlug(canvas, paint)
            "check_engine" -> drawCheckEngine(canvas, paint)
            "low_fuel" -> drawLowFuel(canvas, paint)
            "high_beam" -> drawHighBeam(canvas, paint)
            "retarder" -> drawRetarder(canvas, paint)
            "eco_roll_auto" -> drawEcoRoll(canvas, paint)
            "turn_left_truck" -> drawTurnArrow(canvas, paint, left = true, trailer = false)
            "turn_right_truck" -> drawTurnArrow(canvas, paint, left = false, trailer = false)
            "turn_left_trailer" -> drawTurnArrow(canvas, paint, left = true, trailer = true)
            "turn_right_trailer" -> drawTurnArrow(canvas, paint, left = false, trailer = true)
            "position_lights" -> drawPositionLights(canvas, paint)
            "headlights" -> drawHighBeam(canvas, paint)
            "drl" -> drawDrl(canvas, paint)
            "reverse" -> drawReverse(canvas, paint)
            "generic" -> drawGeneric(canvas, paint)
	    "retarder_brake" -> drawRetarderBrake(canvas, paint)
	    "steer_straight" -> drawSteerStraight(canvas, paint)
	    "ok_badge" -> drawOkBadge(canvas, paint, textPaint)

        }
        canvas.restore()
    }

    private fun canonicalName(name: String): String = when (name) {
        "parking_brake" -> "park_brake"
        "main_beam" -> "high_beam"
        "turn_left" -> "turn_left_truck"
        "turn_right" -> "turn_right_truck"
        else -> name
    }

    // -------- P (park_brake) --------
    private fun drawParkBrake(c: Canvas, p: Paint, tp: Paint) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 4.5f
        c.drawCircle(32f, 32f, 18f, p)
        val rect = RectF(8f, 8f, 56f, 56f)
        c.drawArc(rect, 145f, 70f, false, p)
        c.drawArc(rect, 325f, 70f, false, p)
        p.style = Paint.Style.FILL
        tp.textSize = 20f
        c.drawText("P", 32f, 39f, tp)
    }

    // -------- STOP (не меняем) --------
    private fun drawStopWarning(c: Canvas, p: Paint, tp: Paint) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 4f
        c.drawRoundRect(RectF(6f, 18f, 58f, 46f), 4f, 4f, p)
        p.style = Paint.Style.FILL
        tp.textSize = 16f
        c.drawText("STOP", 32f, 38f, tp)
    }

    // -------- (!) в круге — brake_fault --------
    private fun drawBrakeFaultCircle(c: Canvas, p: Paint) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 4.5f
        c.drawCircle(32f, 32f, 18f, p)
        val rect = RectF(8f, 8f, 56f, 56f)
        c.drawArc(rect, 145f, 70f, false, p)
        c.drawArc(rect, 325f, 70f, false, p)
        c.drawLine(32f, 21f, 32f, 35f, p)
        p.style = Paint.Style.FILL
        c.drawCircle(32f, 42f, 2.5f, p)
    }

    // -------- (!) без скобок — brake_fluid_plain --------
    private fun drawBrakeFaultPlain(c: Canvas, p: Paint) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 5f
        c.drawLine(32f, 12f, 32f, 38f, p)
        p.style = Paint.Style.FILL
        c.drawCircle(32f, 50f, 3.5f, p)
    }

    // -------- (0) в круге — brake_pedal --------    
    private fun drawBrakePedal(c: Canvas, p: Paint) {
	p.style = Paint.Style.STROKE; p.strokeWidth = 4.5f
        c.drawCircle(32f, 32f, 18f, p)
        val rect = RectF(8f, 8f, 56f, 56f)
        c.drawArc(rect, 145f, 70f, false, p)
        c.drawArc(rect, 325f, 70f, false, p)
    }


    // -------- Замок (cab_tilt) --------
    private fun drawLock(c: Canvas, p: Paint) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 4f
        // Дужка
        val arc = RectF(20f, 12f, 44f, 44f)
        c.drawArc(arc, 180f, 180f, false, p)
        // Корпус
        c.drawRoundRect(RectF(14f, 32f, 50f, 54f), 3f, 3f, p)
        // Замочная скважина
        p.style = Paint.Style.FILL
        c.drawCircle(32f, 41f, 3f, p)
        c.drawRect(30.5f, 42f, 33.5f, 49f, p)
    }

    // -------- Seatbelt --------
    private fun drawSeatbelt(c: Canvas, p: Paint) {
        val saved = p.color
        p.style = Paint.Style.FILL
        c.drawCircle(36f, 14f, 5f, p)
        val body = Path().apply {
            moveTo(24f, 24f); lineTo(42f, 24f); lineTo(46f, 48f)
            lineTo(36f, 48f); lineTo(34f, 34f); lineTo(28f, 48f)
            lineTo(20f, 48f); close()
        }
        c.drawPath(body, p)
        p.color = 0xFF10141A.toInt()
        p.style = Paint.Style.STROKE; p.strokeWidth = 4.5f
        c.drawLine(20f, 20f, 46f, 44f, p)
        p.color = saved
    }

    // -------- Coolant temp (термометр + волны) --------
    private fun drawCoolantTemp(c: Canvas, p: Paint) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 4.5f
        c.drawLine(32f, 10f, 32f, 42f, p)
        p.style = Paint.Style.FILL
        c.drawCircle(32f, 44f, 7f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 3.5f
        c.drawLine(32f, 17f, 44f, 17f, p)
        c.drawLine(32f, 26f, 44f, 26f, p)
        val wave = Path().apply {
            moveTo(12f, 54f); quadTo(22f, 50f, 32f, 54f); quadTo(42f, 58f, 52f, 54f)
        }
        c.drawPath(wave, p)
    }

    // -------- Oil pressure --------
    private fun drawOilPressure(c: Canvas, p: Paint) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 4f
        val can = Path().apply {
            moveTo(14f, 34f); lineTo(24f, 26f); lineTo(42f, 26f)
            lineTo(52f, 20f); lineTo(54f, 24f); lineTo(44f, 38f)
            lineTo(18f, 38f); close()
        }
        c.drawPath(can, p)
        p.style = Paint.Style.FILL
        val drop = Path().apply {
            moveTo(54f, 28f)
            cubicTo(56f, 30f, 58f, 34f, 58f, 37f)
            quadTo(58f, 41f, 54f, 41f)
            quadTo(50f, 41f, 50f, 37f)
            cubicTo(50f, 34f, 52f, 30f, 54f, 28f)
            close()
        }
        c.drawPath(drop, p)
    }

    // -------- General warning (треугольник !) --------
    private fun drawGeneralWarning(c: Canvas, p: Paint) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 4.5f
        val tri = Path().apply {
            moveTo(32f, 10f); lineTo(56f, 52f); lineTo(8f, 52f); close()
        }
        c.drawPath(tri, p)
        c.drawLine(32f, 24f, 32f, 39f, p)
        p.style = Paint.Style.FILL
        c.drawCircle(32f, 46f, 2.5f, p)
    }

    // -------- ESP stability --------
    private fun drawEspStability(c: Canvas, p: Paint) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 3.5f
        val car = Path().apply {
            moveTo(22f, 16f); lineTo(42f, 16f); lineTo(44f, 28f)
            lineTo(20f, 28f); close()
        }
        c.drawPath(car, p)
        val skidL = Path().apply {
            moveTo(18f, 36f); quadTo(24f, 42f, 18f, 48f); quadTo(14f, 52f, 20f, 54f)
        }
        val skidR = Path().apply {
            moveTo(46f, 36f); quadTo(40f, 42f, 46f, 48f); quadTo(50f, 52f, 44f, 54f)
        }
        c.drawPath(skidL, p)
        c.drawPath(skidR, p)
    }

    // -------- Lift axle (trailer / truck) --------
    private fun drawLiftAxle(c: Canvas, p: Paint, trailer: Boolean) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 3.5f
        if (trailer) {
            // Прицеп: кузов-полоса + 2 колеса + стрелка вверх
            c.drawRoundRect(RectF(10f, 22f, 50f, 32f), 2f, 2f, p)
            c.drawCircle(20f, 46f, 5f, p)
            c.drawCircle(40f, 46f, 5f, p)
            p.style = Paint.Style.FILL
            val arrow = Path().apply {
                moveTo(54f, 24f); lineTo(60f, 16f); lineTo(60f, 24f); close()
            }
            c.drawPath(arrow, p)
        } else {
            // Тягач: кузов-коробка + 2 колеса + стрелка вверх
            c.drawRoundRect(RectF(10f, 22f, 46f, 34f), 2f, 2f, p)
            c.drawCircle(20f, 46f, 5f, p)
            c.drawCircle(38f, 46f, 5f, p)
            p.style = Paint.Style.FILL
            val arrow = Path().apply {
                moveTo(52f, 26f); lineTo(58f, 18f); lineTo(58f, 26f); close()
            }
            c.drawPath(arrow, p)
        }
    }

    // -------- Rear fog --------
    private fun drawRearFog(c: Canvas, p: Paint) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 4.5f
        val d = Path().apply {
            moveTo(30f, 16f)
            cubicTo(16f, 16f, 10f, 23f, 10f, 32f)
            cubicTo(10f, 41f, 16f, 48f, 30f, 48f)
            close()
        }
        c.drawPath(d, p)
        p.strokeWidth = 4f
        c.drawLine(36f, 20f, 54f, 20f, p)
        c.drawLine(36f, 32f, 54f, 32f, p)
        c.drawLine(36f, 44f, 54f, 44f, p)
        p.strokeWidth = 3.5f
        val wave = Path().apply {
            moveTo(45f, 14f); quadTo(42f, 23f, 45f, 32f); quadTo(48f, 41f, 45f, 50f)
        }
        c.drawPath(wave, p)
    }

    // -------- Diff lock --------
    private fun drawDiffLock(c: Canvas, p: Paint) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 4.5f
        c.drawLine(20f, 14f, 20f, 50f, p)
        c.drawLine(44f, 14f, 44f, 50f, p)
        c.drawLine(20f, 32f, 44f, 32f, p)
        c.drawLine(28f, 24f, 36f, 40f, p)
        c.drawLine(36f, 24f, 28f, 40f, p)
    }

    // -------- Glow plug --------
    private fun drawGlowPlug(c: Canvas, p: Paint) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 4f
        val coil = Path().apply {
            moveTo(12f, 38f); lineTo(22f, 38f)
            cubicTo(26f, 38f, 26f, 24f, 22f, 24f)
            cubicTo(18f, 24f, 18f, 38f, 26f, 38f)
            lineTo(32f, 38f)
            cubicTo(36f, 38f, 36f, 24f, 32f, 24f)
            cubicTo(28f, 24f, 28f, 38f, 36f, 38f)
            lineTo(42f, 38f)
            cubicTo(46f, 38f, 46f, 24f, 42f, 24f)
            cubicTo(38f, 24f, 38f, 38f, 46f, 38f)
            lineTo(52f, 38f)
        }
        c.drawPath(coil, p)
    }

    // -------- Check engine --------
    private fun drawCheckEngine(c: Canvas, p: Paint) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 4f
        val engine = Path().apply {
            moveTo(16f, 24f); lineTo(24f, 24f); lineTo(28f, 18f)
            lineTo(42f, 18f); lineTo(42f, 24f); lineTo(50f, 24f)
            lineTo(50f, 42f); lineTo(42f, 42f); lineTo(42f, 46f)
            lineTo(22f, 46f); lineTo(22f, 38f); lineTo(16f, 38f)
            close()
        }
        c.drawPath(engine, p)
        c.drawLine(10f, 26f, 10f, 38f, p)
    }

    // -------- Low fuel --------
    private fun drawLowFuel(c: Canvas, p: Paint) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 4f
        c.drawRoundRect(RectF(18f, 14f, 40f, 50f), 2f, 2f, p)
        p.style = Paint.Style.FILL
        c.drawRect(22f, 18f, 36f, 28f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 3.5f
        val hose = Path().apply {
            moveTo(40f, 22f); lineTo(46f, 26f); lineTo(46f, 44f)
            quadTo(46f, 47f, 43f, 47f)
            quadTo(40f, 47f, 40f, 44f)
        }
        c.drawPath(hose, p)
    }

    // -------- High beam --------
    private fun drawHighBeam(c: Canvas, p: Paint) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 4.5f
        val d = Path().apply {
            moveTo(30f, 16f)
            cubicTo(44f, 16f, 52f, 23f, 52f, 32f)
            cubicTo(52f, 41f, 44f, 48f, 30f, 48f)
            close()
        }
        c.drawPath(d, p)
        c.drawLine(10f, 20f, 24f, 20f, p)
        c.drawLine(10f, 28f, 24f, 28f, p)
        c.drawLine(10f, 36f, 24f, 36f, p)
        c.drawLine(10f, 44f, 24f, 44f, p)
    }

    // -------- Retarder (∞ в круге) --------
    private fun drawRetarder(c: Canvas, p: Paint) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 4.5f
        c.drawCircle(32f, 32f, 22f, p)
        // ∞ — два соприкасающихся круга-петли
        c.drawCircle(22f, 32f, 8f, p)
        c.drawCircle(42f, 32f, 8f, p)
    }

    // -------- Eco roll auto (A в круге) --------
    private fun drawEcoRoll(c: Canvas, p: Paint) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 4.5f
        c.drawCircle(32f, 32f, 22f, p)
        val a = Path().apply {
            moveTo(22f, 44f); lineTo(32f, 18f); lineTo(42f, 44f)
        }
        c.drawPath(a, p)
        c.drawLine(25f, 36f, 39f, 36f, p)
    }

    // -------- Turn arrows --------
    private fun drawTurnArrow(c: Canvas, p: Paint, left: Boolean, trailer: Boolean) {
        p.style = Paint.Style.FILL
        if (!trailer) {
            val arrow = Path().apply {
                if (left) {
                    moveTo(10f, 32f); lineTo(30f, 14f); lineTo(30f, 24f)
                    lineTo(54f, 24f); lineTo(54f, 40f); lineTo(30f, 40f)
                    lineTo(30f, 50f); close()
                } else {
                    moveTo(54f, 32f); lineTo(34f, 14f); lineTo(34f, 24f)
                    lineTo(10f, 24f); lineTo(10f, 40f); lineTo(34f, 40f)
                    lineTo(34f, 50f); close()
                }
            }
            c.drawPath(arrow, p)
        } else {
            val arrow = Path().apply {
                if (left) {
                    moveTo(8f, 32f); lineTo(24f, 18f); lineTo(24f, 26f)
                    lineTo(38f, 26f); lineTo(38f, 38f); lineTo(24f, 38f)
                    lineTo(24f, 46f); close()
                } else {
                    moveTo(56f, 32f); lineTo(40f, 18f); lineTo(40f, 26f)
                    lineTo(26f, 26f); lineTo(26f, 38f); lineTo(40f, 38f)
                    lineTo(40f, 46f); close()
                }
            }
            c.drawPath(arrow, p)
            val boxX = if (left) 42f else 8f
            c.drawRoundRect(RectF(boxX, 22f, boxX + 14f, 38f), 2f, 2f, p)
            val wheelX = if (left) 49f else 15f
            c.drawCircle(wheelX, 42f, 3f, p)
        }
    }

    // -------- Зеленые тормоза с символом бесконечности (retarder_brake) --------
    private fun drawRetarderBrake(c: Canvas, p: Paint) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 4.2f
        c.drawCircle(32f, 32f, 18f, p)
        val rect = RectF(8f, 8f, 56f, 56f)
        c.drawArc(rect, 145f, 70f, false, p)
        c.drawArc(rect, 325f, 70f, false, p)
        p.strokeWidth = 3.2f
        c.drawCircle(25.5f, 32f, 6.2f, p)
        c.drawCircle(38.5f, 32f, 6.2f, p)
    }

    // -------- Руль прямо: стилизованный руль + стрелка вверх + встречный треугольник --------
    private fun drawSteerStraight(c: Canvas, p: Paint) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 3.8f
        // Обод руля (смещен вниз, чтобы сверху поместились стрелки)
        val cy = 38f
        val r = 18f
        c.drawCircle(32f, cy, r, p)
        c.drawCircle(32f, cy, 4.5f, p)
        // Три спицы руля
        c.drawLine(32f - r, cy, 32f - 4.5f, cy, p)
        c.drawLine(32f + 4.5f, cy, 32f + r, cy, p)
        c.drawLine(32f, cy + 4.5f, 32f, cy + r, p)

        // Стрелка вперед (вверх) над рулем
        p.strokeWidth = 3.2f
        c.drawLine(32f, 20f, 32f, 10f, p)
        c.drawLine(27f, 14f, 32f, 9f, p)
        c.drawLine(37f, 14f, 32f, 9f, p)

        // Небольшой треугольник ей навстречу (острием вниз сверху)
        p.style = Paint.Style.FILL
        val tri = Path().apply {
            moveTo(32f, 7f)
            lineTo(27f, 1.5f)
            lineTo(37f, 1.5f)
            close()
        }
        c.drawPath(tri, p)
    }

    // -------- Зеленое OK (для пустого блока индикаторов) --------
    private fun drawOkBadge(c: Canvas, p: Paint, tp: Paint) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 4f
        c.drawCircle(32f, 32f, 22f, p)
        p.style = Paint.Style.FILL
        tp.textSize = 20f
        c.drawText("OK", 32f, 39f, tp)
    }


    // -------- Legacy --------
    private fun drawPositionLights(c: Canvas, p: Paint) {
        p.style = Paint.Style.FILL
        c.drawCircle(18f, 32f, 8f, p)
        c.drawCircle(46f, 32f, 8f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 3.5f
        for (i in -1..1) {
            c.drawLine(6f, 32f + i * 6f, -2f, 32f + i * 6f, p)
            c.drawLine(58f, 32f + i * 6f, 66f, 32f + i * 6f, p)
        }
    }

    private fun drawDrl(c: Canvas, p: Paint) {
        p.style = Paint.Style.FILL
        c.drawRoundRect(RectF(12f, 28f, 22f, 36f), 3f, 3f, p)
        c.drawRoundRect(RectF(42f, 28f, 52f, 36f), 3f, 3f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 3.5f
        for (i in -1..1) {
            c.drawLine(17f + i * 4f, 24f, 17f + i * 4f, 16f, p)
            c.drawLine(47f + i * 4f, 24f, 47f + i * 4f, 16f, p)
        }
    }

    private fun drawReverse(c: Canvas, p: Paint) {
        p.style = Paint.Style.FILL
        for (yOff in listOf(-10f, 10f)) {
            val arr = Path().apply {
                moveTo(20f, 32f + yOff); lineTo(36f, 26f + yOff)
                lineTo(36f, 30f + yOff); lineTo(52f, 30f + yOff)
                lineTo(52f, 34f + yOff); lineTo(36f, 34f + yOff)
                lineTo(36f, 38f + yOff); close()
            }
            c.drawPath(arr, p)
        }
    }

    private fun drawGeneric(c: Canvas, p: Paint) {
        p.style = Paint.Style.FILL
        c.drawCircle(32f, 32f, 20f, p)
    }
}