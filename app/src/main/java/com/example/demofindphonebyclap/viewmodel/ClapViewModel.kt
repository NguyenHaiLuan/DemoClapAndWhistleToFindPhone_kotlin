package com.example.demofindphonebyclap.viewmodel

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel

class ClapViewModel : ViewModel() {
    private val _status = MutableLiveData<String>("Đang lắng nghe...")
    val status: LiveData<String> get() = _status

    fun updateStatus(newStatus: String) {
        _status.postValue(newStatus)
    }
}