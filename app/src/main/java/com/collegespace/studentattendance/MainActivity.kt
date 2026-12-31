package com.collegespace.studentattendance

import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import org.json.JSONObject

private val Ink = Color(0xFF202A3A)
private val Muted = Color(0xFF7F8999)
private val Purple = Color(0xFF6258E8)
private val Canvas = Color(0xFFF5F6FA)
private val Green = Color(0xFF18865F)
private val Red = Color(0xFFB63F4C)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val preferences = AppPreferences(this)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Purple,
                    onPrimary = Color.White,
                    background = Canvas,
                    surface = Color.White,
                    onSurface = Ink,
                    error = Red
                )
            ) {
                StudentAttendanceApp(preferences)
            }
        }
    }
}

private enum class AppScreen { SERVER_SETUP, ONBOARDING, CHECK_IN }
private enum class ConnectionState { NOT_TESTED, CONNECTED, DISCONNECTED }

@Composable
private fun StudentAttendanceApp(preferences: AppPreferences) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var screen by rememberSaveable { mutableStateOf(AppScreen.SERVER_SETUP) }
    var serverUrl by rememberSaveable { mutableStateOf(preferences.serverBaseUrl) }
    var connectionState by rememberSaveable { mutableStateOf(ConnectionState.NOT_TESTED) }
    var connectionMessage by rememberSaveable { mutableStateOf("") }
    var isTestingConnection by remember { mutableStateOf(false) }

    var activeSession by remember { mutableStateOf<ActiveSession?>(null) }
    var currentTimeMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    var isLoadingSession by remember { mutableStateOf(false) }
    var sessionMessage by remember { mutableStateOf("") }
    var studentName by rememberSaveable { mutableStateOf(preferences.studentName) }
    var rollNumber by rememberSaveable { mutableStateOf(preferences.rollNumber) }
    var isMarkingAttendance by remember { mutableStateOf(false) }
    var attendanceMessage by remember { mutableStateOf("") }
    var attendanceSucceeded by remember { mutableStateOf(false) }
    var timetableSlots by remember { mutableStateOf<List<TimetableSlot>>(emptyList()) }
    var subjectAttendance by remember { mutableStateOf<List<SubjectAttendanceSummary>>(emptyList()) }
    var qrPayload by rememberSaveable { mutableStateOf("") }
    var isEnrolling by remember { mutableStateOf(false) }
    var enrollmentMessage by remember { mutableStateOf("") }
    var enrollmentSucceeded by remember { mutableStateOf(preferences.bindingHash.isNotBlank()) }

    val api = remember(serverUrl, context) { AttendanceApi(serverUrl, context) }

    LaunchedEffect(activeSession?.id) {
        while (activeSession != null) {
            currentTimeMillis = System.currentTimeMillis()
            delay(1_000)
        }
    }

    fun clearLocalDeviceCredentials() {
        try {
            DeviceEnrollment.clearKeyPair()
        } finally {
            preferences.clearEnrollment()
            studentName = ""
            rollNumber = ""
            enrollmentSucceeded = false
            screen = AppScreen.ONBOARDING
            attendanceMessage = ""
            enrollmentMessage = "Device credentials were cleared. Ask an administrator to issue a new QR."
        }
    }

    fun refreshSession() {
        scope.launch {
            isLoadingSession = true
            sessionMessage = ""
            try {
                activeSession = if (preferences.studentId.isBlank() || preferences.bindingHash.isBlank()) {
                    null
                } else {
                    api.getActiveSession(preferences.studentId, preferences.bindingHash)
                }
                if (preferences.studentId.isNotBlank() && preferences.bindingHash.isNotBlank()) {
                    val today = LocalDate.now().toString()
                    timetableSlots = api.getStudentTimetable(
                        preferences.studentId,
                        preferences.bindingHash,
                        today,
                    )
                    subjectAttendance = api.getSubjectAttendance(
                        preferences.studentId,
                        preferences.bindingHash,
                    )
                }
                connectionState = ConnectionState.CONNECTED
                if (activeSession == null) {
                    sessionMessage = "There is no active attendance session right now."
                }
            } catch (error: Exception) {
                if (error is AttendanceApiException &&
                    (error.code == "HASH_MISMATCH" || error.code == "DEVICE_REVOKED")
                ) {
                    clearLocalDeviceCredentials()
                }
                connectionState = ConnectionState.DISCONNECTED
                activeSession = null
                sessionMessage = error.message ?: "Could not load the active session."
            } finally {
                isLoadingSession = false
            }
        }
    }

    BackHandler(enabled = screen != AppScreen.SERVER_SETUP) {
        screen = if (screen == AppScreen.CHECK_IN) AppScreen.ONBOARDING else AppScreen.SERVER_SETUP
    }

    LaunchedEffect(screen, api) {
        if (screen == AppScreen.CHECK_IN) {
            refreshSession()
        }
    }

    Scaffold(containerColor = Canvas) { scaffoldPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(scaffoldPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(17.dp)
        ) {
            Header(
                screen = screen,
                connected = connectionState == ConnectionState.CONNECTED,
                onBack = { screen = AppScreen.SERVER_SETUP }
            )

            if (screen == AppScreen.SERVER_SETUP) {
                SetupScreen(
                    serverUrl = serverUrl,
                    onServerUrlChange = {
                        serverUrl = it
                        connectionState = ConnectionState.NOT_TESTED
                        connectionMessage = ""
                    },
                    connectionState = connectionState,
                    connectionMessage = connectionMessage,
                    isTesting = isTestingConnection,
                    onTestConnection = {
                        val normalizedUrl = serverUrl.trim().trimEnd('/')
                        if (!normalizedUrl.startsWith("http://") && !normalizedUrl.startsWith("https://")) {
                            connectionState = ConnectionState.DISCONNECTED
                            connectionMessage = "Enter a URL beginning with http:// or https://."
                        } else {
                            serverUrl = normalizedUrl
                            preferences.serverBaseUrl = normalizedUrl
                            scope.launch {
                                isTestingConnection = true
                                connectionState = ConnectionState.NOT_TESTED
                                connectionMessage = ""
                                try {
                                    AttendanceApi(normalizedUrl, context).ping()
                                    connectionState = ConnectionState.CONNECTED
                                    connectionMessage = "Server is reachable and ready."
                                } catch (error: Exception) {
                                    connectionState = ConnectionState.DISCONNECTED
                                    connectionMessage = error.message
                                        ?: "Could not reach the server. Check the URL and network."
                                } finally {
                                    isTestingConnection = false
                                }
                            }
                        }
                    },
                    onContinue = {
                        screen = if (preferences.bindingHash.isBlank()) AppScreen.ONBOARDING else AppScreen.CHECK_IN
                    }
                )
            } else if (screen == AppScreen.ONBOARDING) {
                val qrLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
                    qrPayload = result.contents.orEmpty()
                }
                OnboardingScreen(
                    qrPayload = qrPayload,
                    onQrPayloadChange = { qrPayload = it },
                    onScanQr = {
                        val options = ScanOptions()
                            .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            .setPrompt("Scan the student onboarding QR")
                            .setBeepEnabled(true)
                            .setOrientationLocked(true)
                        qrLauncher.launch(options)
                    },
                    isEnrolling = isEnrolling,
                    enrollmentMessage = enrollmentMessage,
                    enrollmentSucceeded = enrollmentSucceeded,
                    onEnroll = {
                        scope.launch {
                            isEnrolling = true
                            enrollmentMessage = ""
                            try {
                                val payload = JSONObject(qrPayload)
                                val studentId = payload.optString("student_id")
                                val enrollToken = payload.optString("enroll_token")
                                val qrServerUrl = payload.optString("server_url").trim().trimEnd('/')
                                if (studentId.isBlank() || enrollToken.isBlank() || qrServerUrl.isBlank()) {
                                    throw IllegalArgumentException("QR data must contain student_id, enroll_token, and server_url.")
                                }
                                val enrollmentChallenge = enrollToken.chunked(2)
                                    .map { it.toInt(16).toByte() }
                                    .toByteArray()
                                val material = DeviceEnrollment.createAttestedKeyPair(context, enrollmentChallenge)
                                val enrollmentApi = AttendanceApi(qrServerUrl, context)
                                val receipt = enrollmentApi.enrollDevice(
                                    studentId = studentId,
                                    enrollToken = enrollToken,
                                    publicKey = material.publicKey,
                                    model = DeviceEnrollment.deviceModel(),
                                    attestationChain = material.attestationChain,
                                )
                                serverUrl = qrServerUrl
                                preferences.serverBaseUrl = qrServerUrl
                                preferences.studentId = receipt.studentId
                                preferences.bindingHash = receipt.bindingHash
                                preferences.deviceStatus = receipt.status
                                preferences.studentName = receipt.name
                                preferences.rollNumber = receipt.rollNo
                                enrollmentSucceeded = true
                                enrollmentMessage =
                                    "${receipt.name} enrolled with ${if (material.strongBoxBacked) "StrongBox" else "hardware-backed TEE"} protection. Device status: ${receipt.status}. Ask the admin to approve it."
                            } catch (error: AttendanceApiException) {
                                enrollmentSucceeded = false
                                if (error.code == "HASH_MISMATCH" || error.code == "DEVICE_REVOKED") {
                                    clearLocalDeviceCredentials()
                                } else {
                                    enrollmentMessage = error.message
                                }
                            } catch (error: Exception) {
                                enrollmentSucceeded = false
                                enrollmentMessage = error.message ?: "Could not enroll this device."
                            } finally {
                                isEnrolling = false
                            }
                        }
                    },
                    onContinue = { screen = AppScreen.CHECK_IN },
                )
            } else {
                CheckInScreen(
                    session = activeSession,
                    isLoadingSession = isLoadingSession,
                    sessionMessage = sessionMessage,
                    onRefreshSession = ::refreshSession,
                    currentTimeMillis = currentTimeMillis,
                    networkConnected = connectionState == ConnectionState.CONNECTED,
                    timetableSlots = timetableSlots,
                    subjectAttendance = subjectAttendance,
                    studentName = studentName,
                    onStudentNameChange = {
                        studentName = it
                        preferences.studentName = it
                    },
                    rollNumber = rollNumber,
                    onRollNumberChange = {
                        rollNumber = it
                        preferences.rollNumber = it
                    },
                    isMarkingAttendance = isMarkingAttendance,
                    attendanceMessage = attendanceMessage,
                    attendanceSucceeded = attendanceSucceeded,
                    onSubmitBackupPin = { pin ->
                        val session = activeSession
                        if (session == null || preferences.studentId.isBlank()) {
                            attendanceSucceeded = false
                            attendanceMessage = "Refresh the active session and confirm your student device is enrolled."
                        } else {
                            scope.launch {
                                isMarkingAttendance = true
                                attendanceMessage = ""
                                try {
                                    val receipt = api.submitBackupPin(
                                        sessionId = session.id,
                                        studentId = preferences.studentId,
                                        pin = pin,
                                    )
                                    attendanceSucceeded = true
                                    attendanceMessage = "Backup PIN check-in recorded at ${formatTimestamp(receipt.timestamp)}."
                                } catch (error: AttendanceApiException) {
                                    attendanceSucceeded = false
                                    attendanceMessage = error.toAttendanceMessage()
                                } catch (error: Exception) {
                                    connectionState = ConnectionState.DISCONNECTED
                                    attendanceSucceeded = false
                                    attendanceMessage = error.message
                                        ?: "Could not submit the backup PIN. Check your connection and try again."
                                } finally {
                                    isMarkingAttendance = false
                                }
                            }
                        }
                    },
                    onMarkAttendance = { checkpoint ->
                        val session = activeSession
                        if (session == null) {
                            attendanceSucceeded = false
                            attendanceMessage = "No active session. Refresh the session card and try again."
                        } else if (preferences.studentId.isBlank() || preferences.bindingHash.isBlank()) {
                            attendanceSucceeded = false
                            attendanceMessage = "Enroll this device with your onboarding QR first."
                        } else {
                            scope.launch {
                                isMarkingAttendance = true
                                attendanceMessage = ""
                                try {
                                    val beaconChallenge = api.getBeaconChallenge(
                                        sessionId = session.id,
                                        studentId = preferences.studentId,
                                        bindingHash = preferences.bindingHash,
                                    )
                                    val beaconToken = if (beaconChallenge.enabled) {
                                        try {
                                            BeaconScanner.findToken(
                                                context,
                                                beaconChallenge.serviceUuid,
                                                beaconChallenge.tokens,
                                            )
                                        } catch (error: Exception) {
                                            null
                                        }
                                    } else {
                                        null
                                    }
                                    val nonce = api.getNonce(
                                        studentId = preferences.studentId,
                                        bindingHash = preferences.bindingHash,
                                    )
                                    val payload = if (beaconToken == null) {
                                        "$nonce:${session.id}:$checkpoint"
                                    } else {
                                        "$nonce:${session.id}:$checkpoint:$beaconToken"
                                    }
                                    val signature = DeviceEnrollment.signPayload(payload)
                                    val receipt = api.submitCheckpoint(
                                        sessionId = session.id,
                                        studentId = preferences.studentId,
                                        bindingHash = preferences.bindingHash,
                                        nonce = nonce,
                                        checkpoint = checkpoint,
                                        signature = signature,
                                        beaconToken = beaconToken,
                                    )
                                    attendanceSucceeded = true
                                    attendanceMessage = if (beaconToken == null && beaconChallenge.enabled) {
                                        "$checkpoint check-in recorded without BLE verification at ${formatTimestamp(receipt.timestamp)}."
                                    } else {
                                        "$checkpoint check-in recorded at ${formatTimestamp(receipt.timestamp)}."
                                    }
                                } catch (error: AttendanceApiException) {
                                    attendanceSucceeded = false
                                    if (error.code == "HASH_MISMATCH" || error.code == "DEVICE_REVOKED") {
                                        clearLocalDeviceCredentials()
                                    } else {
                                        attendanceMessage = error.toAttendanceMessage()
                                    }
                                } catch (error: Exception) {
                                    connectionState = ConnectionState.DISCONNECTED
                                    attendanceSucceeded = false
                                    attendanceMessage = error.message
                                        ?: "Could not submit attendance. Check your connection and try again."
                                } finally {
                                    isMarkingAttendance = false
                                }
                            }
                        }
                    }
                )
            }

            Footer()
        }
    }
}

@Composable
private fun Header(screen: AppScreen, connected: Boolean, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (screen == AppScreen.CHECK_IN) {
            TextButton(onClick = onBack, modifier = Modifier.padding(end = 4.dp)) {
                Text("‹  Server", fontWeight = FontWeight.SemiBold)
            }
        } else {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .background(Purple, RoundedCornerShape(13.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text("A", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 21.sp)
            }
            Spacer(Modifier.width(11.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Text("Attendance", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Ink)
            Text(
                if (screen == AppScreen.SERVER_SETUP) "STUDENT CHECK-IN" else "CLASSROOM",
                fontSize = 9.sp,
                letterSpacing = 1.15.sp,
                fontWeight = FontWeight.Bold,
                color = Muted
            )
        }
        if (screen == AppScreen.CHECK_IN) {
            ConnectionBadge(
                connected = connected,
                label = if (connected) "Online" else "Offline"
            )
        }
    }
}

@Composable
private fun ConnectionBadge(connected: Boolean, label: String) {
    Surface(
        color = if (connected) Color(0xFFEAF8F2) else Color(0xFFFFF0F0),
        shape = RoundedCornerShape(100.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                Modifier
                    .size(7.dp)
                    .background(if (connected) Green else Red, CircleShape)
            )
            Text(label, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = if (connected) Green else Red)
        }
    }
}

@Composable
private fun OnboardingScreen(
    qrPayload: String,
    onQrPayloadChange: (String) -> Unit,
    onScanQr: () -> Unit,
    isEnrolling: Boolean,
    enrollmentMessage: String,
    enrollmentSucceeded: Boolean,
    onEnroll: () -> Unit,
    onContinue: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("Bind this device", fontSize = 27.sp, fontWeight = FontWeight.Bold, color = Ink)
            Text("Scan the one-time QR issued by your administrator.", fontSize = 13.sp, color = Muted)
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = onScanQr,
                    modifier = Modifier.fillMaxWidth().height(49.dp),
                ) {
                    Text("Scan onboarding QR", fontWeight = FontWeight.SemiBold)
                }

                OutlinedTextField(
                    value = qrPayload,
                    onValueChange = onQrPayloadChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("QR JSON payload") },
                    placeholder = { Text("{\"student_id\":\"...\",\"enroll_token\":\"...\",\"server_url\":\"...\"}") },
                    minLines = 3,
                    shape = RoundedCornerShape(10.dp),
                )

                if (enrollmentMessage.isNotBlank()) {
                    FeedbackBanner(enrollmentMessage, enrollmentSucceeded)
                }

                Button(
                    onClick = onEnroll,
                    enabled = qrPayload.isNotBlank() && !isEnrolling,
                    modifier = Modifier.fillMaxWidth().height(49.dp),
                ) {
                    Text(if (isEnrolling) "Enrolling device…" else "Enroll device", fontWeight = FontWeight.SemiBold)
                }

                Button(
                    onClick = onContinue,
                    enabled = enrollmentSucceeded,
                    modifier = Modifier.fillMaxWidth().height(49.dp),
                    colors = ButtonDefaults.buttonColors(
                        disabledContainerColor = Color(0xFFD9DCE5),
                        disabledContentColor = Color(0xFF8A92A1),
                    ),
                ) {
                    Text("Continue to check-in", fontWeight = FontWeight.SemiBold)
                }
            }
        }

        InfoCard(
            title = "Hardware-bound identity",
            body = "The app creates a key in Android Keystore. The server only approves a matching public-key binding.",
        )
    }
}

@Composable
private fun SetupScreen(
    serverUrl: String,
    onServerUrlChange: (String) -> Unit,
    connectionState: ConnectionState,
    connectionMessage: String,
    isTesting: Boolean,
    onTestConnection: () -> Unit,
    onContinue: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(17.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("Let’s get connected", fontSize = 27.sp, fontWeight = FontWeight.Bold, color = Ink)
            Text(
                "Connect to your classroom attendance server to check in.",
                fontSize = 13.sp,
                color = Muted,
                lineHeight = 19.sp
            )
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            shape = RoundedCornerShape(17.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(
                modifier = Modifier.padding(19.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("SERVER ADDRESS", fontSize = 10.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Bold, color = Muted)
                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = onServerUrlChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Server Base URL") },
                    placeholder = { Text("http://192.168.137.1:3000") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    shape = RoundedCornerShape(10.dp)
                )
                Text(
                    "Use your laptop’s hotspot or router IP with port 3000.",
                    fontSize = 11.sp,
                    color = Muted
                )

                if (connectionState != ConnectionState.NOT_TESTED) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ConnectionBadge(
                            connected = connectionState == ConnectionState.CONNECTED,
                            label = if (connectionState == ConnectionState.CONNECTED) "Connected" else "Disconnected"
                        )
                        if (connectionMessage.isNotBlank()) {
                            Text(
                                connectionMessage,
                                color = if (connectionState == ConnectionState.CONNECTED) Green else Red,
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )
                        }
                    }
                } else {
                    Text("Test the server before continuing.", fontSize = 11.sp, color = Muted)
                }

                Button(
                    onClick = onTestConnection,
                    enabled = !isTesting && serverUrl.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().height(47.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(if (isTesting) "Testing connection…" else "Test connection", fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Button(
            onClick = onContinue,
            enabled = connectionState == ConnectionState.CONNECTED,
            modifier = Modifier.fillMaxWidth().height(49.dp),
            shape = RoundedCornerShape(11.dp),
            colors = ButtonDefaults.buttonColors(
                disabledContainerColor = Color(0xFFD9DCE5),
                disabledContentColor = Color(0xFF8A92A1)
            )
        ) {
            Text("Continue to check-in  →", fontWeight = FontWeight.SemiBold)
        }

        InfoCard(
            title = "On the same network",
            body = "Connect your phone to the laptop hotspot or classroom Wi-Fi before testing the server."
        )
    }
}

@Composable
private fun CheckInScreen(
    session: ActiveSession?,
    isLoadingSession: Boolean,
    sessionMessage: String,
    onRefreshSession: () -> Unit,
    currentTimeMillis: Long,
    networkConnected: Boolean,
    timetableSlots: List<TimetableSlot>,
    subjectAttendance: List<SubjectAttendanceSummary>,
    studentName: String,
    onStudentNameChange: (String) -> Unit,
    rollNumber: String,
    onRollNumberChange: (String) -> Unit,
    isMarkingAttendance: Boolean,
    attendanceMessage: String,
    attendanceSucceeded: Boolean,
    onSubmitBackupPin: (String) -> Unit,
    onMarkAttendance: (String) -> Unit
) {
    var backupPin by rememberSaveable { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(15.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("Your class check-in", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Ink)
            Text("Confirm the session, then enter your details.", fontSize = 12.sp, color = Muted)
        }

        SessionCard(
            session = session,
            isLoading = isLoadingSession,
            message = sessionMessage,
            onRefresh = onRefreshSession,
            currentTimeMillis = currentTimeMillis,
            networkConnected = networkConnected,
            isMarkingAttendance = isMarkingAttendance,
            onMarkAttendance = onMarkAttendance,
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("TODAY'S TIMETABLE", fontSize = 10.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Bold, color = Muted)
                if (timetableSlots.isEmpty()) {
                    Text("No timetable slots for today.", fontSize = 12.sp, color = Muted)
                } else {
                    timetableSlots.forEach { slot ->
                        val live = session?.subject == slot.subjectName
                        Text(
                            "${slot.startTime}-${slot.endTime}  ${slot.subjectCode} — ${slot.subjectName}",
                            fontSize = 12.sp,
                            fontWeight = if (live) FontWeight.Bold else FontWeight.Normal,
                            color = if (live) Green else Ink,
                        )
                        Text(
                            "${slot.roomName} · ${slot.teacherName} · ${slot.sessionType}${if (live) " · LIVE NOW" else ""}",
                            fontSize = 10.sp,
                            color = if (live) Green else Muted,
                        )
                    }
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Text("SUBJECT ATTENDANCE", fontSize = 10.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Bold, color = Muted)
                if (subjectAttendance.isEmpty()) {
                    Text("No attendance summary yet.", fontSize = 12.sp, color = Muted)
                } else {
                    subjectAttendance.forEach { subject ->
                        Text(
                            "${subject.code}: ${subject.attended}/${subject.total} (${subject.percentage}%)",
                            fontSize = 12.sp,
                            fontWeight = if (subject.below75) FontWeight.Bold else FontWeight.Normal,
                            color = if (subject.below75) Red else Ink,
                        )
                    }
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            shape = RoundedCornerShape(16.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(13.dp)
            ) {
                Text("BOUND DEVICE", fontSize = 10.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Bold, color = Muted)
                Text(studentName.ifBlank { "Enrolled student" }, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Ink)
                Text("Roll ${rollNumber.ifBlank { "Not available" }}", fontSize = 12.sp, color = Muted)

                if (attendanceMessage.isNotBlank()) {
                    FeedbackBanner(
                        message = attendanceMessage,
                        success = attendanceSucceeded
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { onMarkAttendance("START") },
                        enabled = !isMarkingAttendance && session != null,
                        modifier = Modifier.weight(1f).height(49.dp),
                        shape = RoundedCornerShape(11.dp)
                    ) {
                        Text(if (isMarkingAttendance) "Submitting…" else "START", fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        onClick = { onMarkAttendance("END") },
                        enabled = !isMarkingAttendance && session != null,
                        modifier = Modifier.weight(1f).height(49.dp),
                        shape = RoundedCornerShape(11.dp)
                    ) {
                        Text(if (isMarkingAttendance) "Submitting…" else "END", fontWeight = FontWeight.SemiBold)
                    }
                }
                HorizontalDivider()
                Text("Backup PIN", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                Text("Use the 6-digit code shown by your teacher if normal check-in is unavailable.", fontSize = 10.sp, color = Muted)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = backupPin,
                        onValueChange = { value -> backupPin = value.filter { it.isDigit() }.take(6) },
                        modifier = Modifier.weight(1f),
                        label = { Text("6-digit PIN") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    Button(
                        onClick = { onSubmitBackupPin(backupPin) },
                        enabled = backupPin.length == 6 && !isMarkingAttendance && session != null,
                        modifier = Modifier.height(49.dp),
                        shape = RoundedCornerShape(11.dp),
                    ) {
                        Text("Check in", fontWeight = FontWeight.SemiBold)
                    }
                }
                Text(
                    "Identity is cryptographically bound to this Android device.",
                    color = Muted,
                    fontSize = 10.sp,
                    lineHeight = 15.sp
                )
            }
        }
    }
}

@Composable
private fun SessionCard(
    session: ActiveSession?,
    isLoading: Boolean,
    message: String,
    onRefresh: () -> Unit,
    currentTimeMillis: Long,
    networkConnected: Boolean,
    isMarkingAttendance: Boolean,
    onMarkAttendance: (String) -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier.padding(17.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("ACTIVE SESSION", fontSize = 10.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Bold, color = Muted)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        when {
                            isLoading -> "Checking session…"
                            session != null -> session.subject.ifBlank { "Class session" }
                            else -> "No active session"
                        },
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = Ink
                    )
                }
                TextButton(onClick = onRefresh, enabled = !isLoading) {
                    Text(if (isLoading) "Loading…" else "Refresh", fontWeight = FontWeight.SemiBold)
                }
            }
            if (session != null) {
                HorizontalDivider(color = Color(0xFFEFF1F5))
                Surface(
                    color = if (networkConnected) Color(0xFFEAF8F2) else Color(0xFFFFF0F0),
                    shape = RoundedCornerShape(9.dp),
                ) {
                    Text(
                        if (networkConnected) "Connected to ${session.networkProfile.ifBlank { "Classroom network" }}"
                        else "Classroom network not verified",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        color = if (networkConnected) Green else Red,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    SessionDetail("SESSION ID", session.id, Modifier.weight(1f))
                    SessionDetail("CLASSROOM", session.roomCode.ifBlank { "Not specified" }, Modifier.weight(1f))
                }
                val remainingMillis = (runCatching { Instant.parse(session.plannedEndAt).toEpochMilli() }.getOrNull()
                    ?: currentTimeMillis) - currentTimeMillis
                val remainingSeconds = (remainingMillis / 1000).coerceAtLeast(0)
                val countdown = String.format("%02d:%02d", remainingSeconds / 60, remainingSeconds % 60)
                Text(
                    if (remainingSeconds > 0) "Session ends in $countdown" else "Session time has ended",
                    fontSize = 14.sp,
                    color = if (remainingSeconds > 0) Green else Red,
                    fontWeight = FontWeight.Bold,
                )
                val checkpoint = runCatching {
                    val start = Instant.parse(session.startedAt).toEpochMilli()
                    val startEnd = Instant.parse(session.startWindowEnd).toEpochMilli()
                    val endStart = Instant.parse(session.endWindowStart).toEpochMilli()
                    val end = Instant.parse(session.plannedEndAt).toEpochMilli()
                    when {
                        currentTimeMillis in start..startEnd -> "START"
                        currentTimeMillis in endStart..end -> "END"
                        else -> null
                    }
                }.getOrNull()
                Button(
                    onClick = { checkpoint?.let(onMarkAttendance) },
                    enabled = checkpoint != null && !isMarkingAttendance,
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(11.dp),
                ) {
                    Text(
                        if (isMarkingAttendance) "Submitting attendance…"
                        else if (checkpoint != null) "Mark $checkpoint attendance"
                        else "Attendance check-in is not open",
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            } else if (message.isNotBlank()) {
                Text(message, color = if (isLoading) Muted else Red, fontSize = 11.sp, lineHeight = 16.sp)
            }
        }
    }
}

@Composable
private fun SessionDetail(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(label, fontSize = 9.sp, letterSpacing = .7.sp, color = Muted)
        Spacer(Modifier.height(4.dp))
        Text(value, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Ink)
    }
}

@Composable
private fun FeedbackBanner(message: String, success: Boolean) {
    Surface(
        color = if (success) Color(0xFFEAF8F2) else Color(0xFFFFF0F0),
        shape = RoundedCornerShape(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Text(if (success) "✓" else "!", color = if (success) Green else Red, fontWeight = FontWeight.Bold)
            Text(
                message,
                color = if (success) Green else Red,
                fontSize = 11.sp,
                lineHeight = 16.sp
            )
        }
    }
}

@Composable
private fun InfoCard(title: String, body: String) {
    Surface(
        color = Color(0xFFEFEEFF),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("i", color = Purple, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, color = Ink, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(body, color = Muted, fontSize = 10.sp, lineHeight = 15.sp)
            }
        }
    }
}

@Composable
private fun Footer() {
    Text(
        "STUDENT ATTENDANCE  ·  HARDWARE-BOUND DEVICE",
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        color = Color(0xFFA0A8B5),
        fontSize = 8.sp,
        letterSpacing = .65.sp
    )
}

private fun AttendanceApiException.toAttendanceMessage(): String = when (statusCode) {
    400 -> if (message.contains("session", ignoreCase = true) ||
        message.contains("closed", ignoreCase = true) ||
        message.contains("expired", ignoreCase = true)
    ) {
        "No active session. Ask your teacher to start attendance, then refresh."
    } else {
        message
    }
    403 -> when (code) {
        "CHECKPOINT_WINDOW_CLOSED" -> message
        "DEVICE_REVOKED" -> "This device was revoked. Its local credentials have been cleared."
        "INVALID_BACKUP_PIN" -> "That PIN is incorrect or expired. Ask your teacher for the current PIN."
        else -> "This device is not approved or is not on the class network. Connect to classroom Wi-Fi and try again."
    }
    409 -> "Already marked present for this session."
    else -> message
}

private fun formatTimestamp(value: String): String {
    val instant = runCatching { Instant.parse(value) }.getOrNull() ?: return "just now"
    return DateTimeFormatter.ofPattern("h:mm a")
        .withZone(ZoneId.systemDefault())
        .format(instant)
}
