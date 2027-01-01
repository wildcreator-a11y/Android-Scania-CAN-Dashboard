package com.scania.gauges

import android.app.AlertDialog
import android.content.Context
import android.os.Build
import android.view.View
import android.view.WindowManager
import android.widget.*
import java.io.File
import java.util.Locale

object GaugeEditorDialog {

    @Volatile private var isOpen = false

    private val COLOR_NAMES = listOf(
        "Зелёный Scania (#7CFF00)", "Белый (#FFFFFF)", "Янтарный (#FFA000)",
        "Красный (#FF2A2A)", "Голубой (#3BC9DB)", "Оранжевый (#FF6D00)",
        "Жёлтый (#FFD600)", "Серый (#9E9E9E)"
    )
    private val COLOR_VALUES = intArrayOf(
        0xFF7CFF00.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFA000.toInt(),
        0xFFFF2A2A.toInt(), 0xFF3BC9DB.toInt(), 0xFFFF6D00.toInt(),
        0xFFFFD600.toInt(), 0xFF9E9E9E.toInt()
    )

    fun show(
        ctx: Context,
        cfg: GaugeConfig,
        fromOverlay: Boolean = false,
        onPickIconOn: (() -> Unit)? = null,
        onPickIconOff: (() -> Unit)? = null,
        onSaved: () -> Unit
    ) {
        if (isOpen) return
        isOpen = true

        val app = ctx.applicationContext as App
        val store = app.store
        val settings = app.settings

                val types = listOf(
            "numeric", "bar", "digital", "arc_graph",
            "accel", "steer", "lamp", "lamp_cluster", "gear",
            "truck", "pneumatic", "trip", "overweight",
            "incline", "fuel_acc"
        )
        val typeNames = listOf(
            "Шкала круглая (numeric)", "Барграф (bar)", "Сегментный + график (digital)",
            "Полукруглая шкала + график (arc_graph)", "Ускорения (accel)", "Руль и рыскание (steer)",
            "Лампа / индикатор (lamp)", "Блок индикаторов (lamp_cluster)", "Передачи КПП (gear)",
            "Весовой контроль (truck)", "Пневмосистема 3 контура (pneumatic)",
            "Трип-компьютер (trip)", "Превышение веса — гирька Kg (overweight)",
            "Индикатор уклона и высоты (incline)", "Учет расхода топлива (fuel_acc)"
        )


        fun signalsFor(type: String): List<SignalDef> {
            val all = store.all().filter { it.enabled }
            val isGear = { s: SignalDef -> s.id.startsWith("can.gear") }
            return when (type) {
                "lamp" -> all.filter {
                    it.bitLength > 0 || (it.unit.isEmpty() && !isGear(it)) ||
                    it.id == "can.fuel_level" || it.id == "can.coolant"
                }
                "numeric", "bar", "digital", "arc_graph" -> all.filter { it.bitLength <= 0 && (it.unit.isNotEmpty() || isGear(it)) }
                else -> emptyList()
            }
        }

        val iconList = listOf(
            "(авто)", "park_brake", "brake_fault", "brake_fluid_plain", "brake_pedal", "stop_warning",
            "cab_tilt", "seatbelt", "coolant_temp", "coolant_hot", "coolant_cold", "oil_pressure",
            "general_warning", "esp_stability", "lift_axle_trailer", "lift_axle_truck",
            "rear_fog", "diff_lock", "glow_plug", "check_engine", "low_fuel",
            "high_beam", "retarder", "retarder_brake", "steer_straight", "eco_roll_auto",
            "turn_left_truck", "turn_right_truck", "turn_left_trailer", "turn_right_trailer",
            "position_lights", "headlights", "drl", "reverse", "generic"
        )

        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 20, 40, 24)
            setBackgroundColor(0xFF1A1D24.toInt())
        }

        box.addView(Ui.text(ctx, "Тип прибора:", 12f, Ui.TEXT_DIM))
        val spType = Spinner(ctx).apply {
            adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_item, typeNames)
            setSelection(types.indexOf(cfg.gaugeType).coerceAtLeast(0))
        }
        box.addView(spType)

        val lblSig = Ui.text(ctx, "Сигнал:", 12f, Ui.TEXT_DIM)
        box.addView(lblSig)

        var currentSignals = signalsFor(cfg.gaugeType)
        val spinner = Spinner(ctx).apply {
            val names = currentSignals.map { "${it.title} (${it.id})" }.toTypedArray()
            adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_item, names)
            val curIdx = currentSignals.indexOfFirst { it.id == cfg.signalId }.coerceAtLeast(0)
            if (curIdx in currentSignals.indices) setSelection(curIdx)
        }
        box.addView(spinner)

        box.addView(Ui.text(ctx, "Название:", 12f, Ui.TEXT_DIM))
        val etTitle = Ui.edit(ctx, cfg.title)
        box.addView(etTitle)

        var lastAutoTitle = cfg.title
        fun syncAutoTitle(newTitle: String) {
            val cur = etTitle.text.toString().trim()
            if (cur.isEmpty() || cur == lastAutoTitle) {
                etTitle.setText(newTitle)
            }
            lastAutoTitle = newTitle
        }

        box.addView(Ui.text(ctx, "Основной цвет (цифры / дуга / шкала):", 12f, Ui.TEXT_DIM))
        val spAccent = Spinner(ctx).apply {
            adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_item, COLOR_NAMES)
            setSelection(COLOR_VALUES.indexOf(cfg.accentColor).let { if (it < 0) 0 else it })
        }
        box.addView(spAccent)

        box.addView(Ui.text(ctx, "Дополнительный цвет (стрелка / тревога / акцент):", 12f, Ui.TEXT_DIM))
        val spSecondary = Spinner(ctx).apply {
            adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_item, COLOR_NAMES)
            setSelection(COLOR_VALUES.indexOf(cfg.secondaryColor).let { if (it < 0) 3 else it })
        }
        box.addView(spSecondary)
        val lblWf = Ui.text(ctx, "Соотношение сторон плитки (ширина / высота):", 12f, Ui.TEXT_DIM)
        val etWf = Ui.editNumber(ctx, String.format(Locale.US, "%.2f", cfg.widthFactor))
        if (!cfg.isWidget) { box.addView(lblWf); box.addView(etWf) }

        val cbFlipH = CheckBox(ctx).apply { text = "Реверс влево↔вправо (flipH)"; isChecked = cfg.flipH; setTextColor(Ui.TEXT) }
        val cbFlipV = CheckBox(ctx).apply { text = "Реверс вперёд↔назад (flipV)"; isChecked = cfg.flipV; setTextColor(Ui.TEXT) }
        box.addView(cbFlipH); box.addView(cbFlipV)

        val lblMin = Ui.text(ctx, "Минимум шкалы / графика:", 12f, Ui.TEXT_DIM); box.addView(lblMin)
        val etMin = Ui.editNumber(ctx, cfg.minVal.toString()); box.addView(etMin)
        val lblMax = Ui.text(ctx, "Максимум шкалы / графика:", 12f, Ui.TEXT_DIM); box.addView(lblMax)
        val etMax = Ui.editNumber(ctx, cfg.maxVal.toString()); box.addView(etMax)

        val lblAlarmMin = Ui.text(ctx, "Нижний порог тревоги (пусто = выкл):", 12f, Ui.TEXT_DIM); box.addView(lblAlarmMin)
        val etAlarmMin = Ui.editNumber(ctx, if (cfg.alarmMin.isNaN()) "" else cfg.alarmMin.toString()); box.addView(etAlarmMin)
        val lblAlarmMax = Ui.text(ctx, "Верхний порог тревоги (пусто = выкл):", 12f, Ui.TEXT_DIM); box.addView(lblAlarmMax)
        val etAlarmMax = Ui.editNumber(ctx, if (cfg.alarmMax.isNaN()) "" else cfg.alarmMax.toString()); box.addView(etAlarmMax)

        val cbAutoScale = CheckBox(ctx).apply {
            text = "Авторасширение графика при выходе за границы"
            isChecked = cfg.graphAutoScale; setTextColor(Ui.TEXT)
        }
        box.addView(cbAutoScale)
        val cbShowGraph = CheckBox(ctx).apply {
            text = "Показывать график под индикатором"
            isChecked = cfg.showGraph; setTextColor(Ui.TEXT)
        }
        box.addView(cbShowGraph)

        val lblScale = Ui.text(ctx, "Множитель значения (например 0.001 для кг→т):", 12f, Ui.TEXT_DIM); box.addView(lblScale)
        val etScale = Ui.editNumber(ctx, cfg.displayScale.toString()); box.addView(etScale)
        val lblOffset = Ui.text(ctx, "Смещение значения:", 12f, Ui.TEXT_DIM); box.addView(lblOffset)
        val etOffset = Ui.editNumber(ctx, cfg.displayOffset.toString()); box.addView(etOffset)

        val convTypes = listOf("NONE", "FUEL_L100KM")
        val lblConv = Ui.text(ctx, "Режим расчёта:", 12f, Ui.TEXT_DIM); box.addView(lblConv)
        val spConv = Spinner(ctx).apply {
            adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_item, listOf("Обычный (множитель + смещение)", "Расход л/ч → л/100км"))
            setSelection(if (cfg.conversionType == "FUEL_L100KM") 1 else 0)
        }
        box.addView(spConv)

        val lblFuelSpd = Ui.text(ctx, "Скорость перехода с л/ч на л/100км (км/ч):", 12f, Ui.TEXT_DIM)
        val etFuelSpd = Ui.editNumber(ctx, settings.fuelSwitchSpeedKmh.toString())
        box.addView(lblFuelSpd); box.addView(etFuelSpd)

        val lblLampIcon = Ui.text(ctx, "Встроенная иконка:", 12f, Ui.TEXT_DIM); box.addView(lblLampIcon)
        val spLampIcon = Spinner(ctx).apply {
            adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_item, iconList)
            setSelection(if (cfg.lampIcon.isEmpty()) 0 else iconList.indexOf(cfg.lampIcon).coerceAtLeast(0))
        }
        box.addView(spLampIcon)
        val cbHideLabel = CheckBox(ctx).apply { text = "Скрыть подпись под лампой"; isChecked = cfg.hideLabel; setTextColor(Ui.TEXT) }
        box.addView(cbHideLabel)
        val cbTransparentBg = CheckBox(ctx).apply { text = "Без фона (прозрачная плитка)"; isChecked = cfg.transparentBg; setTextColor(Ui.GREEN) }
        box.addView(cbTransparentBg)
        val lblThresh = Ui.text(ctx, "Значение «включено»:", 12f, Ui.TEXT_DIM); box.addView(lblThresh)
        val etThresh = Ui.editNumber(ctx, cfg.lampOnValue.toString()); box.addView(etThresh)

        val lblCoolHot = Ui.text(ctx, "Порог перегрева ОЖ (°C, для термометра):", 12f, Ui.TEXT_DIM); box.addView(lblCoolHot)
        val etCoolHot = Ui.editNumber(ctx, cfg.coolantHotThr.toString()); box.addView(etCoolHot)
        val lblCoolCold = Ui.text(ctx, "Порог холодного мотора ОЖ (°C, для термометра):", 12f, Ui.TEXT_DIM); box.addView(lblCoolCold)
        val etCoolCold = Ui.editNumber(ctx, cfg.coolantColdThr.toString()); box.addView(etCoolCold)

        val lblClusterHdr = Ui.text(ctx, "Индикаторы в блоке (чередуются при активности):", 14f, Ui.GREEN); box.addView(lblClusterHdr)
        val lblClusterInt = Ui.text(ctx, "Интервал переключения ламп (сек):", 12f, Ui.TEXT_DIM); box.addView(lblClusterInt)
        val etClusterInt = Ui.editNumber(ctx, cfg.clusterIntervalSec.toString()); box.addView(etClusterInt)
        val selectedSet = cfg.clusterLampsRaw.split(',').map { it.trim() }.toSet()
        val clusterCbs = LampClusterView.AVAILABLE_LAMPS.map { (key, title) ->
            CheckBox(ctx).apply {
                text = title
                tag = key
                isChecked = key in selectedSet
                setTextColor(Ui.TEXT)
            }.also { box.addView(it) }
        }
                // --- Настройки индикатора уклона (incline) ---
        val lblIncHdr = Ui.text(ctx, "Параметры индикатора уклона", 14f, Ui.GREEN); box.addView(lblIncHdr)
        val lblIncWin = Ui.text(ctx, "Мерный отрезок расчета уклона (м, 10..300):", 12f, Ui.TEXT_DIM); box.addView(lblIncWin)
        val etIncWin = Ui.editNumber(ctx, cfg.inclineWindowM.toString()); box.addView(etIncWin)
        val lblIncAlarm = Ui.text(ctx, "Порог крутого уклона (градусы, тревожный круг):", 12f, Ui.TEXT_DIM); box.addView(lblIncAlarm)
        val etIncAlarm = Ui.editNumber(ctx, cfg.inclineAlarmDeg.toString()); box.addView(etIncAlarm)

        val incColorNames = listOf(
            "Светло-серый (#B0BEC5)", "Чёрный (#111111)", "Белый (#FFFFFF)",
            "Зелёный Scania (#7CFF00)", "Красный (#FF2A2A)", "Янтарный (#FFA000)", "Тёмно-серый (#4A4A4A)"
        )
        val incColorVals = intArrayOf(
            0xFFB0BEC5.toInt(), 0xFF111111.toInt(), 0xFFFFFFFF.toInt(),
            0xFF7CFF00.toInt(), 0xFFFF2A2A.toInt(), 0xFFFFA000.toInt(), 0xFF4A4A4A.toInt()
        )
        fun makeIncColorSpinner(curColor: Int, defIdx: Int) = Spinner(ctx).apply {
            adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_item, incColorNames)
            setSelection(incColorVals.indexOf(curColor).let { if (it < 0) defIdx else it })
        }

        val lblIncC1 = Ui.text(ctx, "Цвет круга:", 12f, Ui.TEXT_DIM); box.addView(lblIncC1)
        val spIncCircle = makeIncColorSpinner(cfg.inclineCircleColor, 0); box.addView(spIncCircle)
        val lblIncC2 = Ui.text(ctx, "Цвет грузовика и дороги на уклоне:", 12f, Ui.TEXT_DIM); box.addView(lblIncC2)
        val spIncTruck = makeIncColorSpinner(cfg.inclineTruckColor, 1); box.addView(spIncTruck)
        val lblIncC3 = Ui.text(ctx, "Цвет линии горизонта:", 12f, Ui.TEXT_DIM); box.addView(lblIncC3)
        val spIncHorizon = makeIncColorSpinner(cfg.inclineHorizonColor, 2); box.addView(spIncHorizon)
        val lblIncC4 = Ui.text(ctx, "Цвет текста углов:", 12f, Ui.TEXT_DIM); box.addView(lblIncC4)
        val spIncText = makeIncColorSpinner(cfg.inclineTextColor, 2); box.addView(spIncText)
        val lblIncC5 = Ui.text(ctx, "Цвет круга при превышении угла:", 12f, Ui.TEXT_DIM); box.addView(lblIncC5)
        val spIncAlarmCol = makeIncColorSpinner(cfg.inclineAlarmColor, 4); box.addView(spIncAlarmCol)

        // --- Настройки бухгалтерского учета топлива (fuel_acc) ---
        val lblAccHdr = Ui.text(ctx, "Нормы и коэффициенты списания топлива", 14f, Ui.GREEN); box.addView(lblAccHdr)
        val lblAccFuelCorr = Ui.text(ctx, "Коэффициент коррекции литров CAN:", 12f, Ui.TEXT_DIM); box.addView(lblAccFuelCorr)
        val etAccFuelCorr = Ui.editNumber(ctx, cfg.accFuelCorr.toString()); box.addView(etAccFuelCorr)
        val lblAccDistCorr = Ui.text(ctx, "Коэффициент коррекции пробега CAN:", 12f, Ui.TEXT_DIM); box.addView(lblAccDistCorr)
        val etAccDistCorr = Ui.editNumber(ctx, cfg.accDistCorr.toString()); box.addView(etAccDistCorr)
        val lblAccBase = Ui.text(ctx, "Базовая норма пустого (л/100км):", 12f, Ui.TEXT_DIM); box.addView(lblAccBase)
        val etAccBase = Ui.editNumber(ctx, cfg.accBaseL100.toString()); box.addView(etAccBase)
        val lblAccSur = Ui.text(ctx, "Надбавка на груз (л/100км):", 12f, Ui.TEXT_DIM); box.addView(lblAccSur)
        val etAccSur = Ui.editNumber(ctx, cfg.accSurchargeL100.toString()); box.addView(etAccSur)
        val lblAccTon = Ui.text(ctx, "Коэффициент на тонну груза:", 12f, Ui.TEXT_DIM); box.addView(lblAccTon)
        val etAccTon = Ui.editNumber(ctx, cfg.accTonCoeff.toString()); box.addView(etAccTon)

        val cbAccWinterCountry = CheckBox(ctx).apply {
            text = "Зимний коэффициент применяется в этой стране"
            isChecked = cfg.accWinterCountryEnabled; setTextColor(Ui.TEXT)
        }; box.addView(cbAccWinterCountry)
        val lblAccWinCoeff = Ui.text(ctx, "Зимний коэффициент (0.05 = +5%):", 12f, Ui.TEXT_DIM); box.addView(lblAccWinCoeff)
        val etAccWinCoeff = Ui.editNumber(ctx, cfg.accWinterCoeff.toString()); box.addView(etAccWinCoeff)
        val lblAccWinRange = Ui.text(ctx, "Даты зимнего периода (ДД.ММ-ДД.ММ):", 12f, Ui.TEXT_DIM); box.addView(lblAccWinRange)
        val etAccWinRange = Ui.edit(ctx, cfg.accWinterRange); box.addView(etAccWinRange)

        val cbAccHeater = CheckBox(ctx).apply {
            text = "Учитывать отопитель кабины в отопительный сезон"
            isChecked = cfg.accHeaterEnabled; setTextColor(Ui.TEXT)
        }; box.addView(cbAccHeater)
        val lblAccHeatNorm = Ui.text(ctx, "Норма отопителя (л/сутки):", 12f, Ui.TEXT_DIM); box.addView(lblAccHeatNorm)
        val etAccHeatNorm = Ui.editNumber(ctx, cfg.accHeaterLPerNight.toString()); box.addView(etAccHeatNorm)
        val lblAccHeatRange = Ui.text(ctx, "Даты отопительного сезона (ДД.ММ-ДД.ММ):", 12f, Ui.TEXT_DIM); box.addView(lblAccHeatRange)
        val etAccHeatRange = Ui.edit(ctx, cfg.accHeaterRange); box.addView(etAccHeatRange)

        val btnPickOn = Ui.button(ctx, "Выбрать PNG для ВКЛ") { onPickIconOn?.invoke() }
        val tvOn = Ui.text(ctx, "Файл ВКЛ: ${if (cfg.customIconOnPath.isEmpty()) "нет" else File(cfg.customIconOnPath).name}", 11f, Ui.TEXT_DIM)
        val btnPickOff = Ui.button(ctx, "Выбрать PNG для ВЫКЛ") { onPickIconOff?.invoke() }
        val tvOff = Ui.text(ctx, "Файл ВЫКЛ: ${if (cfg.customIconOffPath.isEmpty()) "нет" else File(cfg.customIconOffPath).name}", 11f, Ui.TEXT_DIM)
        val btnClearIcons = Ui.button(ctx, "Сбросить PNG-иконки") {
            cfg.customIconOnPath = ""; cfg.customIconOffPath = ""
            tvOn.text = "Файл ВКЛ: нет"; tvOff.text = "Файл ВЫКЛ: нет"
        }
        if (onPickIconOn != null) {
            box.addView(btnPickOn); box.addView(tvOn); box.addView(btnPickOff); box.addView(tvOff); box.addView(btnClearIcons)
        }

        val lblTank = Ui.text(ctx, "Количество баков (1 или 2):", 12f, Ui.TEXT_DIM); box.addView(lblTank)
        val etTank = Ui.editNumber(ctx, cfg.tankCount.toString()); box.addView(etTank)
        val lblThr1 = Ui.text(ctx, "Порог оси 1 (кг, 0 = выкл):", 12f, Ui.TEXT_DIM); box.addView(lblThr1)
        val etThr1 = Ui.editNumber(ctx, cfg.thr1.toString()); box.addView(etThr1)
        val lblThr2 = Ui.text(ctx, "Порог оси 2 (кг, 0 = выкл):", 12f, Ui.TEXT_DIM); box.addView(lblThr2)
        val etThr2 = Ui.editNumber(ctx, cfg.thr2.toString()); box.addView(etThr2)
        val lblThr3 = Ui.text(ctx, "Порог оси 3 (кг, 0 = выкл):", 12f, Ui.TEXT_DIM); box.addView(lblThr3)
        val etThr3 = Ui.editNumber(ctx, cfg.thr3.toString()); box.addView(etThr3)
        val lblThr23 = Ui.text(ctx, "Порог суммы осей 2+3 (кг, 0 = выкл):", 12f, Ui.TEXT_DIM); box.addView(lblThr23)
        val etThr23 = Ui.editNumber(ctx, cfg.thr23.toString()); box.addView(etThr23)

        val tripLabels = arrayOf(
            "Пройденное расстояние (км)", "Использованное топливо (л)",
            "Средняя скорость (с учётом остановок)", "Средняя скорость (без остановок)",
            "Топливо на холостом ходу (л)", "Время в движении и на ХХ (ЧЧ:ММ)",
            "Дата и время последнего сброса", "Средний расход топлива (л/100км)"
        )
        val tripCbs = Array(8) { idx ->
            CheckBox(ctx).apply {
                text = tripLabels[idx]
                isChecked = (cfg.tripFieldsMask and (1 shl idx)) != 0
                setTextColor(Ui.TEXT)
            }.also { box.addView(it) }
        }
        val cbTripConfirm = CheckBox(ctx).apply {
            text = "Подтверждать сброс трип-компьютера"
            isChecked = cfg.tripConfirmReset; setTextColor(Ui.GREEN)
        }
        box.addView(cbTripConfirm)

        val lblDec = Ui.text(ctx, "Знаков после запятой (0–4):", 12f, Ui.TEXT_DIM); box.addView(lblDec)
        val etDec = Ui.editNumber(ctx, cfg.decimals.toString()); box.addView(etDec)
        val lblUnit = Ui.text(ctx, "Единица отображения:", 12f, Ui.TEXT_DIM); box.addView(lblUnit)
        val etUnit = Ui.edit(ctx, cfg.displayUnit); box.addView(etUnit)

        val lblOvHdr = Ui.text(ctx, "Параметры виджета поверх окон", 15f, Ui.GREEN)
        val lblOvW = Ui.text(ctx, "Ширина виджета (px):", 12f, Ui.TEXT_DIM)
        val etOvW = Ui.editNumber(ctx, (if (cfg.overlayWidthPx > 0) cfg.overlayWidthPx else cfg.overlaySizePx).toString())
        val lblOvH = Ui.text(ctx, "Высота виджета (px):", 12f, Ui.TEXT_DIM)
        val etOvH = Ui.editNumber(ctx, cfg.overlaySizePx.toString())
        val lblOvA = Ui.text(ctx, "Непрозрачность (30..255):", 12f, Ui.TEXT_DIM)
        val etOvA = Ui.editNumber(ctx, cfg.overlayAlpha.toString())
        if (cfg.isWidget) {
            box.addView(lblOvHdr); box.addView(lblOvW); box.addView(etOvW)
            box.addView(lblOvH); box.addView(etOvH); box.addView(lblOvA); box.addView(etOvA)
        }

        fun updateVis(t: String) {
            val isScalar = t in listOf("numeric", "bar", "digital", "arc_graph")
            val isGraph = t in listOf("digital", "arc_graph")
            val isAlarmCapable = t in listOf("digital", "bar")
            val isLamp = t == "lamp"
            val isCluster = t == "lamp_cluster"
            val isAxleThresholds = t == "truck" || t == "overweight"
            val isTrip = t == "trip"
            val isSpecial = t in listOf("accel", "steer", "gear")

            lblSig.visibility = if (isScalar || isLamp) View.VISIBLE else View.GONE
            spinner.visibility = if (isScalar || isLamp) View.VISIBLE else View.GONE
            cbFlipH.visibility = if (isSpecial) View.VISIBLE else View.GONE
            cbFlipV.visibility = if (isSpecial) View.VISIBLE else View.GONE

            lblMin.visibility = if (isScalar) View.VISIBLE else View.GONE
            etMin.visibility = if (isScalar) View.VISIBLE else View.GONE
            lblMax.visibility = if (isScalar) View.VISIBLE else View.GONE
            etMax.visibility = if (isScalar) View.VISIBLE else View.GONE
            lblAlarmMin.visibility = if (isAlarmCapable) View.VISIBLE else View.GONE
            etAlarmMin.visibility = if (isAlarmCapable) View.VISIBLE else View.GONE
            lblAlarmMax.visibility = if (isAlarmCapable) View.VISIBLE else View.GONE
            etAlarmMax.visibility = if (isAlarmCapable) View.VISIBLE else View.GONE
            cbAutoScale.visibility = if (isGraph) View.VISIBLE else View.GONE
            cbShowGraph.visibility = if (t == "digital") View.VISIBLE else View.GONE
            lblScale.visibility = if (isScalar) View.VISIBLE else View.GONE
            etScale.visibility = if (isScalar) View.VISIBLE else View.GONE
            lblOffset.visibility = if (isScalar) View.VISIBLE else View.GONE
            etOffset.visibility = if (isScalar) View.VISIBLE else View.GONE
            lblConv.visibility = if (isScalar) View.VISIBLE else View.GONE
            spConv.visibility = if (isScalar) View.VISIBLE else View.GONE
            lblFuelSpd.visibility = if (isScalar) View.VISIBLE else View.GONE
            etFuelSpd.visibility = if (isScalar) View.VISIBLE else View.GONE
            lblDec.visibility = if (isScalar) View.VISIBLE else View.GONE
            etDec.visibility = if (isScalar) View.VISIBLE else View.GONE
            lblUnit.visibility = if (isScalar) View.VISIBLE else View.GONE
            etUnit.visibility = if (isScalar) View.VISIBLE else View.GONE

            val lv = if (isLamp) View.VISIBLE else View.GONE
            lblLampIcon.visibility = lv; spLampIcon.visibility = lv; cbHideLabel.visibility = lv
            lblThresh.visibility = lv; etThresh.visibility = lv
            btnPickOn.visibility = lv; tvOn.visibility = lv; btnPickOff.visibility = lv; tvOff.visibility = lv; btnClearIcons.visibility = lv

	    val isIncline = t == "incline"
	    val isFuelAcc = t == "fuel_acc"
	    cbTransparentBg.visibility = if (isLamp || isCluster || isIncline) View.VISIBLE else View.GONE

            val coolVis = if (isLamp || isCluster) View.VISIBLE else View.GONE
            lblCoolHot.visibility = coolVis; etCoolHot.visibility = coolVis
            lblCoolCold.visibility = coolVis; etCoolCold.visibility = coolVis

            val clv = if (isCluster) View.VISIBLE else View.GONE
            lblClusterHdr.visibility = clv; lblClusterInt.visibility = clv; etClusterInt.visibility = clv
            clusterCbs.forEach { it.visibility = clv }

            lblTank.visibility = if (t == "truck") View.VISIBLE else View.GONE
            etTank.visibility = if (t == "truck") View.VISIBLE else View.GONE
            val tv = if (isAxleThresholds) View.VISIBLE else View.GONE
            lblThr1.visibility = tv; etThr1.visibility = tv
            lblThr2.visibility = tv; etThr2.visibility = tv
            lblThr3.visibility = tv; etThr3.visibility = tv
            lblThr23.visibility = tv; etThr23.visibility = tv

            val trv = if (isTrip) View.VISIBLE else View.GONE
            tripCbs.forEach { it.visibility = trv }
            cbTripConfirm.visibility = trv
	    val iv = if (isIncline) View.VISIBLE else View.GONE
	    lblIncHdr.visibility = iv; lblIncWin.visibility = iv; etIncWin.visibility = iv
	    lblIncAlarm.visibility = iv; etIncAlarm.visibility = iv
	    lblIncC1.visibility = iv; spIncCircle.visibility = iv
	    lblIncC2.visibility = iv; spIncTruck.visibility = iv
	    lblIncC3.visibility = iv; spIncHorizon.visibility = iv
	    lblIncC4.visibility = iv; spIncText.visibility = iv
	    lblIncC5.visibility = iv; spIncAlarmCol.visibility = iv

	    val av = if (isFuelAcc) View.VISIBLE else View.GONE
	    lblAccHdr.visibility = av
	    lblAccFuelCorr.visibility = av; etAccFuelCorr.visibility = av
	    lblAccDistCorr.visibility = av; etAccDistCorr.visibility = av
	    lblAccBase.visibility = av; etAccBase.visibility = av
	    lblAccSur.visibility = av; etAccSur.visibility = av
	    lblAccTon.visibility = av; etAccTon.visibility = av
	    cbAccWinterCountry.visibility = av
	    lblAccWinCoeff.visibility = av; etAccWinCoeff.visibility = av
	    lblAccWinRange.visibility = av; etAccWinRange.visibility = av
	    cbAccHeater.visibility = av
	    lblAccHeatNorm.visibility = av; etAccHeatNorm.visibility = av
	    lblAccHeatRange.visibility = av; etAccHeatRange.visibility = av

        }
        updateVis(types[spType.selectedItemPosition])

        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val sel = currentSignals.getOrNull(pos) ?: return
                syncAutoTitle(sel.title)
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        spType.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val t = types[pos]
                updateVis(t)
                if (t in listOf("numeric", "bar", "digital", "arc_graph", "lamp")) {
                    currentSignals = signalsFor(t)
                    spinner.adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_item, currentSignals.map { "${it.title} (${it.id})" })
                    val idx = currentSignals.indexOfFirst { it.id == cfg.signalId }.coerceAtLeast(0)
                    if (idx in currentSignals.indices) {
                        spinner.setSelection(idx)
                        syncAutoTitle(currentSignals[idx].title)
                    }
                } else {
                    val specTitle = when (t) {
                        "accel" -> "Ускорения"
                        "steer" -> "Руль"
                        "gear" -> "Передачи"
                        "truck" -> "Весовой контроль"
                        "pneumatic" -> "Пневмосистема"
                        "trip" -> "Трип-компьютер"
                        "overweight" -> "Превышение веса"
                        "lamp_cluster" -> "Индикаторы"
			"incline" -> "Уклон"
			"fuel_acc" -> "Топливо (учет)"

                        else -> cfg.title
                    }
                    syncAutoTitle(specTitle)
                }
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        val dlg = AlertDialog.Builder(ctx, android.R.style.Theme_Material_Dialog_Alert)
.setTitle(if (cfg.isWidget) "Настройка виджета" else "Настройка прибора")
.setView(ScrollView(ctx).apply { addView(box) })
.setPositiveButton("Сохранить") { _, _ ->
val t = types[spType.selectedItemPosition]
cfg.gaugeType = t
val customTitle = etTitle.text.toString().trim()
if (t in listOf("numeric", "bar", "digital", "arc_graph", "lamp")) {
val sel = currentSignals.getOrNull(spinner.selectedItemPosition)
if (sel != null) {
cfg.signalId = sel.id
cfg.unit = sel.unit
cfg.title = customTitle.ifEmpty { sel.title }
}
} else {
cfg.title = customTitle.ifEmpty { cfg.title }
}
cfg.accentColor = COLOR_VALUES[spAccent.selectedItemPosition.coerceIn(COLOR_VALUES.indices)]
cfg.secondaryColor = COLOR_VALUES[spSecondary.selectedItemPosition.coerceIn(COLOR_VALUES.indices)]
if (!cfg.isWidget) {
val newWf = (etWf.text.toString().toFloatOrNull() ?: cfg.widthFactor).coerceIn(0.15f, 4.0f)
if (kotlin.math.abs(newWf - cfg.widthFactor) > 0.01f) cfg.widthFactor = newWf
}
cfg.minVal = etMin.text.toString().toFloatOrNull() ?: cfg.minVal
cfg.maxVal = etMax.text.toString().toFloatOrNull() ?: cfg.maxVal
cfg.alarmMin = etAlarmMin.text.toString().trim().toFloatOrNull() ?: Float.NaN
cfg.alarmMax = etAlarmMax.text.toString().trim().toFloatOrNull() ?: Float.NaN
cfg.graphAutoScale = cbAutoScale.isChecked
cfg.showGraph = cbShowGraph.isChecked
cfg.displayScale = etScale.text.toString().toFloatOrNull() ?: cfg.displayScale
cfg.displayOffset = etOffset.text.toString().toFloatOrNull() ?: cfg.displayOffset
cfg.conversionType = convTypes[spConv.selectedItemPosition.coerceIn(convTypes.indices)]
val sw = etFuelSpd.text.toString().toFloatOrNull()
if (sw != null && sw in 1f..80f) settings.fuelSwitchSpeedKmh = sw
cfg.decimals = (etDec.text.toString().toIntOrNull() ?: cfg.decimals).coerceIn(0, 4)
cfg.displayUnit = etUnit.text.toString()
cfg.flipH = cbFlipH.isChecked
cfg.flipV = cbFlipV.isChecked
cfg.transparentBg = cbTransparentBg.isChecked
cfg.coolantHotThr = etCoolHot.text.toString().toFloatOrNull() ?: cfg.coolantHotThr
cfg.coolantColdThr = etCoolCold.text.toString().toFloatOrNull() ?: cfg.coolantColdThr
if (t == "lamp") {
val ip = spLampIcon.selectedItemPosition
cfg.lampIcon = if (ip <= 0) "" else iconList[ip]
cfg.hideLabel = cbHideLabel.isChecked
cfg.lampOnValue = etThresh.text.toString().toFloatOrNull() ?: 1f
}
if (t == "lamp_cluster") {
cfg.clusterIntervalSec = (etClusterInt.text.toString().toFloatOrNull() ?: 2.0f).coerceIn(0.5f, 30f)
cfg.clusterLampsRaw = clusterCbs.filter { it.isChecked }.joinToString(",") { it.tag.toString() }
}
if (t == "truck" || t == "overweight") {
cfg.tankCount = (etTank.text.toString().toIntOrNull() ?: 2).coerceIn(1, 2)
cfg.thr1 = etThr1.text.toString().toFloatOrNull() ?: 0f
cfg.thr2 = etThr2.text.toString().toFloatOrNull() ?: 0f
cfg.thr3 = etThr3.text.toString().toFloatOrNull() ?: 0f
cfg.thr23 = etThr23.text.toString().toFloatOrNull() ?: 0f
}
                if (t == "incline") {
                    cfg.inclineWindowM = (etIncWin.text.toString().toFloatOrNull() ?: 30f).coerceIn(5f, 500f)
                    cfg.inclineAlarmDeg = (etIncAlarm.text.toString().toFloatOrNull() ?: 6f).coerceIn(0.5f, 30f)
                    cfg.inclineCircleColor = incColorVals[spIncCircle.selectedItemPosition.coerceIn(incColorVals.indices)]
                    cfg.inclineTruckColor = incColorVals[spIncTruck.selectedItemPosition.coerceIn(incColorVals.indices)]
                    cfg.inclineHorizonColor = incColorVals[spIncHorizon.selectedItemPosition.coerceIn(incColorVals.indices)]
                    cfg.inclineTextColor = incColorVals[spIncText.selectedItemPosition.coerceIn(incColorVals.indices)]
                    cfg.inclineAlarmColor = incColorVals[spIncAlarmCol.selectedItemPosition.coerceIn(incColorVals.indices)]
                    app.virtualEngine.slopeWindowMeters = cfg.inclineWindowM
                }
                if (t == "fuel_acc") {
                    cfg.accFuelCorr = (etAccFuelCorr.text.toString().toFloatOrNull() ?: 1.0f).coerceIn(0.5f, 2.0f)
                    cfg.accDistCorr = (etAccDistCorr.text.toString().toFloatOrNull() ?: 1.0f).coerceIn(0.5f, 2.0f)
                    cfg.accBaseL100 = (etAccBase.text.toString().toFloatOrNull() ?: 25.0f).coerceIn(5f, 100f)
                    cfg.accSurchargeL100 = (etAccSur.text.toString().toFloatOrNull() ?: 1.0f).coerceIn(0f, 50f)
                    cfg.accTonCoeff = (etAccTon.text.toString().toFloatOrNull() ?: 1.3f).coerceIn(0f, 10f)
                    cfg.accWinterCountryEnabled = cbAccWinterCountry.isChecked
                    cfg.accWinterCoeff = (etAccWinCoeff.text.toString().toFloatOrNull() ?: 0.05f).coerceIn(0f, 1f)
                    cfg.accWinterRange = etAccWinRange.text.toString().trim().ifEmpty { "01.11-31.03" }
                    cfg.accHeaterEnabled = cbAccHeater.isChecked
                    cfg.accHeaterLPerNight = (etAccHeatNorm.text.toString().toFloatOrNull() ?: 2.4f).coerceIn(0f, 50f)
                    cfg.accHeaterRange = etAccHeatRange.text.toString().trim().ifEmpty { "15.10-15.04" }
                }

if (t == "trip") {
var mask = 0
for (i in 0..7) if (tripCbs[i].isChecked) mask = mask or (1 shl i)
cfg.tripFieldsMask = mask
cfg.tripConfirmReset = cbTripConfirm.isChecked
}
if (cfg.isWidget) {
cfg.overlayEnabled = true
cfg.overlayWidthPx = (etOvW.text.toString().toIntOrNull() ?: 260).coerceIn(60, 1600)
cfg.overlaySizePx = (etOvH.text.toString().toIntOrNull() ?: 200).coerceIn(60, 1000)
cfg.overlayAlpha = (etOvA.text.toString().toIntOrNull() ?: 210).coerceIn(30, 255)
}
app.gaugeStore.upsert(cfg)
app.gaugeStore.save()
app.overlayManager.syncWidgets()
onSaved()
}
.setNeutralButton("Удалить") { _, _ ->
app.gaugeStore.remove(cfg.id)
app.overlayManager.syncWidgets()
onSaved()
}
.setNegativeButton("Отмена", null)
.create()
dlg.setOnDismissListener { isOpen = false }
if (fromOverlay) {
dlg.window?.setType(
if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
)
}
dlg.show()
}
}