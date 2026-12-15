package vn.nhom2.lokap.data.city

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Công tắc "Gợi ý địa danh" trong Cài đặt (chỉ trên máy, mặc định bật). */
interface CityPrefs {
    val suggestPlaces: StateFlow<Boolean>
    fun setSuggestPlaces(enabled: Boolean)
}

@Singleton
class SharedCityPrefs @Inject constructor(@ApplicationContext context: Context) : CityPrefs {
    private val prefs = context.getSharedPreferences("city_prefs", Context.MODE_PRIVATE)
    private val _suggestPlaces = MutableStateFlow(prefs.getBoolean(KEY_SUGGEST, true))
    override val suggestPlaces: StateFlow<Boolean> = _suggestPlaces.asStateFlow()

    override fun setSuggestPlaces(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SUGGEST, enabled).apply()
        _suggestPlaces.value = enabled
    }

    private companion object {
        const val KEY_SUGGEST = "suggest_places"
    }
}

/** Địa danh đã bỏ qua trên thẻ gợi ý: ẩn tới khi tắt hẳn app (ca A02: chụp lại không hiện lại). */
@Singleton
class SuggestionSession @Inject constructor() {
    private val _dismissed = MutableStateFlow<Set<String>>(emptySet())
    val dismissed: StateFlow<Set<String>> = _dismissed.asStateFlow()

    fun dismiss(ids: Collection<String>) {
        _dismissed.value = _dismissed.value + ids
    }
}
