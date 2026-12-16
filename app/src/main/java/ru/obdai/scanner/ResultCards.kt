package ru.obdai.scanner

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            RemDocTheme {
                ScannerScreen()
            }
        }
    }
}

private fun demoMetric(pid: String, unit: String, min: Double, max: Double, avg: Double): JSONObject =
    JSONObject()
        .put("pid", pid).put("unit", unit).put("n", 39)
        .put("min", min).put("max", max).put("avg", avg).put("span", max - min)

private fun buildDemoSnapshot(carInfo: String, durationSec: Int): JSONObject {
    val metrics = JSONArray()
        .put(demoMetric("rpm", "rpm", 640.5, 721.75, 668.35))
        .put(demoMetric("load", "%", 11.76, 20.78, 15.8))
        .put(demoMetric("coolant", "C", 40.0, 40.0, 40.0))
        .put(demoMetric("iat", "C", 4.0, 4.0, 4.0))
        .put(demoMetric("map", "kPa", 103.0, 106.0, 104.2))
        .put(demoMetric("maf", "g/s", 9.85, 18.78, 13.4))
        .put(demoMetric("rail_press", "kPa", 26870.0, 29370.0, 28292.29))

    return JSONObject()
        .put("car", carInfo.ifBlank { "Nissan Pathfinder R51 2.5 dCi 190 hp" })
        .put("battery", "14.2V")
        .put("window_sec", durationSec)
        .put("dtc_stored", JSONArray())
        .put("dtc_pending", JSONArray().put("P0093"))
        .put("freeze_frame", JSONObject())
        .put("metrics", metrics)
}
