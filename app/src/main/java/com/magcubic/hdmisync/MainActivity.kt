package com.magcubic.hdmisync

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.media.tv.TvView
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class MainActivity : AppCompatActivity() {

    private lateinit var tvView: TvView
    private lateinit var osdPanel: LinearLayout
    private lateinit var diagContainer: ScrollView
    private lateinit var txtDelayValue: TextView
    private lateinit var txtStatus: TextView
    private lateinit var txtDiagInfo: TextView
    private lateinit var seekDelay: SeekBar
    private lateinit var btnToggleEngine: Button
    private lateinit var btnSwitchInput: Button
    private lateinit var btnDiag: Button

    private var tvInputManager: TvInputManager? = null
    private lateinit var audioDelayEngine: AudioDelayEngine

    private var hdmiInputs: List<TvInputInfo> = emptyList()
    private var currentInputIndex = 0
    private var syncEngineActive = false

    private val uiHandler = Handler(Looper.getMainLooper())
    private val hideOsdRunnable = Runnable { osdPanel.visibility = View.GONE }

    private val prefs by lazy { getSharedPreferences("magcubic_sync", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        enableFullScreen()

        tvView = findViewById(R.id.tvView)
        osdPanel = findViewById(R.id.osdPanel)
        diagContainer = findViewById(R.id.diagContainer)
        txtDelayValue = findViewById(R.id.txtDelayValue)
        txtStatus = findViewById(R.id.txtStatus)
        txtDiagInfo = findViewById(R.id.txtDiagInfo)
        seekDelay = findViewById(R.id.seekDelay)
        btnToggleEngine = findViewById(R.id.btnToggleEngine)
        btnSwitchInput = findViewById(R.id.btnSwitchInput)
        btnDiag = findViewById(R.id.btnDiag)

        tvInputManager = getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager
        audioDelayEngine = AudioDelayEngine(this)

        val savedDelay = prefs.getInt("audio_delay_ms", 0)
        seekDelay.progress = savedDelay
        updateDelay(savedDelay)

        setupListeners()
        requestNeededPermissions()
        discoverAndTuneHdmi()
        btnToggleEngine.requestFocus()
        scheduleHideOsd()
    }

    private fun setupListeners() {
        tvView.setCallback(object : TvView.TvInputCallback() {
            override fun onConnectionFailed(inputId: String) {
                runOnUiThread {
                    txtStatus.text = "Błąd połączenia z wejściem: $inputId"
                }
            }

            override fun onVideoAvailable(inputId: String) {
                runOnUiThread {
                    txtStatus.text = "Sygnał HDMI aktywny ($inputId)"
                }
            }

            override fun onVideoUnavailable(inputId: String, reason: Int) {
                runOnUiThread {
                    txtStatus.text = "Brak sygnału HDMI (kod=$reason)"
                }
            }
        })

        seekDelay.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                updateDelay(progress)
                if (fromUser) scheduleHideOsd()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        btnToggleEngine.setOnClickListener {
            toggleAudioSyncEngine()
            scheduleHideOsd()
        }

        btnSwitchInput.setOnClickListener {
            switchToNextInput()
            scheduleHideOsd()
        }

        btnDiag.setOnClickListener {
            if (diagContainer.visibility == View.VISIBLE) {
                diagContainer.visibility = View.GONE
            } else {
                updateDiagnostics()
                diagContainer.visibility = View.VISIBLE
            }
        }
    }

    private fun discoverAndTuneHdmi() {
        val manager = tvInputManager
        if (manager == null) {
            txtStatus.text = "System nie udostępnia TvInputManager. Kliknij 'Diagnostyka'."
            return
        }

        val allInputs = manager.tvInputList ?: emptyList()
        hdmiInputs = allInputs.filter { it.type == TvInputInfo.TYPE_HDMI }
            .ifEmpty { allInputs.filter { it.isPassthroughInput } }

        if (hdmiInputs.isEmpty()) {
            txtStatus.text = "Nie wykryto wejść HDMI w TvInputManager. Kliknij 'Diagnostyka'."
            return
        }

        tuneCurrentInput()
    }

    private fun tuneCurrentInput() {
        if (hdmiInputs.isEmpty()) return
        val input = hdmiInputs[currentInputIndex]
        val uri = TvContract.buildChannelUriForPassthroughInput(input.id)
        tvView.reset()
        tvView.tune(input.id, uri)
        tvView.setStreamVolume(if (syncEngineActive) 0.0f else 1.0f)
        txtStatus.text = "Przełączono na: ${input.loadLabel(this)} (${input.id})"
    }

    private fun switchToNextInput() {
        if (hdmiInputs.isEmpty()) {
            discoverAndTuneHdmi()
            return
        }
        currentInputIndex = (currentInputIndex + 1) % hdmiInputs.size
        tuneCurrentInput()
    }

    private fun toggleAudioSyncEngine() {
        if (!syncEngineActive) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) {
                requestNeededPermissions()
                return
            }
            tvView.setStreamVolume(0.0f)
            audioDelayEngine.start { status ->
                runOnUiThread { txtStatus.text = status }
            }
            syncEngineActive = true
            btnToggleEngine.text = "Silnik Sync: WŁ"
        } else {
            audioDelayEngine.stop()
            tvView.setStreamVolume(1.0f)
            syncEngineActive = false
            btnToggleEngine.text = "Silnik Sync: WYŁ"
            txtStatus.text = "Powrót do natywnego dźwięku HDMI (0 ms)"
        }
    }

    private fun updateDelay(ms: Int) {
        val clamped = ms.coerceIn(0, 1000)
        audioDelayEngine.setDelayMs(clamped)
        txtDelayValue.text = "Opóźnienie dźwięku: +$clamped ms"
        if (seekDelay.progress != clamped) seekDelay.progress = clamped
        prefs.edit().putInt("audio_delay_ms", clamped).apply()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (diagContainer.visibility == View.VISIBLE && keyCode == KeyEvent.KEYCODE_BACK) {
            diagContainer.visibility = View.GONE
            return true
        }

        // Gdy OSD jest widoczne, pozwalamy na normalną nawigację po przyciskach i suwaku
        if (osdPanel.visibility == View.VISIBLE) {
            if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_MENU) {
                osdPanel.visibility = View.GONE
                return true
            }
            if (currentFocus == seekDelay) {
                if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    updateDelay(audioDelayEngine.getDelayMs() + 10)
                    scheduleHideOsd()
                    return true
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    updateDelay(audioDelayEngine.getDelayMs() - 10)
                    scheduleHideOsd()
                    return true
                }
            }
            scheduleHideOsd()
            return super.onKeyDown(keyCode, event)
        }

        // Gdy OSD jest ukryte, pilot służy do szybkiej korekcji opóźnienia
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MENU -> {
                osdPanel.visibility = View.VISIBLE
                btnToggleEngine.requestFocus()
                scheduleHideOsd()
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                showOsdAndAdjustDelay(+10)
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                showOsdAndAdjustDelay(-10)
                true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                showOsdAndAdjustDelay(+50)
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                showOsdAndAdjustDelay(-50)
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    private fun showOsdAndAdjustDelay(deltaMs: Int) {
        osdPanel.visibility = View.VISIBLE
        seekDelay.requestFocus()
        updateDelay(audioDelayEngine.getDelayMs() + deltaMs)
        scheduleHideOsd()
    }

    private fun scheduleHideOsd() {
        uiHandler.removeCallbacks(hideOsdRunnable)
        uiHandler.postDelayed(hideOsdRunnable, 6000)
    }

    private fun updateDiagnostics() {
        val sb = StringBuilder()
        sb.append("=== TV INPUTS (HDMI / TIF) ===\n")
        val all = tvInputManager?.tvInputList ?: emptyList()
        if (all.isEmpty()) {
            sb.append("Brak zarejestrowanych TvInputInfo.\n")
            sb.append("Wskazówka: Allwinner H726 może używać własnej aplikacji HDMI (np. com.softwinner.awlivetv).\n")
        } else {
            all.forEach { info ->
                sb.append("ID: ${info.id}\n")
                sb.append("  Label: ${info.loadLabel(this)}, Type: ${info.type}, Passthrough: ${info.isPassthroughInput}\n")
            }
        }
        sb.append("\n=== WEJŚCIA AUDIO ===\n")
        sb.append(audioDelayEngine.getInputDevicesSummary())
        txtDiagInfo.text = sb.toString()
    }

    private fun requestNeededPermissions() {
        val needed = listOf(Manifest.permission.RECORD_AUDIO)
            .filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), 100)
        }
    }

    private fun enableFullScreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    override fun onDestroy() {
        super.onDestroy()
        uiHandler.removeCallbacks(hideOsdRunnable)
        audioDelayEngine.stop()
        tvView.reset()
    }
}
