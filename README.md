# Student Attendance Android App

## Open and run

Open the `attendence` folder in Android Studio, allow Gradle sync to finish, then run the `app` configuration on a physical Android device with StrongBox support. The app uses Kotlin, Jetpack Compose, Android Keystore, and `HttpURLConnection`.

On the first screen, enter the API base URL, tap **Test connection**, then continue. Scan the administrator-issued QR containing `student_id`, `enroll_token`, and `server_url`. The app creates a StrongBox-backed signing key, verifies that it is inside secure hardware, and sends the key's attestation chain for server verification. Protected preferences contain the enrollment identity; if the server reports `HASH_MISMATCH` or `DEVICE_REVOKED`, the key and cached enrollment details are deleted.

## Physical phone on a classroom network

1. Connect the API server and phone to the classroom's local network. The router and server do not need internet access.
2. Configure the server's `NETWORK_PROFILE_CIDRS` environment variable with the actual client subnet for each profile, as described in the [teacher dashboard README](../attendance-teacher/README.md).
3. Enter the API server's reachable LAN address and port `3000` in the app. On a physical phone, `localhost` refers to the phone, not the server.
4. Ask the teacher to start the session. Submit the separate START and END checkpoints during their server-enforced five-minute windows. The Android app binds API requests to the active Wi-Fi network; the server additionally checks the observed client subnet.
5. If the classroom has an ESP32 beacon configured, grant Bluetooth permissions and remain near the beacon while submitting either checkpoint. The app verifies the current/previous rotating beacon token when BLE scanning is available. On devices without Bluetooth LE scanning, the checkpoint continues without BLE verification; network, nonce, device binding, and signature checks remain mandatory.

For the Android emulator, the host computer is commonly reachable at `http://10.0.2.2:3000`. USB port forwarding (`adb reverse tcp:3000 tcp:3000`, URL `http://127.0.0.1:3000`) is useful for connection testing, but check-ins must use the classroom LAN address because the backend validates the request's source subnet.

The app does not read the Wi-Fi name. Android versions that require location permission for BLE scans request it only for scanning; the app does not collect location data. The manifest allows cleartext HTTP for a closed local network. CORS is a browser restriction and is not required for this native Android client.
