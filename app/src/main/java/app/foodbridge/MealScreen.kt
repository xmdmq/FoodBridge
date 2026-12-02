package app.foodbridge

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import kotlin.math.roundToInt

internal class MealScreen(
    context: Context, meal: Meal?, saved: Boolean, private val busy: Boolean, message: String,
    paste: () -> Unit, resize: () -> Unit, submit: () -> Unit,
    openHealth: () -> Unit
) : ScrollView(context) {
    private val ink = "#EEF5EB"
    private val muted = "#B1C4B8"
    private val green = "#B8EDA4"
    private val paper = "#192A23"
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
    private fun panel(color: String, radius: Int) = GradientDrawable().apply {
        setColor(Color.parseColor(color))
        cornerRadius = dp(radius).toFloat()
    }
    private fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private fun LinearLayout.padding(h: Int, v: Int) = setPadding(dp(h), dp(v), dp(h), dp(v))
    private fun LinearLayout.line(view: View, gap: Int = 0) {
        addView(view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(gap) })
    }
    private fun label(value: String, size: Int, color: String = ink, bold: Boolean = false) =
        TextView(context).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(Color.parseColor(color))
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            includeFontPadding = false
        }
    private fun action(title: String, fill: String, color: String, listener: () -> Unit) =
        Button(context).apply {
            text = title
            textSize = 16f
            isAllCaps = false
            minHeight = dp(52)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x337F9988), panel(fill, 16), null)
            setTextColor(Color.parseColor(color))
            setOnClickListener { listener() }
            isEnabled = !busy
            alpha = if (busy) 0.65f else 1f
        }

    init {
        isFillViewport = true
        setBackgroundColor(Color.parseColor("#101A17"))
        val page = column().apply { padding(20, 20) }
        addView(page)
        val brand = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        brand.addView(ImageView(context).apply { setImageResource(R.drawable.ic_foodbridge) },
            LinearLayout.LayoutParams(dp(36), dp(36)))
        brand.addView(label("FoodBridge", 24, ink, true), LinearLayout.LayoutParams(-2,-2).apply { leftMargin = dp(10) })
        page.line(brand)
        page.line(label(if (saved) "Записано в Health Connect" else "Новая запись питания", 15, muted), 24)
        if (meal != null) {
            val card = column().apply { background = panel(paper, 24); padding(20, 21) }
            page.line(card, 10)
            card.line(label(meal.name, 28, ink, true))
            card.line(label("Порция · " + formatWeight(meal.grams) + " г", 17, muted), 6)
            val energy = LinearLayout(context).apply { gravity = Gravity.BOTTOM }
            energy.addView(label(formatAmount(meal.kcal), 48, green, true))
            energy.addView(label(" ккал", 19, green))
            card.line(energy, 20)
            card.addView(View(context).apply { setBackgroundColor(Color.parseColor("#35483E")) },
                LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(16); bottomMargin = dp(16) })
            val macros = LinearLayout(context)
            val items = listOf(Triple("Белки", meal.protein, "#B8EDA4"),
                Triple("Жиры", meal.fat, "#F2CE91"), Triple("Углеводы", meal.carbs, "#A9D5E9"))
            for ((title, amount, tint) in items) {
                val cell = column()
                cell.line(label(title, 13, tint))
                cell.line(label(formatAmount(amount) + " г", 17, ink, true), 4)
                macros.addView(cell, LinearLayout.LayoutParams(0,-2,1f))
            }
            card.line(macros)
            if (!saved) card.line(action("Изменить вес порции", "#293F32", ink, resize), 18)
            if (!saved) {
                val title = if (busy) "Записываем…" else "Записать ${formatWeight(meal.grams)} г в Health Connect"
                page.line(action(title, green, "#17271B", submit), 18)
            }
        } else if (message.isBlank()) {
            page.line(label("Скопируй карточку FoodBridge из чата или отправь её сюда через «Поделиться».", 18), 14)
        }
        val status = if (saved && message.isBlank())
            "Samsung Health может показать запись позже. Повторно отправлять её не нужно."
        else message
        if (status.isNotBlank()) page.line(label(status, 16, if (saved) green else "#EAD6AB").apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }, 16)
        page.line(action("Вставить из буфера", if (meal == null) green else "#26392F",
            if (meal == null) "#17271B" else ink, paste), 12)
        page.line(action("Открыть Health Connect", "#101A17", muted, openHealth), 8)
    }
}
