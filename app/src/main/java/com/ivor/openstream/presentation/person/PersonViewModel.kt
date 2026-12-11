package com.ivor.openstream.presentation.person

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ivor.openstream.R
import com.ivor.openstream.data.remote.model.AnimeDto
import com.ivor.openstream.data.remote.model.PersonDto
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface PersonUiState {
    data object Loading : PersonUiState
    data class Success(val person: PersonDto, val credits: List<AnimeDto>) : PersonUiState
    data class Error(val message: String) : PersonUiState
}

@HiltViewModel
class PersonViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val personId: Int = checkNotNull(savedStateHandle["personId"])

    private val _uiState = MutableStateFlow<PersonUiState>(PersonUiState.Loading)
    val uiState: StateFlow<PersonUiState> = _uiState.asStateFlow()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            _uiState.value = PersonUiState.Loading
            _uiState.value = PersonUiState.Error(
                context.getString(R.string.details_could_not_load_person)
            )
        }
    }
}

/**
 * Everything they acted in or worked on, once per title, most popular first. Talk and news shows
 * are dropped: guest spots there crowd out the actual filmography.
 */
