package com.voxleaf.reader.core.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voxleaf.reader.BuildConfig
import com.voxleaf.reader.billing.ProStore
import com.voxleaf.reader.domain.repository.BookRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn

/** Free listening left today. Null when this build has no limit or Pro has lifted it. */
@HiltViewModel
class ListeningAllowanceViewModel @Inject constructor(
    bookRepository: BookRepository,
    proStore: ProStore
) : ViewModel() {
    val minutesLeft: StateFlow<Int?> = if (BuildConfig.DAILY_LISTEN_LIMIT_SECONDS <= 0) {
        flowOf(null)
    } else {
        combine(bookRepository.getListeningDays(), proStore.isPro) { days, isPro ->
            if (isPro) null else {
                val today = days.firstOrNull { it.date == LocalDate.now() }?.seconds ?: 0
                minutesLeft(BuildConfig.DAILY_LISTEN_LIMIT_SECONDS, today)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
}

/** Rounded up, so "1m left" shows until the last second and "0m left" only once the limit is reached. */
internal fun minutesLeft(limitSeconds: Int, listenedSeconds: Int): Int =
    ((limitSeconds - listenedSeconds).coerceAtLeast(0) + 59) / 60
