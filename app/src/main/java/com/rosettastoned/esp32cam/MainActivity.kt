package com.rosettastoned.esp32cam

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Phone
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.all { it }) {
            viewModel.startProvision()
        } else {
            viewModel.onPermissionDenied()
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        viewModel.startServer()
    }

    private fun startServerWithPermissionCheck() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.startServer()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                AppScreen(
                    viewModel = viewModel,
                    haptic = { haptic() },
                    onProvisionClick = {
                        haptic()
                        if (viewModel.hasBlePermissions()) {
                            viewModel.startProvision()
                        } else {
                            permissionLauncher.launch(viewModel.requiredPermissions())
                        }
                    },
                    onStartServerClick = {
                        haptic()
                        viewModel.startServer()
                    },
                    onStopServerClick = {
                        haptic()
                        viewModel.stopServer()
                    }
                )
            }
        }
        startServerWithPermissionCheck()
    }

    private fun haptic() {
        if (!viewModel.hapticsEnabled) return
        val vibrator = if (Build.VERSION.SDK_INT >= 31) {
            (getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(VIBRATOR_SERVICE) as Vibrator
        }
        if (Build.VERSION.SDK_INT >= 26) {
            vibrator.vibrate(VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(40)
        }
    }
}

private enum class Tab(val label: String) {
    HOME("홈"),
    DEVICE("기기"),
    SETTINGS("설정")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppScreen(
    vm: MainViewModel,
    haptic: () -> Unit,
    onProvisionClick: () -> Unit,
    onStartServerClick: () -> Unit,
    onStopServerClick: () -> Unit
) {
    var selectedTab by remember { mutableStateOf(Tab.HOME) }

    Scaffold(
        topBar = { TopAppBar(title = { Text("ESP32 Vision TTS") }) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == Tab.HOME,
                    onClick = { haptic(); selectedTab = Tab.HOME },
                    icon = { Icon(Icons.Filled.Home, contentDescription = null) },
                    label = { Text(Tab.HOME.label) }
                )
                NavigationBarItem(
                    selected = selectedTab == Tab.DEVICE,
                    onClick = { haptic(); selectedTab = Tab.DEVICE },
                    icon = { Icon(Icons.Filled.Phone, contentDescription = null) },
                    label = { Text(Tab.DEVICE.label) }
                )
                NavigationBarItem(
                    selected = selectedTab == Tab.SETTINGS,
                    onClick = { haptic(); selectedTab = Tab.SETTINGS },
                    icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                    label = { Text(Tab.SETTINGS.label) }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (selectedTab) {
                Tab.HOME -> HomeTab(vm, haptic, onStartServerClick, onStopServerClick)
                Tab.DEVICE -> DeviceTab(vm, haptic, onProvisionClick)
                Tab.SETTINGS -> SettingsTab(vm, haptic)
            }
        }
    }
}

@Composable
private fun HomeTab(
    vm: MainViewModel,
    haptic: () -> Unit,
    onStartServerClick: () -> Unit,
    onStopServerClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("서버 상태: ${vm.serverStatus}")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onStartServerClick) {
                    Text("전송 대기 시작")
                }
                TextButton(onClick = onStopServerClick) {
                    Text("중지")
                }
            }
            Text(
                "화면이 꺼져도 서비스가 유지되며 분석 결과를 음성으로 안내합니다.",
                style = MaterialTheme.typography.bodySmall
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val image = vm.latestImage
            if (image != null) {
                Image(
                    bitmap = image.asImageBitmap(),
                    contentDescription = "ESP32에서 받은 최근 사진",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp)
                )
            } else {
                Text("ESP32의 첫 촬영을 기다리는 중...")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { haptic(); vm.analyzeCurrentImage() }) {
                    Text("다시 분석")
                }
                TextButton(onClick = { haptic(); vm.replayTts() }) {
                    Text("다시 듣기")
                }
                TextButton(onClick = { haptic(); vm.stopTts() }) {
                    Text("재생 중지")
                }
            }
            if (vm.isAnalyzing) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp))
                    Text("분석 중...")
                }
            }
            vm.errorMessage?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
            }
        }

        Column {
            Text("분석 결과", style = MaterialTheme.typography.titleMedium)
            Text(vm.analysisText.ifBlank { "아직 결과가 없습니다." })
        }
    }
}

@Composable
private fun DeviceTab(
    vm: MainViewModel,
    haptic: () -> Unit,
    onProvisionClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("ESP32 WiFi 설정 (BLE)", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = vm.bleSsid,
                onValueChange = { vm.bleSsid = it },
                label = { Text("핫스팟 이름 (SSID)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = vm.blePass,
                onValueChange = { vm.blePass = it },
                label = { Text("핫스팟 비밀번호") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = vm.phoneIp,
                    onValueChange = { vm.phoneIp = it },
                    label = { Text("폰 IP") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = vm.phonePort,
                    onValueChange = { vm.phonePort = it },
                    label = { Text("포트") },
                    singleLine = true,
                    modifier = Modifier.size(width = 100.dp, height = 64.dp)
                )
            }
            Button(onClick = onProvisionClick, enabled = !vm.isProvisioning) {
                Text(if (vm.isProvisioning) "전송 중..." else "ESP32로 전송")
            }
            vm.bleStatus?.let {
                Text(it, color = MaterialTheme.colorScheme.primary)
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("여분 버튼(2번) 기능", style = MaterialTheme.typography.titleMedium)
            listOf(
                "replay" to "마지막 안내 다시 듣기",
                "detail" to "같은 사진 더 자세히 설명",
                "ocr" to "사진 속 글자 읽기 (OCR)"
            ).forEach { (action, label) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    RadioButton(
                        selected = vm.button2Action == action,
                        onClick = { haptic(); vm.updateButton2Action(action) }
                    )
                    Text(label)
                }
            }
        }
    }
}

@Composable
private fun SettingsTab(vm: MainViewModel, haptic: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("분석", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = vm.apiKey,
                onValueChange = { vm.apiKey = it },
                label = { Text("API 키") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { haptic(); vm.applyProviderPreset("openai") }) {
                    Text("OpenAI")
                }
                TextButton(onClick = { haptic(); vm.applyProviderPreset("mistral") }) {
                    Text("Mistral")
                }
                TextButton(onClick = { haptic(); vm.applyProviderPreset("google") }) {
                    Text("Google")
                }
            }
            OutlinedTextField(
                value = vm.apiBaseUrl,
                onValueChange = { vm.apiBaseUrl = it },
                label = { Text("API 주소 (baseUrl)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = vm.apiModel,
                onValueChange = { vm.apiModel = it },
                label = { Text("모델명") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = vm.prompt,
                onValueChange = { vm.prompt = it },
                label = { Text("분석 프롬프트") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("받으면 자동 분석")
                Switch(
                    checked = vm.autoAnalyze,
                    onCheckedChange = { haptic(); vm.autoAnalyze = it }
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("피드백", style = MaterialTheme.typography.titleMedium)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("인앱 햅틱 진동")
                Switch(
                    checked = vm.hapticsEnabled,
                    onCheckedChange = { haptic(); vm.updateHapticsEnabled(it) }
                )
            }
            Text(
                "버튼을 누르거나 항목을 선택할 때 짧게 진동합니다.",
                style = MaterialTheme.typography.bodySmall
            )
        }

        Spacer(Modifier.height(16.dp))
    }
}
