package app.foodbridge

import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.text.method.DigitsKeyListener
import android.view.WindowManager
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.util.UUID

class MainActivity : ComponentActivity() {
    private val prefs by lazy { getSharedPreferences("card", MODE_PRIVATE) }
    private val permission = HealthPermission.getWritePermission(NutritionRecord::class)
    private var original: Meal? = null
    private var meal: Meal? = null
    private var cardId = UUID.randomUUID().toString()
    private var timestamp = 0L
    private var recordVersion = 0L
    private var saved = false
    private var busy = false
    private var message = ""
    private var pendingPermission: String? = null
    private var pendingImport: Intent? = null
    private var activeDialog: AlertDialog? = null

    private val request = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
        val requestedId = pendingPermission
        pendingPermission = null
        busy = false
        if (consumePendingImport()) {
            return@registerForActivityResult
        }
        if (requestedId == cardId && permission in granted) {
            save(false)
        } else {
            if (permission !in granted) message = "Для записи разреши FoodBridge записывать питание в настройках Health Connect."
            render()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        original = prefs.getString("original", null)?.let { runCatching { Meal.parse(it) }.getOrNull() }
        meal = original?.let { base ->
            runCatching { base.portion(prefs.getString("grams", null)?.toDoubleOrNull() ?: base.grams) }
                .getOrDefault(base)
        }
        cardId = prefs.getString("id", null) ?: cardId
        timestamp = prefs.getLong("time", 0)
        recordVersion = prefs.getLong("version", 0)
        saved = prefs.getBoolean("saved", false)
        if (saved && !prefs.contains("lastSavedMeal")) persist()
        pendingPermission = savedInstanceState?.getString("pending")
        busy = pendingPermission != null
        message = savedInstanceState?.getString("message").orEmpty()
        @Suppress("DEPRECATION")
        pendingImport = savedInstanceState?.getParcelable("queuedImport")
        if (!prefs.getBoolean("sampleMigrationDone", false)) {
            if (!saved && timestamp == 0L && meal == Meal.legacySample) setCard(null)
            prefs.edit().putBoolean("sampleMigrationDone", true).apply()
        }
        if (savedInstanceState == null) {
            acceptIntent(intent)
        } else if (busy || !consumePendingImport()) {
            render()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        acceptIntent(intent)
    }

    private fun acceptIntent(incoming: Intent) {
        if (incoming.action != Intent.ACTION_SEND && incoming.action != Intent.ACTION_VIEW) {
            render()
            return
        }
        if (busy) {
            pendingImport = incoming
            return
        }
        activeDialog?.dismiss()
        val text = if (incoming.action == Intent.ACTION_SEND)
            incoming.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() else incoming.dataString
        import(text)
    }

    private fun consumePendingImport(): Boolean {
        val incoming = pendingImport ?: return false
        pendingImport = null
        acceptIntent(incoming)
        return true
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pending", pendingPermission)
        outState.putString("message", message)
        outState.putParcelable("queuedImport", pendingImport)
        super.onSaveInstanceState(outState)
    }

    private fun persist() {
        val edit = prefs.edit().putString("original", original?.json()).putString("grams", meal?.grams?.toString())
            .putString("id", cardId).putLong("time", timestamp).putLong("version", recordVersion)
            .putBoolean("saved", saved)
        if (saved) {
            meal?.let { edit.putString("lastSavedMeal", it.json()).putLong("lastSavedTime", timestamp) }
        }
        edit.apply()
    }

    private fun setCard(value: Meal?) {
        original = value
        meal = value
        cardId = UUID.randomUUID().toString()
        timestamp = 0
        recordVersion = 0
        saved = false
        message = ""
        persist()
    }

    private fun import(text: String?) {
        val value = text?.let { runCatching { Meal.parse(it) }.getOrNull() }
        if (value == null) {
            setCard(null)
            message = if (text.isNullOrBlank()) "В буфере нет текста. Скопируй карточку FoodBridge из чата."
                else "Не удалось прочитать порцию. Скопируй JSON целиком, включая фигурные скобки."
        } else if (value != original || saved) {
            setCard(value)
        } else {
            message = ""
        }
        render()
    }

    private fun render() {
        setContentView(MealScreen(this, meal, saved, busy, message,
            paste = {
                val clip = getSystemService(ClipboardManager::class.java).primaryClip
                val item = if (clip != null && clip.itemCount > 0) clip.getItemAt(0) else null
                import(item?.text?.toString() ?: item?.uri?.takeIf { it.scheme == "foodbridge" }?.toString())
            }, resize = ::resize, submit = ::confirmSave, openHealth = ::openHealth))
    }

    private fun confirmSave() {
        val current = meal ?: return
        if (busy || saved || activeDialog?.isShowing == true) return
        val previous = prefs.getString("lastSavedMeal", null)?.let { runCatching { Meal.parse(it) }.getOrNull() }
        if (current != previous) {
            save(true)
            return
        }
        val lastTime = Instant.ofEpochMilli(prefs.getLong("lastSavedTime", 0)).atZone(ZoneId.systemDefault())
        val date = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
            .withLocale(Locale.forLanguageTag("ru-RU")).format(lastTime)
        val dialog = AlertDialog.Builder(this).setTitle("Такая порция уже записана")
            .setMessage("FoodBridge сохранил такую же порцию $date. Если она ещё не видна в Samsung Health, обнови его главный экран. Добавь ещё одну, только если съел новую порцию.")
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Добавить ещё одну") { _, _ -> save(true) }
            .create()
        activeDialog = dialog
        dialog.setOnDismissListener { activeDialog = null }
        dialog.show()
    }

    private fun resize() {
        val base = original ?: return
        val current = meal ?: return
        val input = EditText(this).apply {
            isSingleLine = true
            keyListener = DigitsKeyListener.getInstance("0123456789,.")
            setRawInputType(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
            setText(formatWeight(current.grams))
        }
        val dialog = AlertDialog.Builder(this).setTitle("Вес порции, г").setView(input)
            .setNegativeButton("Отмена", null).setPositiveButton("Применить", null).create()
        activeDialog = dialog
        dialog.setOnDismissListener { activeDialog = null }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        dialog.setOnShowListener {
            input.requestFocus()
            input.selectAll()
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val updated = runCatching { base.portion(input.text.toString().trim().replace(',', '.').toDouble()) }.getOrNull()
                if (updated == null) input.error = "Введи допустимый вес больше нуля" else {
                    if (updated != current && timestamp != 0L) recordVersion++
                    meal = updated
                    message = ""
                    persist()
                    dialog.dismiss()
                    render()
                }
            }
        }
        dialog.show()
    }

    private fun openHealth() {
        val next = if (Build.VERSION.SDK_INT < 34 && HealthConnectClient.getSdkStatus(this) ==
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED)
            Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.google.android.apps.healthdata"))
        else Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)
        if (runCatching { startActivity(next) }.isFailure) {
            message = "Открой настройки телефона и найди Health Connect."
            render()
        }
    }

    private fun save(ask: Boolean) {
        val record = meal ?: return
        if (busy || saved) return
        busy = true
        message = ""
        render()
        lifecycleScope.launch {
            try {
                when (HealthConnectClient.getSdkStatus(this@MainActivity)) {
                    HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> {
                        message = if (Build.VERSION.SDK_INT >= 34) "Обнови системный компонент Health Connect в настройках телефона."
                            else "Установи или обнови Health Connect. Открыть его можно кнопкой ниже."
                        return@launch
                    }
                    HealthConnectClient.SDK_AVAILABLE -> Unit
                    else -> { message = "Health Connect недоступен на этом устройстве или в этом профиле."; return@launch }
                }
                val client = HealthConnectClient.getOrCreate(this@MainActivity)
                if (permission !in client.permissionController.getGrantedPermissions()) {
                    if (ask) {
                        pendingPermission = cardId
                        request.launch(setOf(permission))
                    } else message = "Открой Health Connect и разреши запись питания."
                    return@launch
                }
                if (timestamp == 0L) {
                    timestamp = System.currentTimeMillis()
                    persist()
                }
                val end = Instant.ofEpochMilli(timestamp)
                val start = end.minusSeconds(1)
                val zone = ZoneId.systemDefault().rules
                val item = NutritionRecord(
                    startTime = start, endTime = end, startZoneOffset = zone.getOffset(start),
                    endZoneOffset = zone.getOffset(end),
                    name = record.name + " · " + formatWeight(record.grams) + " г",
                    energy = Energy.kilocalories(record.kcal), protein = Mass.grams(record.protein),
                    totalFat = Mass.grams(record.fat), totalCarbohydrate = Mass.grams(record.carbs),
                    metadata = Metadata.manualEntry(clientRecordId = cardId, clientRecordVersion = recordVersion)
                )
                client.insertRecords(listOf(item))
                saved = true
                persist()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                pendingPermission = null
                message = "Не удалось записать порцию. Проверь доступ к питанию в Health Connect и повтори."
            } finally {
                busy = pendingPermission != null
                if (!isDestroyed && (busy || !consumePendingImport())) render()
            }
        }
    }
}
