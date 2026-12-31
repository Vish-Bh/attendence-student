package com.collegespace.studentattendance

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

data class ActiveSession(
    val id: String,
    val subject: String,
    val roomCode: String,
    val networkProfile: String,
    val startedAt: String,
    val plannedEndAt: String,
    val startWindowEnd: String,
    val endWindowStart: String,
)

data class AttendanceReceipt(val timestamp: String)
data class BeaconChallenge(
    val enabled: Boolean,
    val serviceUuid: String,
    val tokens: List<String>,
)
data class DeviceEnrollmentReceipt(
    val studentId: String,
    val rollNo: String,
    val name: String,
    val bindingHash: String,
    val status: String,
)
data class TimetableSlot(
    val id: String,
    val subjectCode: String,
    val subjectName: String,
    val subjectType: String,
    val teacherName: String,
    val roomName: String,
    val slotIndex: Int,
    val startTime: String,
    val endTime: String,
    val sessionType: String,
)
data class SubjectAttendanceSummary(
    val subjectId: String,
    val code: String,
    val name: String,
    val attended: Int,
    val total: Int,
    val percentage: Double,
    val below75: Boolean,
)


class AttendanceApi(baseUrl: String, private val context: Context) {
    private val baseUrl = baseUrl.trim().trimEnd('/')

    suspend fun ping() = withContext(Dispatchers.IO) {
        val response = request("/api/ping")
        if (!response.optBoolean("ok", false)) {
            throw IOException("The server responded, but did not confirm it is ready.")
        }
    }

    suspend fun enrollDevice(
        studentId: String,
        enrollToken: String,
        publicKey: String,
        model: String,
        attestationChain: List<String>,
    ): DeviceEnrollmentReceipt = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("studentId", studentId)
            .put("enrollToken", enrollToken)
            .put("publicKey", publicKey)
            .put("model", model)
            .put("attestationChain", org.json.JSONArray(attestationChain))
        val response = request("/api/devices/enroll-by-qr", "POST", body)
        DeviceEnrollmentReceipt(
            studentId = response.optString("studentId"),
            rollNo = response.optString("rollNo"),
            name = response.optString("name"),
            bindingHash = response.optString("bindingHash"),
            status = response.optString("status"),
        )
    }

    suspend fun getNonce(studentId: String, bindingHash: String): String =
        withContext(Dispatchers.IO) {
            val response = request(
                "/api/attendance/nonce?studentId=${java.net.URLEncoder.encode(studentId, "UTF-8")}" +
                    "&bindingHash=${java.net.URLEncoder.encode(bindingHash, "UTF-8")}",
            )
            response.optString("nonce")
        }

    suspend fun submitCheckpoint(
        sessionId: String,
        studentId: String,
        bindingHash: String,
        nonce: String,
        checkpoint: String,
        signature: String,
        beaconToken: String?,
    ): AttendanceReceipt = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("sessionId", sessionId)
            .put("studentId", studentId)
            .put("bindingHash", bindingHash)
            .put("nonce", nonce)
            .put("signature", signature)
        if (beaconToken != null) body.put("beaconToken", beaconToken)
        val response = request("/api/attendance/${checkpoint.lowercase()}", "POST", body)
        AttendanceReceipt(response.optString("timestamp"))
    }

    suspend fun submitBackupPin(
        sessionId: String,
        studentId: String,
        pin: String,
    ): AttendanceReceipt = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("sessionId", sessionId)
            .put("studentId", studentId)
            .put("pin", pin)
        val response = request("/api/attendance/mark", "POST", body)
        AttendanceReceipt(response.optString("timestamp"))
    }

    suspend fun getBeaconChallenge(
        sessionId: String,
        studentId: String,
        bindingHash: String,
    ): BeaconChallenge = withContext(Dispatchers.IO) {
        val response = request(
            "/api/attendance/beacon-token?sessionId=${java.net.URLEncoder.encode(sessionId, "UTF-8")}" +
                "&studentId=${java.net.URLEncoder.encode(studentId, "UTF-8")}" +
                "&bindingHash=${java.net.URLEncoder.encode(bindingHash, "UTF-8")}",
        )
        val tokens = response.optJSONArray("tokens")
        BeaconChallenge(
            enabled = response.optBoolean("enabled", false),
            serviceUuid = response.optString("serviceUuid"),
            tokens = (0 until (tokens?.length() ?: 0)).mapNotNull { tokens?.optString(it) },
        )
    }

    suspend fun getActiveSession(studentId: String, bindingHash: String): ActiveSession? = withContext(Dispatchers.IO) {
        val response = request(
            "/api/attendance/active-session?studentId=${java.net.URLEncoder.encode(studentId, "UTF-8")}" +
                "&bindingHash=${java.net.URLEncoder.encode(bindingHash, "UTF-8")}",
        )
        if (!response.optBoolean("active", false)) return@withContext null

        val session = response.optJSONObject("session")
            ?: throw IOException("The server returned an invalid active-session response.")
        ActiveSession(
            id = session.optString("id"),
            subject = session.optString("subject", "Class session"),
            roomCode = session.optString("roomCode"),
            networkProfile = session.optString("networkProfile"),
            startedAt = session.optString("startedAt"),
            plannedEndAt = session.optString("plannedEndAt"),
            startWindowEnd = session.optString("startWindowEnd"),
            endWindowStart = session.optString("endWindowStart"),
        ).also {
            if (it.id.isBlank()) throw IOException("The active session is missing its ID.")
        }
    }

    suspend fun getStudentTimetable(
        studentId: String,
        bindingHash: String,
        date: String,
    ): List<TimetableSlot> = withContext(Dispatchers.IO) {
        val response = request(
            "/api/student/timetable?studentId=${java.net.URLEncoder.encode(studentId, "UTF-8")}" +
                "&bindingHash=${java.net.URLEncoder.encode(bindingHash, "UTF-8")}" +
                "&date=${java.net.URLEncoder.encode(date, "UTF-8")}",
        )
        val slots = response.optJSONArray("slots")
        (0 until (slots?.length() ?: 0)).mapNotNull { index ->
            val slot = slots?.optJSONObject(index) ?: return@mapNotNull null
            TimetableSlot(
                id = slot.optString("id"),
                subjectCode = slot.optString("subjectCode"),
                subjectName = slot.optString("subjectName"),
                subjectType = slot.optString("subjectType"),
                teacherName = slot.optString("teacherName"),
                roomName = slot.optString("roomName"),
                slotIndex = slot.optInt("slotIndex"),
                startTime = slot.optString("startTime"),
                endTime = slot.optString("endTime"),
                sessionType = slot.optString("sessionType"),
            )
        }
    }

    suspend fun getSubjectAttendance(
        studentId: String,
        bindingHash: String,
    ): List<SubjectAttendanceSummary> = withContext(Dispatchers.IO) {
        val response = request(
            "/api/student/subject-attendance?studentId=${java.net.URLEncoder.encode(studentId, "UTF-8")}" +
                "&bindingHash=${java.net.URLEncoder.encode(bindingHash, "UTF-8")}",
        )
        val subjects = response.optJSONArray("subjects")
        (0 until (subjects?.length() ?: 0)).mapNotNull { index ->
            val subject = subjects?.optJSONObject(index) ?: return@mapNotNull null
            SubjectAttendanceSummary(
                subjectId = subject.optString("subjectId"),
                code = subject.optString("code"),
                name = subject.optString("name"),
                attended = subject.optInt("attended"),
                total = subject.optInt("total"),
                percentage = subject.optDouble("percentage"),
                below75 = subject.optBoolean("below75"),
            )
        }
    }

    private suspend fun request(path: String, method: String = "GET", body: JSONObject? = null): JSONObject =
        processNetworkMutex.withLock {
        if (!baseUrl.startsWith("http://") && !baseUrl.startsWith("https://")) {
            throw IOException("Enter a server address beginning with http:// or https://.")
        }

        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = connectivityManager.activeNetwork
            ?: throw IOException("Connect to the classroom Wi-Fi before using attendance.")
        val capabilities = connectivityManager.getNetworkCapabilities(network)
        if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true) {
            throw IOException("Attendance requests must use the classroom Wi-Fi network.")
        }
        if (!connectivityManager.bindProcessToNetwork(network)) {
            throw IOException("Could not route attendance traffic through the classroom Wi-Fi.")
        }
        var connection: HttpURLConnection? = null
        try {
            val activeConnection = (URL("$baseUrl$path").openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
            }
            connection = activeConnection
            if (body != null) {
                activeConnection.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(body.toString()) }
            }

            val statusCode = activeConnection.responseCode
            val stream = if (statusCode in 200..299) activeConnection.inputStream else activeConnection.errorStream
            val responseText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (statusCode in 200..299 && responseText.isBlank()) {
                throw IOException("The server returned an empty response.")
            }
            val payload = try {
                JSONObject(responseText)
            } catch (_: JSONException) {
                if (statusCode in 200..299) {
                    throw IOException("The server returned an unreadable response.")
                }
                JSONObject()
            }

            if (statusCode !in 200..299) {
                throw AttendanceApiException(statusCode, payload.optString("code"), payload.optString("error").ifBlank {
                    "The server returned error $statusCode."
                })
            }
            payload
        } catch (_: SocketTimeoutException) {
            throw IOException("The server took too long to respond. Check the connection and try again.")
        } finally {
            connection?.disconnect()
            connectivityManager.bindProcessToNetwork(null)
        }
    }

    companion object {
        private val processNetworkMutex = Mutex()
        private const val CONNECT_TIMEOUT_MS = 5_000
        private const val READ_TIMEOUT_MS = 7_000
    }
}

class AttendanceApiException(
    val statusCode: Int,
    val code: String,
    override val message: String,
) : IOException(message)
