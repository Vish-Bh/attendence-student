package com.collegespace.studentattendance

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class AppPreferences(context: Context) {
    private val values: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        "student_attendance_encrypted",
        MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    init {
        context.getSharedPreferences("student_attendance", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
    }

    var serverBaseUrl: String
        get() = values.getString(KEY_SERVER_URL, DEFAULT_SERVER_URL) ?: DEFAULT_SERVER_URL
        set(value) {
            values.edit().putString(KEY_SERVER_URL, value).apply()
        }

    var studentName: String
        get() = values.getString(KEY_STUDENT_NAME, "") ?: ""
        set(value) {
            values.edit().putString(KEY_STUDENT_NAME, value).apply()
        }

    var rollNumber: String
        get() = values.getString(KEY_ROLL_NUMBER, "") ?: ""
        set(value) {
            values.edit().putString(KEY_ROLL_NUMBER, value).apply()
        }

    var studentId: String
        get() = values.getString(KEY_STUDENT_ID, "") ?: ""
        set(value) = values.edit().putString(KEY_STUDENT_ID, value).apply()

    var bindingHash: String
        get() = values.getString(KEY_BINDING_HASH, "") ?: ""
        set(value) = values.edit().putString(KEY_BINDING_HASH, value).apply()

    var deviceStatus: String
        get() = values.getString(KEY_DEVICE_STATUS, "") ?: ""
        set(value) = values.edit().putString(KEY_DEVICE_STATUS, value).apply()

    fun clearEnrollment() {
        values.edit()
            .remove(KEY_STUDENT_ID)
            .remove(KEY_BINDING_HASH)
            .remove(KEY_DEVICE_STATUS)
            .remove(KEY_STUDENT_NAME)
            .remove(KEY_ROLL_NUMBER)
            .apply()
    }

    companion object {
        const val DEFAULT_SERVER_URL = ""
        private const val KEY_SERVER_URL = "server_base_url"
        private const val KEY_STUDENT_NAME = "student_name"
        private const val KEY_ROLL_NUMBER = "roll_number"
        private const val KEY_STUDENT_ID = "student_id"
        private const val KEY_BINDING_HASH = "binding_hash"
        private const val KEY_DEVICE_STATUS = "device_status"
    }
}
