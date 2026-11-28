package com.ds4android

import android.content.SharedPreferences
import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign

val BUTTONS = linkedMapOf(
    96 to "Cross", 97 to "Circle", 99 to "Square", 100 to "Triangle",
    102 to "L1", 103 to "R1", 104 to "L2", 105 to "R2",
    106 to "L3", 107 to "R3", 108 to "Options", 109 to "Share",
    110 to "PS", 19 to "D-Up", 20 to "D-Down", 21 to "D-Left", 22 to "D-Right"
)

data class Profile(val name: String = "Default", val dz: Float = 0.1f, val sens: Float = 1f, val remap: Map<Int, Int> = emptyMap()) {
    fun ser() = "$name|$dz|$sens|" + remap.entries.joinToString(",") { "${it.key}:${it.value}" }
    companion object {
        fun parse(s: String): Profile? = runCatching {
            val p = s.split("|", limit = 4)
            Profile(p[0], p[1].toFloat(), p[2].toFloat(),
                p[3].split(",").filter { it.contains(":") }.associate { it.split(":").let { a -> a[0].toInt() to a[1].toInt() } })
        }.getOrNull()
    }
}

object S {
    val pressed = mutableStateMapOf<Int, Boolean>()
    val axes = mutableStateMapOf<Int, Float>()
    var profile by mutableStateOf(Profile())
    val saved = mutableStateListOf<Profile>()
    private var prefs: SharedPreferences? = null

    fun load(p: SharedPreferences) {
        prefs = p
        saved.clear()
        p.getString("p", "")!!.lines().mapNotNull { Profile.parse(it) }.forEach { saved.add(it) }
        saved.firstOrNull()?.let { profile = it }
    }
    fun save() {
        val n = profile.name.replace("|", "").replace("\n", "").ifBlank { "Default" }
        profile = profile.copy(name = n)
        saved.removeAll { it.name == n }; saved.add(profile)
        persist()
    }
    fun delete(p: Profile) { saved.remove(p); persist() }
    private fun persist() { prefs?.edit()?.putString("p", saved.joinToString("\n") { it.ser() })?.apply() }
    fun map(code: Int) = profile.remap[code] ?: code
    fun axis(v: Float): Float {
        val a = abs(v); val dz = profile.dz
        return if (a < dz) 0f else sign(v) * min(1f, (a - dz) / (1f - dz) * profile.sens)
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        S.load(getSharedPreferences("ds4", 0)); T.load(getSharedPreferences("ds4", 0))
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { App() } }
    }

    private fun isPad(src: Int) = src and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
        src and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (isPad(e.source) && e.keyCode in BUTTONS) {
            S.pressed[S.map(e.keyCode)] = e.action == KeyEvent.ACTION_DOWN
            return true
        }
        return super.dispatchKeyEvent(e)
    }

    override fun dispatchGenericMotionEvent(e: MotionEvent): Boolean {
        if (isPad(e.source) && e.action == MotionEvent.ACTION_MOVE) {
            for (a in listOf(MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ))
                S.axes[a] = S.axis(e.getAxisValue(a))
            S.axes[MotionEvent.AXIS_LTRIGGER] = maxOf(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE))
            S.axes[MotionEvent.AXIS_RTRIGGER] = maxOf(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS))
            val hx = e.getAxisValue(MotionEvent.AXIS_HAT_X); val hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y)
            S.pressed[S.map(21)] = hx < -0.5f; S.pressed[S.map(22)] = hx > 0.5f
            S.pressed[S.map(19)] = hy < -0.5f; S.pressed[S.map(20)] = hy > 0.5f
            return true
        }
        return super.dispatchGenericMotionEvent(e)
    }
}

@Composable
fun App() {
    var tab by remember { mutableIntStateOf(0) }
    Surface(Modifier.fillMaxSize()) {
        Column {
            TabRow(tab) { listOf("Controller", "Input", "Profil", "Ekstra").forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) } }
            Column(Modifier.padding(12.dp).verticalScroll(rememberScrollState())) {
                when (tab) { 0 -> Controllers(); 1 -> Input(); 2 -> Profiles(); else -> Extras() }
            }
        }
    }
}

fun controllers(): List<InputDevice> = InputDevice.getDeviceIds().mapNotNull { InputDevice.getDevice(it) }
    .filter { it.sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD || it.sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK }

fun kind(d: InputDevice) = if (d.vendorId == 0x054C) when (d.productId) {
    0x05C4, 0x09CC -> "DualShock 4"; 0x0CE6, 0x0DF2 -> "DualSense"; else -> "Sony"
} else "Generic"

@Composable
fun Controllers() {
    var list by remember { mutableStateOf(controllers()) }
    LaunchedEffect(Unit) { while (true) { list = controllers(); delay(1000) } }
    Text("Controller terdeteksi", style = MaterialTheme.typography.titleMedium)
    if (list.isEmpty()) Text("Belum ada. Sambungkan lewat Bluetooth atau USB OTG, lalu tekan sebuah tombol.")
    list.forEach {
        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Column(Modifier.padding(12.dp)) {
                Text(it.name, style = MaterialTheme.typography.titleSmall)
                Text("${kind(it)} | VID ${"%04X".format(it.vendorId)} PID ${"%04X".format(it.productId)} | ID ${it.id}", fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun Stick(x: Float, y: Float) {
    val c = MaterialTheme.colorScheme.primary; val o = MaterialTheme.colorScheme.outline
    Canvas(Modifier.size(110.dp)) {
        val r = size.minDimension / 2
        drawCircle(o, r, style = Stroke(3f))
        drawCircle(c, 12f, Offset(center.x + x * (r - 12f), center.y + y * (r - 12f)))
    }
}

@Composable
fun Input() {
    Text("Profil aktif: ${S.profile.name}", style = MaterialTheme.typography.titleMedium)
    Text("Output setelah remap, deadzone, dan sensitivitas", fontSize = 12.sp)
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        Stick(S.axes[MotionEvent.AXIS_X] ?: 0f, S.axes[MotionEvent.AXIS_Y] ?: 0f)
        Stick(S.axes[MotionEvent.AXIS_Z] ?: 0f, S.axes[MotionEvent.AXIS_RZ] ?: 0f)
    }
    Text("L2"); LinearProgressIndicator({ (S.axes[MotionEvent.AXIS_LTRIGGER] ?: 0f).coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
    Text("R2"); LinearProgressIndicator({ (S.axes[MotionEvent.AXIS_RTRIGGER] ?: 0f).coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
    Spacer(Modifier.height(12.dp))
    BUTTONS.entries.chunked(4).forEach { row ->
        Row(Modifier.fillMaxWidth()) {
            row.forEach { (k, v) ->
                val on = S.pressed[k] == true
                Box(Modifier.weight(1f).padding(2.dp)
                    .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                    .padding(8.dp), contentAlignment = Alignment.Center) { Text(v, fontSize = 12.sp) }
            }
            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
fun RemapRow(code: Int) {
    var open by remember { mutableStateOf(false) }
    val cur = S.profile.remap[code] ?: code
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(BUTTONS[code] ?: "?")
        Box {
            OutlinedButton({ open = true }) { Text(BUTTONS[cur] ?: "?") }
            DropdownMenu(open, { open = false }) {
                BUTTONS.forEach { (k, v) ->
                    DropdownMenuItem(text = { Text(v) }, onClick = {
                        S.profile = S.profile.copy(remap = S.profile.remap + (code to k)); open = false
                    })
                }
            }
        }
    }
}

@Composable
fun Profiles() {
    val p = S.profile
    OutlinedTextField(p.name, { S.profile = p.copy(name = it) }, label = { Text("Nama profil") }, modifier = Modifier.fillMaxWidth())
    Text("Deadzone stick: ${"%.2f".format(p.dz)}")
    Slider(p.dz, { S.profile = p.copy(dz = it) }, valueRange = 0f..0.5f)
    Text("Sensitivitas stick: ${"%.2f".format(p.sens)}")
    Slider(p.sens, { S.profile = p.copy(sens = it) }, valueRange = 0.5f..2f)
    Text("Remap tombol", style = MaterialTheme.typography.titleMedium)
    BUTTONS.keys.forEach { RemapRow(it) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
        Button({ S.save() }) { Text("Simpan") }
        OutlinedButton({ S.profile = Profile(name = p.name) }) { Text("Reset") }
    }
    Text("Profil tersimpan", style = MaterialTheme.typography.titleMedium)
    S.saved.toList().forEach {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(it.name)
            Row { TextButton({ S.profile = it }) { Text("Pakai") }; TextButton({ S.delete(it) }) { Text("Hapus") } }
        }
    }
}
