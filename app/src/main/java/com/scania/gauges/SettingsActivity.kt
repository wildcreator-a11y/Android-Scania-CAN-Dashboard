package com.scania.gauges

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.content.FileProvider

class SettingsActivity : Activity() {
    private companion object { const val REQ_IMPORT_BACKUP = 2001 }

    private val app: App get() = application as App
    private var rootView: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }
        root.addView(Ui.text(this, "Настройки", 22f, Ui.TEXT))
        root.addView(Ui.button(this, "Устройства (USB / CAN)") {
            startActivity(Intent(this, DeviceSettingsActivity::class.java))
        })
        root.addView(Ui.button(this, "Данные и датчики") {
            startActivity(Intent(this, DataSettingsActivity::class.java))
        })
        root.addView(Ui.button(this, "Экран и внешний вид") {
            startActivity(Intent(this, ScreenSettingsActivity::class.java))
        })
        root.addView(Ui.button(this, "Ошибки (DM1 / DM2)") {
            startActivity(Intent(this, DtcActivity::class.java))
        })
        root.addView(Ui.button(this, "CAN консоль и монитор TTS (18FD7D17)") {
            startActivity(Intent(this, CanConsoleActivity::class.java))
        })
        root.addView(Ui.button(this, "Сырые данные и DBC") {
            startActivity(Intent(this, RawDataActivity::class.java))
        })

        root.addView(Ui.text(this, "Виджеты, автостарт и перенос настроек", 18f, Ui.GREEN))
        root.addView(Ui.button(this, "Разрешить виджеты поверх других окон") {
            if (!app.overlayManager.canDrawOverlays()) {
                val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                startActivity(intent)
            } else {
                Toast.makeText(this, "Разрешение уже выдано", Toast.LENGTH_SHORT).show()
            }
        })

        val cbEye = CheckBox(this).apply {
            text = "Показывать плавающую кнопку «Глаз» (скрыть/показать все виджеты)"
            isChecked = app.settings.eyeWidgetEnabled
            setTextColor(Ui.TEXT)
            setOnCheckedChangeListener { _, checked ->
                app.settings.eyeWidgetEnabled = checked
                app.overlayManager.syncWidgets()
            }
        }
        root.addView(cbEye)

        val cbAutoBoot = CheckBox(this).apply {
            text = "Автозапуск фонового сбора CAN и виджетов при включении магнитолы"
            isChecked = app.settings.autoStartOnBoot
            setTextColor(Ui.TEXT)
            setOnCheckedChangeListener { _, checked ->
                app.settings.autoStartOnBoot = checked
            }
        }
        root.addView(cbAutoBoot)

        val cbAutoUi = CheckBox(this).apply {
            text = "Открывать экран приборов автоматически при старте магнитолы"
            isChecked = app.settings.autoOpenUiOnBoot
            setTextColor(Ui.TEXT)
            setOnCheckedChangeListener { _, checked ->
                app.settings.autoOpenUiOnBoot = checked
            }
        }
        root.addView(cbAutoUi)

        val backupRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        backupRow.addView(Ui.accentButton(this, "Сохранить бэкап") {
            try {
                val f = BackupManager.exportAll(app)
                Toast.makeText(this, "Сохранено:\n${f.absolutePath}", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Ошибка: ${e.message}", Toast.LENGTH_LONG).show()
            }
        })
        backupRow.addView(Ui.accentButton(this, "Загрузить бэкап") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            startActivityForResult(intent, REQ_IMPORT_BACKUP)
        })
        backupRow.addView(Ui.button(this, "Отправить файл") {
            val f = BackupManager.backupFile(app)
            if (!f.exists()) BackupManager.exportAll(app)
            val uri = FileProvider.getUriForFile(this, "com.scania.gauges.fileprovider", f)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "Поделиться настройками"))
        })
        root.addView(backupRow)

        rootView = Ui.scroll(this, app.settings.backgroundStyle, root)
        setContentView(rootView)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_IMPORT_BACKUP && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try {
                val text = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: return
                if (BackupManager.importFromString(app, text)) {
                    Toast.makeText(this, "Настройки успешно восстановлены!", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this, "Неверный формат файла бэкапа", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                Toast.makeText(this, "Ошибка чтения: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        rootView?.background = Ui.background(this, app.settings.backgroundStyle)
    }
}
