package com.ds4android

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Path
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.CombinedVibration
import android.os.VibrationEffect
import android.provider.Settings
import android.view.InputDevice
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Peta tombol -> titik ketukan layar (persen 0..1), dipakai TapService. */
object T {
    val taps = mutableStateMapOf<Int, Pair<Float, Float>>()
    private var prefs: SharedPreferences? = null
    fun load(p: SharedPreferences) {
        prefs = p; taps.clear()
        p.getString("t", "")!!.split(",").forEach {
            runCatching { val a = it.split(":"); taps[a[0].toInt()] = a[1].toFloat() to a[2].toFloat() }
        }
    }
    fun save() { prefs?.edit()?.putString("t", taps.entries.joinToString(",") { "${it.key}:${it.value.first}:${it.value.second}" })?.apply() }
}

/** Berjalan sistem-wide: tombol controller diubah jadi ketukan layar di game apa pun. */
class TapService : AccessibilityService() {
    override fun onServiceConnected() {
        val p = getSharedPreferences("ds4", 0)
        if (S.saved.isEmpty()) S.load(p)
        T.load(p)
    }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onKeyEvent(e: KeyEvent): Boolean {
        if (e.source and InputDevice.SOURCE_GAMEPAD != InputDevice.SOURCE_GAMEPAD) return false
        val t = T.taps[S.map(e.keyCode)] ?: return false
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
            val dm = resources.displayMetrics
            val path = Path().apply { moveTo(t.first * dm.widthPixels, t.second * dm.heightPixels) }
            dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 40)).build(), null, null)
        }
        return true
    }
}

fun rumble(d: InputDevice, ms: Long, amp: Int) {
    val fx = VibrationEffect.createOneShot(ms, amp.coerceIn(1, 255))
    if (Build.VERSION.SDK_INT >= 31) d.vibratorManager.vibrate(CombinedVibration.createParallel(fx))
    else @Suppress("DEPRECATION") d.vibrator.vibrate(fx)
}

/** Lightbar + rumble DS4 lewat USB host (kabel OTG). Bluetooth tidak bisa tanpa root. */
fun lightbar(ctx: Context, r: Int, g: Int, b: Int): String {
    val um = ctx.getSystemService(Context.USB_SERVICE) as UsbManager
    val dev = um.deviceList.values.firstOrNull { it.vendorId == 0x054C && (it.productId == 0x05C4 || it.productId == 0x09CC) }
        ?: return "DS4 via USB tidak ditemukan (pakai kabel OTG)"
    if (!um.hasPermission(dev)) {
        um.requestPermission(dev, PendingIntent.getBroadcast(ctx, 0, Intent("com.ds4android.USB").setPackage(ctx.packageName), PendingIntent.FLAG_IMMUTABLE))
        return "Izinkan akses USB, lalu tekan lagi"
    }
    val c = um.openDevice(dev) ?: return "Gagal membuka perangkat"
    for (i in 0 until dev.interfaceCount) {
        val itf = dev.getInterface(i)
        for (e in 0 until itf.endpointCount) {
            val ep = itf.getEndpoint(e)
            if (ep.direction == UsbConstants.USB_DIR_OUT && ep.type == UsbConstants.USB_ENDPOINT_XFER_INT) {
                c.claimInterface(itf, true)
                val buf = ByteArray(32)
                buf[0] = 0x05; buf[1] = 0xFF.toByte()
                buf[6] = r.toByte(); buf[7] = g.toByte(); buf[8] = b.toByte()
                val n = c.bulkTransfer(ep, buf, buf.size, 500)
                c.releaseInterface(itf); c.close()
                return if (n > 0) "Lightbar diubah" else "Transfer gagal ($n)"
            }
        }
    }
    c.close(); return "Endpoint output tidak ditemukan"
}

@Composable
fun Extras() {
    val ctx = LocalContext.current
    var dev by remember { mutableStateOf<InputDevice?>(null) }
    LaunchedEffect(Unit) { while (true) { dev = controllers().firstOrNull(); delay(1000) } }
    var gyro by remember { mutableStateOf("Menunggu controller...") }
    DisposableEffect(dev?.id) {
        val d = dev
        if (d == null || Build.VERSION.SDK_INT < 31) {
            gyro = if (d == null) "Controller belum terhubung" else "Gyro butuh Android 12+"
            return@DisposableEffect onDispose {}
        }
        val sm = d.sensorManager
        val s = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        if (s == null) { gyro = "Driver controller tidak mengekspos gyro"; return@DisposableEffect onDispose {} }
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) { gyro = "Gyro x=%.2f y=%.2f z=%.2f".format(e.values[0], e.values[1], e.values[2]) }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        sm.registerListener(l, s, SensorManager.SENSOR_DELAY_GAME)
        onDispose { sm.unregisterListener(l) }
    }

    Text("Rumble", style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button({ dev?.let { rumble(it, 400, 255) } }) { Text("Kuat") }
        OutlinedButton({ dev?.let { rumble(it, 150, 80) } }) { Text("Lemah") }
    }
    Spacer(Modifier.height(12.dp))
    Text("Gyro", style = MaterialTheme.typography.titleMedium); Text(gyro)
    Spacer(Modifier.height(12.dp))

    Text("Lightbar (USB)", style = MaterialTheme.typography.titleMedium)
    var rgb by remember { mutableStateOf(listOf(0f, 0f, 255f)) }
    var msg by remember { mutableStateOf("") }
    listOf("R", "G", "B").forEachIndexed { i, n ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(n, Modifier.width(20.dp))
            Slider(rgb[i], { v -> rgb = rgb.toMutableList().also { it[i] = v } }, valueRange = 0f..255f)
        }
    }
    Button({ msg = lightbar(ctx, rgb[0].toInt(), rgb[1].toInt(), rgb[2].toInt()) }) { Text("Terapkan") }
    if (msg.isNotEmpty()) Text(msg, fontSize = 12.sp)
    Spacer(Modifier.height(16.dp))

    Text("Tap Map (berlaku di semua game)", style = MaterialTheme.typography.titleMedium)
    Text("Aktifkan layanan 'DS4 Android Tap Map' di Aksesibilitas. Tombol controller lalu menjadi ketukan layar.")
    OutlinedButton({ ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text("Buka Aksesibilitas") }
    var sel by remember { mutableIntStateOf(96) }
    var open by remember { mutableStateOf(false) }
    var px by remember { mutableFloatStateOf(0.5f) }
    var py by remember { mutableFloatStateOf(0.5f) }
    Box {
        OutlinedButton({ open = true }) { Text("Tombol: ${BUTTONS[sel]}") }
        DropdownMenu(open, { open = false }) {
            BUTTONS.forEach { (k, v) -> DropdownMenuItem(text = { Text(v) }, onClick = { sel = k; open = false }) }
        }
    }
    Text("X layar: ${(px * 100).toInt()}%"); Slider(px, { px = it })
    Text("Y layar: ${(py * 100).toInt()}%"); Slider(py, { py = it })
    Button({ T.taps[sel] = px to py; T.save() }) { Text("Simpan ketukan") }
    T.taps.entries.toList().forEach { (k, v) ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("${BUTTONS[k]} -> ${(v.first * 100).toInt()}%, ${(v.second * 100).toInt()}%")
            TextButton({ T.taps.remove(k); T.save() }) { Text("Hapus") }
        }
    }
}


