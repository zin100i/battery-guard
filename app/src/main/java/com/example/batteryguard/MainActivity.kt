package com.example.batteryguard

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.os.*
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.example.batteryguard.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: SharedPreferences

    private val intervalValues = intArrayOf(1, 2, 5, 10, 15, 30)

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val percent = (level * 100f / scale).toInt()

            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                           status == BatteryManager.BATTERY_STATUS_FULL

            val chargingText = if (charging) "충전 중 \uD83D\uDD0C" else "충전 안 함"
            binding.tvBatteryLevel.text = "현재 배터리: $percent%  ($chargingText)"

            val threshold = prefs.getInt(BatteryMonitorService.PREF_THRESHOLD, 80)
            binding.tvWarningState.text = when {
                !charging -> "케이블 미연결"
                percent >= threshold -> "⚠️ 임계값 초과 — 알림 전송 중"
                else -> "정상 (${threshold}% 미만)"
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = getSharedPreferences(BatteryMonitorService.PREF_NAME, Context.MODE_PRIVATE)

        setupThresholdSeekBar()
        setupIntervalSpinner()
        setupAlertTypeRadio()
        setupServiceToggle()
        loadSettings()
        requestNotificationPermission()
    }

    override fun onResume() {
        super.onResume()
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        // Sync toggle with actual service state
        binding.switchMonitor.isChecked = prefs.getBoolean(BatteryMonitorService.PREF_ENABLED, false)
    }

    override fun onPause() {
        super.onPause()
        unregisterReceiver(batteryReceiver)
    }

    private fun setupThresholdSeekBar() {
        binding.seekBarThreshold.min = 50
        binding.seekBarThreshold.max = 100
        binding.seekBarThreshold.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                binding.tvThresholdValue.text = "$progress%"
                if (fromUser) prefs.edit().putInt(BatteryMonitorService.PREF_THRESHOLD, progress).apply()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) {}
            override fun onStopTrackingTouch(seekBar: SeekBar) {}
        })
    }

    private fun setupIntervalSpinner() {
        val labels = arrayOf("1분", "2분", "5분", "10분", "15분", "30분")
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, labels)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.spinnerInterval.adapter = adapter

        binding.spinnerInterval.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>, view: android.view.View?, pos: Int, id: Long) {
                prefs.edit().putInt(BatteryMonitorService.PREF_INTERVAL, intervalValues[pos]).apply()
            }
            override fun onNothingSelected(parent: AdapterView<*>) {}
        }
    }

    private fun setupAlertTypeRadio() {
        binding.rgAlertType.setOnCheckedChangeListener { _, checkedId ->
            val type = when (checkedId) {
                R.id.rbSound -> BatteryMonitorService.ALERT_SOUND
                R.id.rbVibration -> BatteryMonitorService.ALERT_VIBRATION
                else -> BatteryMonitorService.ALERT_BOTH
            }
            prefs.edit().putInt(BatteryMonitorService.PREF_ALERT_TYPE, type).apply()
        }
    }

    private fun setupServiceToggle() {
        binding.switchMonitor.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(BatteryMonitorService.PREF_ENABLED, isChecked).apply()
            if (isChecked) {
                ContextCompat.startForegroundService(this, Intent(this, BatteryMonitorService::class.java))
                binding.tvServiceStatus.text = "● 모니터링 중"
                binding.tvServiceStatus.setTextColor(getColor(R.color.status_on))
            } else {
                stopService(Intent(this, BatteryMonitorService::class.java))
                binding.tvServiceStatus.text = "○ 꺼짐"
                binding.tvServiceStatus.setTextColor(getColor(R.color.status_off))
            }
        }
    }

    private fun loadSettings() {
        val threshold = prefs.getInt(BatteryMonitorService.PREF_THRESHOLD, 80)
        binding.seekBarThreshold.progress = threshold
        binding.tvThresholdValue.text = "$threshold%"

        val savedInterval = prefs.getInt(BatteryMonitorService.PREF_INTERVAL, 5)
        val idx = intervalValues.indexOfFirst { it == savedInterval }.coerceAtLeast(0)
        binding.spinnerInterval.setSelection(idx)

        when (prefs.getInt(BatteryMonitorService.PREF_ALERT_TYPE, BatteryMonitorService.ALERT_BOTH)) {
            BatteryMonitorService.ALERT_SOUND -> binding.rgAlertType.check(R.id.rbSound)
            BatteryMonitorService.ALERT_VIBRATION -> binding.rgAlertType.check(R.id.rbVibration)
            else -> binding.rgAlertType.check(R.id.rbBoth)
        }

        val enabled = prefs.getBoolean(BatteryMonitorService.PREF_ENABLED, false)
        binding.switchMonitor.isChecked = enabled
        if (enabled) {
            binding.tvServiceStatus.text = "● 모니터링 중"
            binding.tvServiceStatus.setTextColor(getColor(R.color.status_on))
        } else {
            binding.tvServiceStatus.text = "○ 꺼짐"
            binding.tvServiceStatus.setTextColor(getColor(R.color.status_off))
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
            }
        }
    }
}
