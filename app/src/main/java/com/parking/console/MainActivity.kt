package com.parking.console

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import kotlin.math.ceil

data class Vehicle(val epc: String, val plate: String, val owner: String)
data class Session(val epc: String, val entry: Long, val exit: Long, val slot: Int, val fee: Int)

val samples = listOf(
    Vehicle("E2000017221101441890A1B2", "WB54 A 1234", "Asha Sen"),
    Vehicle("E2000017221101441890C3D4", "KA05 MN 7788", "Ravi Kumar"),
    Vehicle("E2000017221101441890E5F6", "WB53 C 4501", "Imran Ali"))

class MainActivity : ComponentActivity() {
    private val vehicles = mutableStateListOf<Vehicle>()
    private val sessions = mutableStateListOf<Session>()
    private var rate by mutableIntStateOf(30)
    private var capacity by mutableIntStateOf(24)
    private val prefs by lazy { getSharedPreferences("parking", MODE_PRIVATE) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        load()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFFFC247),
                background = Color(0xFF101A2B), surface = Color(0xFF1A2942))) {
                Surface(Modifier.fillMaxSize()) { Box(Modifier.safeDrawingPadding().padding(12.dp)) { Console() } }
            }
        }
    }

    private fun load() {
        val saved = prefs.getString("data", null)
        if (saved == null) { vehicles.addAll(samples); return }
        val o = JSONObject(saved)
        rate = o.getInt("rate"); capacity = o.getInt("capacity")
        val v = o.getJSONArray("vehicles")
        for (i in 0 until v.length()) v.getJSONArray(i).let { vehicles.add(Vehicle(it.getString(0), it.getString(1), it.getString(2))) }
        val s = o.getJSONArray("sessions")
        for (i in 0 until s.length()) s.getJSONArray(i).let { sessions.add(Session(it.getString(0), it.getLong(1), it.getLong(2), it.getInt(3), it.getInt(4))) }
    }

    private fun save() {
        val v = JSONArray(vehicles.map { JSONArray(listOf(it.epc, it.plate, it.owner)) })
        val s = JSONArray(sessions.map { JSONArray(listOf<Any>(it.epc, it.entry, it.exit, it.slot, it.fee)) })
        prefs.edit().putString("data", JSONObject().put("rate", rate).put("capacity", capacity)
            .put("vehicles", v).put("sessions", s).toString()).apply()
    }

    private fun plate(epc: String) = vehicles.find { it.epc == epc }?.plate ?: epc
    private fun time(t: Long) = if (t == 0L) "Parked" else DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(t)

    // exit == 0 means the car is still parked
    private fun scan(epc: String): String {
        val i = sessions.indexOfFirst { it.epc == epc && it.exit == 0L }
        val message = if (i >= 0) {
            val now = System.currentTimeMillis()
            val fee = maxOf(1, ceil((now - sessions[i].entry) / 3_600_000.0).toInt()) * rate
            sessions[i] = sessions[i].copy(exit = now, fee = fee)
            "${plate(epc)} left. Collect ₹$fee."
        } else {
            val slot = (1..capacity).firstOrNull { n -> sessions.none { it.exit == 0L && it.slot == n } }
                ?: return "Parking is full."
            sessions.add(Session(epc, System.currentTimeMillis(), 0, slot, 0))
            "${plate(epc)} entered. Go to slot $slot."
        }
        save()
        return message
    }

    private fun share(text: String) = startActivity(Intent.createChooser(
        Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_TEXT, text), "Export CSV"))

    @Composable
    private fun Field(label: String, value: String, secret: Boolean = false, change: (String) -> Unit) =
        OutlinedTextField(value, change, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None)

    @Composable
    private fun Console() {
        var signedIn by remember { mutableStateOf(false) }
        var user by remember { mutableStateOf("") }
        var pass by remember { mutableStateOf("") }
        var tab by remember { mutableIntStateOf(0) }
        var msg by remember { mutableStateOf("") }
        var plateIn by remember { mutableStateOf("") }
        var ownerIn by remember { mutableStateOf("") }
        var epcIn by remember { mutableStateOf("") }

        if (!signedIn) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Parking Console (demo data)", style = MaterialTheme.typography.headlineMedium)
                Field("Username", user) { user = it }
                Field("Password", pass, true) { pass = it }
                Button({ if (user.trim() == "admin" && pass == "admin123") { signedIn = true; msg = "" } else msg = "Use admin / admin123." }) { Text("Sign in") }
                Text(msg)
            }
            return
        }
        val tabs = listOf("Slots", "Vehicles", "Reports", "Settings")
        Column {
            ScrollableTabRow(tab, edgePadding = 0.dp) { tabs.forEachIndexed { i, t -> Tab(tab == i, { tab = i; msg = "" }, text = { Text(t) }) } }
            Text(msg, Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.primary)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (tab) {
                    0 -> {
                        item { Text("${sessions.count { it.exit == 0L }} of $capacity slots occupied. ₹${sessions.sumOf { it.fee }} collected.") }
                        items(vehicles) { v ->
                            val parked = sessions.find { it.epc == v.epc && it.exit == 0L }
                            Button({ msg = scan(v.epc) }) { Text(if (parked == null) "Enter ${v.plate}" else "Exit ${v.plate} (slot ${parked.slot})") }
                        }
                    }
                    1 -> {
                        item { Column {
                            Field("Number plate", plateIn) { plateIn = it }
                            Field("Owner", ownerIn) { ownerIn = it }
                            Field("Tag EPC", epcIn) { epcIn = it }
                            Button({
                                val epc = epcIn.replace(" ", "").uppercase()
                                if (plateIn.isBlank() || ownerIn.isBlank() || epc.isEmpty()) msg = "Fill in all three fields."
                                else if (vehicles.any { it.epc == epc }) msg = "That tag is already registered."
                                else { vehicles.add(Vehicle(epc, plateIn, ownerIn)); save(); plateIn = ""; ownerIn = ""; epcIn = ""; msg = "Vehicle added." }
                            }) { Text("Add vehicle") }
                        } }
                        items(vehicles) { v -> Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                            Text("${v.plate}, ${v.owner}"); Text(v.epc)
                            TextButton({
                                if (sessions.any { it.epc == v.epc && it.exit == 0L }) msg = "Check the vehicle out before deleting it."
                                else { vehicles.remove(v); save() }
                            }) { Text("Delete") }
                        } } }
                    }
                    2 -> {
                        item { Button({ share("Vehicle,Slot,Entry,Exit,Fee\n" + sessions.joinToString("\n") {
                            "\"${plate(it.epc)}\",${it.slot},\"${time(it.entry)}\",\"${time(it.exit)}\",${it.fee}" }) }) { Text("Export CSV") } }
                        items(sessions.reversed()) { s -> Card(Modifier.fillMaxWidth()) {
                            Text("${plate(s.epc)}, slot ${s.slot}\nIn: ${time(s.entry)}\nOut: ${time(s.exit)}\nFee: ₹${s.fee}", Modifier.padding(12.dp)) } }
                    }
                    else -> item { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Rate per started hour: ₹$rate")
                        Row { Button({ rate = maxOf(0, rate - 5); save() }) { Text("-5") }; Spacer(Modifier.width(8.dp)); Button({ rate += 5; save() }) { Text("+5") } }
                        Text("Total slots: $capacity")
                        Row {
                            Button({ val used = sessions.filter { it.exit == 0L }.maxOfOrNull { it.slot } ?: 1
                                capacity = maxOf(used, capacity - 1); save() }) { Text("-1") }
                            Spacer(Modifier.width(8.dp)); Button({ capacity++; save() }) { Text("+1") }
                        }
                        Button({ vehicles.clear(); vehicles.addAll(samples); sessions.clear(); rate = 30; capacity = 24; save(); msg = "Demo data reset." }) { Text("Reset demo data") }
                        OutlinedButton({ signedIn = false; pass = "" }) { Text("Sign out") }
                    } }
                }
            }
        }
    }
}
