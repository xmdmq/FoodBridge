package app.foodbridge

import android.app.Activity
import android.os.Bundle
import android.widget.TextView

class PrivacyActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (24 * resources.displayMetrics.density).toInt()
        setContentView(TextView(this).apply {
            setPadding(pad, pad, pad, pad)
            textSize = 19f
            text = "Данные FoodBridge\n\nПриложение получает блюдо через «Поделиться», ссылку или по кнопке вставки. Последняя карточка хранится в закрытой памяти приложения.\n\nПосле вашего подтверждения FoodBridge передаёт название, вес порции в названии, калории и БЖУ в Health Connect. Единственное запрашиваемое разрешение — запись питания.\n\nУдалить записи и отозвать доступ можно в Health Connect. Очистка данных FoodBridge удаляет локальную карточку."
        })
    }
}
