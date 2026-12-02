package app.foodbridge

import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.text.NumberFormat
import java.util.Locale

internal fun formatAmount(value: Double): String =
    NumberFormat.getNumberInstance(Locale.forLanguageTag("ru-RU")).apply {
        maximumFractionDigits = 1
        isGroupingUsed = false
    }.format(value)

internal fun formatWeight(value: Double): String =
    java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString().replace('.', ',')

internal data class Meal(
    val name: String, val grams: Double, val kcal: Double,
    val protein: Double, val fat: Double, val carbs: Double
) {
    init {
        require(name.isNotBlank() && name.length <= 120 && name.none { it.isISOControl() })
        require(grams > 0 && grams <= 100000)
        require(kcal in 0.0..100000.0)
        require(listOf(protein, fat, carbs).all { it in 0.0..100000.0 })
    }

    fun portion(weight: Double): Meal {
        val factor = weight / grams
        return copy(grams = weight, kcal = kcal * factor, protein = protein * factor,
            fat = fat * factor, carbs = carbs * factor)
    }

    fun json(): String = JSONObject().put("name", name).put("grams", grams)
        .put("kcal", kcal).put("protein", protein).put("fat", fat).put("carbs", carbs).toString()

    companion object {
        val legacySample = Meal("Макароны с фаршем", 500.0, 886.0, 58.1, 26.6, 105.4)

        fun parse(input: String): Meal {
            require(input.length <= 32768)
            val text = input.trim()
            val obj = if (text.startsWith("foodbridge://", ignoreCase = true)) {
                val uri = URI(text)
                require(uri.host.equals("meal", true))
                val fields = JSONObject()
                for (pair in requireNotNull(uri.rawQuery).split('&')) {
                    val pieces = pair.split('=', limit = 2)
                    require(pieces.size == 2 && !fields.has(pieces[0]))
                    fields.put(pieces[0], URLDecoder.decode(pieces[1], "UTF-8"))
                }
                fields
            } else {
                // Android's share sheet may include prose or a Markdown fence around one card.
                val start = text.indexOf('{')
                val end = text.lastIndexOf('}')
                require(start >= 0 && end > start)
                val token = org.json.JSONTokener(text.substring(start, end + 1))
                val parsed = token.nextValue() as JSONObject
                require(token.nextClean() == 0.toChar())
                parsed
            }
            fun number(key: String) = obj.get(key).toString().replace(',', '.').toDouble()
            return Meal((obj.get("name") as String).trim(), number("grams"), number("kcal"),
                number("protein"), number("fat"), number("carbs"))
        }
    }
}
