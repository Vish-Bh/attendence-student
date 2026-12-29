package com.collegespace.studentattendance

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object BeaconScanner {
    private const val PERMISSION_REQUEST_CODE = 4197
    private const val SCAN_TIMEOUT_MS = 15_000L

    suspend fun findToken(context: Context, serviceUuid: String, validTokens: List<String>): String {
        requireBluetoothPermissions(context)
        val uuid = try {
            UUID.fromString(serviceUuid)
        } catch (_: IllegalArgumentException) {
            throw IOException("The classroom beacon service UUID is invalid.")
        }
        val scanner = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager)
            .adapter?.bluetoothLeScanner
            ?: throw IOException("Bluetooth LE scanning is unavailable on this device.")
        val expectedTokens = validTokens.toSet()
        if (expectedTokens.isEmpty()) throw IOException("The server did not provide an active beacon token.")

        val found = withTimeoutOrNull(SCAN_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                val callback = object : ScanCallback() {
                    override fun onScanResult(callbackType: Int, result: ScanResult) {
                        val data = result.scanRecord?.getServiceData(ParcelUuid(uuid)) ?: return
                        val token = data.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
                        if (token in expectedTokens && continuation.isActive) {
                            scanner.stopScan(this)
                            continuation.resume(token)
                        }
                    }

                    override fun onScanFailed(errorCode: Int) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(IOException("Bluetooth beacon scan failed (code $errorCode)."))
                        }
                    }
                }
                continuation.invokeOnCancellation { scanner.stopScan(callback) }
                try {
                    scanner.startScan(
                        emptyList(),
                        ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
                        callback,
                    )
                } catch (error: SecurityException) {
                    continuation.resumeWithException(IOException("Bluetooth permission is required to scan for the classroom beacon.", error))
                }
            }
        }
        return found ?: throw IOException("The classroom BLE beacon was not detected. Move closer and try again.")
    }

    private fun requireBluetoothPermissions(context: Context) {
        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) return
        val activity = context as? Activity
            ?: throw IOException("Grant Bluetooth permissions to scan the classroom beacon.")
        ActivityCompat.requestPermissions(activity, missing.toTypedArray(), PERMISSION_REQUEST_CODE)
        throw IOException("Allow Bluetooth scanning, then tap the checkpoint button again.")
    }
}
