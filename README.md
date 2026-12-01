# 지니회의 (jini-meeting)

회의할 때 폰을 회의 탁자에 두고 **소리 시작**만 누르면, 화면이

```
┌──────────────────────────┬──────────────────────────┐
│ 원문 · 화자              │ 번역 · 일본어            │
├──────────────────────────┼──────────────────────────┤
│ ④A  안녕하세요, 오늘 회의│ こんにちは、今日の会議     │
│     는 세 가지 안건입니다│ は3つの議題です            │
│ ④B  네, 먼저 예산부터    │ はい、まず予算から         │
│     보시죠               │ 見ましょう                │
└──────────────────────────┴──────────────────────────┘
```

처럼 **왼쪽에 실제 발화 원문과 화자(A/B/C)**, **오른쪽에 그 발화의 번역**을 나란히 실시간으로
쌓아 주는 안드로이드 앱입니다.

- **완전 무료 · 온디바이스**: 유료 API 키도, 서버도 없습니다. 음성 인식·화자 구분·번역이 모두
  폰 안에서 돌아가고 회의 내용은 기기 밖으로 나가지 않습니다.
- **화자 구분**: 목소리 지문(3D-Speaker CAM++ 임베딩)으로 발화마다 A, B, C … 를 붙입니다.
- **번역 언어**: 아래쪽 버튼으로 **한국어 / 일본어 / 영어 / 중국어** 를 즉시 바꿀 수 있고, 언어를
  바꾸면 지난 발화도 그 언어로 다시 번역됩니다.
- **회의록 복사·저장**: 지금까지의 원문+번역을 한 번에 복사하거나 `다운로드/지니회의` 폴더에
  텍스트 파일로 저장합니다.
- **환경설정**: GitHub Releases 로 최신 버전을 확인해 업데이트 링크를 열고, 음성·화자 모델과
  번역 언어팩의 준비 상태·다운로드를 관리합니다.

## 어떻게 동작하나

```
마이크 (AudioRecord 16kHz mono)
   │
   ▼
Silero VAD — 말소리 구간만 잘라 냄 (배경 소음·침묵 제외)
   │
   ├─ SenseVoice Small (int8) — 받아쓰기 + 언어 자동 판별 (ko/ja/en/zh)
   ├─ 3D-Speaker CAM++ — 발화별 목소리 지문 → A/B/C 클러스터링
   ▼
ML Kit On-Device Translation — 선택한 언어로 번역
   ▼
왼쪽(원문·화자) / 오른쪽(번역) 나란히 표시
```

- 발화가 이어지는 동안에는 1.6초마다 중간 결과를 올려 **말하는 도중에도 글자가 따라옵니다**
  (기울임 글씨). 발화가 끝나면(0.35초 침묵) 확정 줄로 바뀌고 화자 라벨이 붙습니다.
- 화자는 최대 6명(A~F)까지 나눕니다. 0.7초보다 짧은 발화로는 새 화자를 만들지 않아 잡음으로
  화자가 늘어나는 것을 막습니다.
- `minSdk 26` (Android 8.0), `targetSdk 34`, 휴대폰용 `arm64-v8a` / `armeabi-v7a`.

## 모델 (처음 한 번만 내려받음)

| 모델 | 크기 | 출처 |
| --- | --- | --- |
| Silero VAD | 629KB | APK 에 포함 |
| SenseVoice Small int8 (다국어 인식) | 228MB | [Hugging Face csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17](https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17) |
| 토큰표 | 308KB | 위 저장소 |
| 3D-Speaker CAM++ (화자 임베딩) | 27MB | [sherpa-onnx 릴리스](https://github.com/k2-fsa/sherpa-onnx/releases/tag/speaker-recongition-models) |
| ML Kit 번역 언어팩 | 언어쌍마다 ~30MB | Google ML Kit (처음 번역할 때 자동 다운로드) |

내려받기는 이어받기(Range)·재시도(3회)·진행률 표시를 지원합니다. 큰 모델을 APK 에 넣지 않아
설치 파일은 약 48MB 입니다.

## 빌드

```sh
export JAVA_HOME=/workspace/tools/jdk-17.0.21.1+2      # JDK 17
export ANDROID_HOME=/workspace/tools/android-sdk       # Android SDK 34
gradle :app:assembleDebug
gradle :app:testDebugUnitTest
```

릴리스 서명은 환경변수로 공용 키를 넘깁니다(없으면 release 산출물은 서명 없이 나옵니다).

```sh
SIGNING_KEY_FILE=/path/jini-release.p12 \
SIGNING_STORE_PASS=... SIGNING_ALIAS=jini-release SIGNING_KEY_PASS=... \
gradle :app:assembleRelease
```

## 테스트

`gradle :app:testDebugUnitTest` — 46개

- `SpeakerTrackerTest` — 화자 A/B/C 배정, 짧은 발화 무시, 최대 6명, 초기화
- `TranscriptStoreTest` — 진행 중 발화가 확정 줄로 제자리 교체, 번역 채우기, 언어 전환, 회의록 텍스트
- `VersionMathTest` — `v1.10.0 > 1.9.9`, 사전 출시판 비교, 잘못된 태그
- `LangTest` — 인식기 언어 코드 매핑, 글자 종류로 언어 추정
- `ModelsTest` — 모델 주소·크기·파일명(실제 배포본 기준)
- `MeetingLayoutTest` (Robolectric + Compose) — 원문·번역이 같은 줄에 좌우로 놓이는지, 화자 라벨,
  번역 언어 버튼 4개와 녹음 버튼 동작

## 개인정보

- 음성은 기기 안에서만 처리하고 어디에도 저장·전송하지 않습니다(모델·언어팩 다운로드와
  업데이트 확인을 위한 GitHub API 호출 제외).
- 회의록은 사용자가 복사·저장할 때만 기기에 남습니다.

## 라이선스

- sherpa-onnx (Apache-2.0), SenseVoice (모델 라이선스는 배포처 참고), 3D-Speaker (Apache-2.0),
  Google ML Kit (Google 약관). 앱 코드는 사설 저장소 규칙을 따릅니다.
