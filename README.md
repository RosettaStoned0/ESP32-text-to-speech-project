# ESP32 Vision TTS

시각장애인의 주변 환경 인식을 지원하기 위한 AI 기반 보조 장치 프로젝트.

ESP32-S3 + OV5640으로 촬영한 사진을 안드로이드 폰으로 전송하고, 폰이 vision API로 분석한 뒤 그 결과를 기본 TTS로 읽어줍니다.

## 시스템 구성

```
[ESP32-S3 + OV5640]  --WiFi(폰 핫스팟)-->  [안드로이드 앱]  --HTTPS-->  [OpenAI Vision API]
     촬영 버튼                                  수신 · 분석 · TTS 재생
```

- 폰이 핫스팟을 켜면 ESP32가 핫스팟에 접속해 촬영 사진을 폰의 HTTP 서버로 POST 합니다.
- 앱은 사진을 받으면 vision API로 분석하고, 결과 텍스트를 안드로이드 기본 TTS(한국어)로 재생합니다.
- API 키는 앱 설정 화면에 입력하며 펌웨어에는 포함되지 않습니다. OpenAI(`gpt-4o-mini`)와 Mistral(`pixtral-12b`) 모두 지원하며, base URL과 모델명을 바꿔 다른 OpenAI 호환 API도 쓸 수 있습니다.

## 하드웨어

- ESP32-S3 (PSRAM 8MB, 예: Freenove ESP32-S3-WROOM CAM 보드)
- OV5640 카메라 모듈
- 버튼 2개 (촬영 / 전송)
- 18650 배터리 + 충전 모듈 (선택)

카메라 핀맵(XCLK 15, SIOD 4, SIOC 5, VSYNC 6, HREF 7, PCLK 13, D0~D7 = 11/9/8/10/12/18/17/16)은 ESP32-S3-CAM 계열 보드 기준입니다. 다른 보드를 쓰면 `esp32_cam_sender/esp32_cam_sender.ino` 상단의 `*_GPIO_NUM` 정의를 해당 보드의 핀맵으로 바꿔주면 됩니다.

### 배선 (터미널 버튼 2개 + LED 1개)

코드의 기본 핀 번호 (`CAPTURE_BUTTON` GPIO2, `ANALYZE_BUTTON` GPIO3, `STATUS_LED` GPIO14):

카메라가 GPIO 4~18, 15, 16 등을 사용하므로 LED는 GPIO 14로 배정했습니다 (GPIO 4는 카메라 SIOD로 사용 중).

| 부품 | ESP32-S3 핀 | 배선 |
|---|---|---|
| 촬영 버튼 | GPIO 2 | 한쪽 다리 GPIO 2, 반대쪽 다리 GND (내부 풀업 사용, 저항 불필요) |
| 분석 버튼 | GPIO 3 | 한쪽 다리 GPIO 3, 반대쪽 다리 GND |
| LED + 저항 | GPIO 14 | GPIO 14 → 저항(220Ω~330Ω) → LED 애노드(긴 다리), LED 캐소드 → GND |

### LED 상태 표시

| LED 패턴 | 의미 |
|---|---|
| 빠른 깜빡임 (0.18초 간격) | WiFi 연결 중 / 사진 전송 중 |
| 느린 깜빡임 (0.9초 간격) | 사진 촬영됨 — 분석 버튼 대기 중 |
| 3회 짧게 깜빡임 | 전송 성공 (사진은 자동 삭제됨) |
| 1회 길게 켜짐 (0.6초) | 사진 없이 분석 버튼을 누름 |
| 5회 빠른 깜빡임 | 오류: WiFi 연결 끊김 / 전송 실패 / 촬영 실패(2회) |
| 아주 빠른 깜빡임 (지속) | BLE 프로비저닝 대기 중 또는 카메라 초기화 실패 (10초마다 자동 재시도) |
| 꺼짐 | 대기 상태 (저장된 사진 없음) |

WiFi 연결이 15초 내에 실패하면 프로비저닝 모드로 전환되고, 사용 중 연결이 끊기면 백그라운드에서 10초마다 자동 재연결을 시도합니다. 연결 성공 시 시리얼 모니터에 `gateway ip`가 출력되니 핫스팟 IP가 다른 기종이라면 이 값으로 앱의 폰 IP를 확인하세요.

## 안드로이드 앱

Kotlin + Jetpack Compose 기반이며 [Android Studio](https://developer.android.com/studio)로 빌드합니다.

1. Android Studio에서 이 저장소의 `app/` 프로젝트 열기
2. Gradle 동기화 (래퍼가 없으면 `gradle wrapper` 또는 Android Studio 안내에 따라 진행)
3. 실행(Run) 후 앱에서 설정:
   - API 키 입력 (OpenAI 또는 Mistral)
   - "OpenAI 프리셋" 또는 "Mistral 프리셋" 버튼으로 엔드포인트/모델 자동 설정 (직접 수정도 가능)
   - 포트(기본 8080)와 프롬프트 확인
   - "받으면 자동 분석" 토글 켜기 (ESP32의 분석 버튼 없이 사진이 오면 바로 분석)
   - "전송 대기 시작" 눌러 폰에서 HTTP 서버 구동
4. 폰 핫스팟을 켜고 ESP32를 켜면 자동 연결됩니다

앱 UI:
- 서버 상태 및 포트 안내
- 받은 사진 미리보기
- 분석 결과 텍스트 + 자동 TTS 재생 (다시 듣기 / 재생 중지 버튼)

## 보안 / 운영 팁

- API 키는 SharedPreferences에 저장되며 펌웨어에는 들어가지 않습니다.
- 프로덕션 배포 시에는 직접 api.openai.com을 호출하는 대신, 키를 숨긴 프록시(Cloudflare Worker 등)를 경유하는 구조를 권장합니다.
- 폰 핫스팟 게이트웨이 IP는 기기/버전에 따라 다를 수 있으니 연결이 안 되면 앱의 서버 상태와 핫스팟 설정의 IP를 확인하세요.
