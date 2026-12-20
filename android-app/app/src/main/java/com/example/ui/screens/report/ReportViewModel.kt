package com.example.ui.screens.report

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.repository.AnalysisRepository
import com.example.domain.model.AnalysisReport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class ReportViewModel(
    private val repository: AnalysisRepository
) : ViewModel() {

    private val _report = MutableStateFlow<AnalysisReport?>(null)
    val report: StateFlow<AnalysisReport?> = _report.asStateFlow()

    fun loadReport(reportId: String) {
        viewModelScope.launch {
            repository.getAnalysisById(reportId).collect {
                _report.value = it
            }
        }
    }
}
