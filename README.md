# 지니회의 (jini-meeting)

회의할 때 폰을 회의 탁자에 두고 **소리 시작**만 누르면, 화면이

```
┌────────────────────────────────────────────────┐
│ 회의 내용 · 화자                        한국어 │
├────────────────────────────────────────────────┤
│ (A)  안녕하세요, 오늘 회의는 세 가지 안건입니다 │
│ (B)  네, 먼저 예산부터 보시죠                   │
│ (C)  그래서 다음 안건은                         │
└────────────────────────────────────────────────┘
```

처럼 **화면 너비를 그대로 쓰는 한 칸**에 실제 발화 원문과 화자(A/B/C)를 실시간으로 쌓아 주는
안드로이드 앱입니다. (v1.0.3부터 **한국어 전용**으로 동작하며, 번역·언어 선택 UI는 잠시 주석
처리해 두었습니다. 다시 켈 때는 `Lang.TRANSLATION_ENABLED` 를 true 로 바꾸면 됩니다.)

- **완전 무료 · 온디바이스**: 유료 API 키도, 서버도 없습니다. 음성 인식·화자 구분이 모두
  폰 안에서 돌아가고 회의 내용은 기기 밖으로 나가지 않습니다.
- **화자 구분**: 목소리 지문(3D-Speaker CAM++ 임베딩)으로 발화마다 A, B, C … 를 붙입니다.
- **회의록 복사·저장**: 지금까지의 원문을 한 번에 복사하거나 `다운로드/지니회의` 폴더에
  텍스트 파일로 저장합니다.
- **회의 기록 · 다시 듣기**: 회의를 시작하면 자막과 녹음(`audio.wav`)이 폰에 **자동으로 저장**되고,
  위쪽 **회의 기록** 버튼에서 지난 회의를 골라 **자막 전체를 다시 보고 녹음을 재생(▶/⏸·시크바)**
  하거나 음성을 `다운로드/JiniMeeting` 으로 내보내기·공유할 수 있습니다.
- **방금 끝난 회의 바로 듣기**: 회의를 끝내면 기록 화면으로 들어가지 않아도 **메인 화면 아래에
  재생 카드**(▶/⏸·시크바·현재/전체 시간)가 떠서 그 자리에서 녹음을 들어 볼 수 있습니다.
- **백그라운드 유지**: 회의 중에는 마이크 유형 포그라운드 서비스가 떠 있어 **다른 앱으로 가거나
  화면이 꺼져도** 녹음·자막이 끊기지 않습니다.
- **외부 인터넷 연결 허용 스위치**(기본 켜짐): 끄면 업데이트 확인·모델 내려받기·릴리스 페이지
  열기를 멈추고 폰 안에서 도는 기능(음성 인식·녹음·다시 듣기)만 씁니다.
- **자동 업데이트**: 앱을 열 때 조용히 새 버전을 확인해 백그라운드로 미리 받고, 다 받으면
  알림과 "새 버전이 준비됐어요" 창으로 바로 설치합니다(위 스위치가 켜져 있을 때만).
- **환경설정**: 최신 버전 확인·설치, 음성·화자 모델 준비 상태와 다운로드, 외부 인터넷 연결
  스위치를 관리합니다.

## 어떻게 동작하나

```
마이크 (AudioRecord 16kHz mono, 16bit)
   │
   ├─ audio.wav — 회의 녹음을 그대로 저장 (5초마다 헤더 갱신)
   ▼
Silero VAD — 말소리 구간만 잘라 냄 (배경 소음·침묵 제외)
   │
   ├─ SenseVoice Small (int8) — 받아쓰기 + 언어 자동 판별 (ko/ja/en/zh)
   ├─ 3D-Speaker CAM++ — 발화별 목소리 지문 → A/B/C 클러스터링
   ▼
화면 너비 한 칸에 화자 + 원문 표시 + meeting.json 자동 저장
```

### 저장 구조

```
filesDir/meetings/<회의 id>/
    meeting.json   ← 제목, 시작·종료 시각, 전체 자막(번역 포함), 녹음 길이
    audio.wav      ← 16kHz · 모노 · 16bit PCM 녹음
```

- 자막은 확정 줄이 나올 때마다 1.2초 간격으로 `meeting.json` 에 자동 저장됩니다.
- 앱이 회의 도중에 꺼져도 다음 실행에서 녹음 파일 길이로 기록을 마무리해 목록에 남깁니다
  (목록에 `중간에 끊김` 표시).
- 회의 기록의 `지우기` 를 누르면 폴더째 지워집니다.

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
| ML Kit 번역 언어팩 | 언어쌍마다 ~30MB | Google ML Kit (지금은 한국어 전용이라 쓰지 않음) |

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

`gradle :app:testDebugUnitTest` — 93개

- `SpeakerTrackerTest` — 화자 A/B/C 배정, 짧은 발화 무시, 최대 6명, 초기화
- `TranscriptStoreTest` — 진행 중 발화가 확정 줄로 제자리 교체, 번역 채우기, 언어 전환, 회의록 텍스트
- `MeetingRecordTest` — `meeting.json` 왕복 저장, 깨진 파일 무시, 요약·길이·텍스트 내보내기
- `MeetingStoreTest` — 저장/불러오기/목록/삭제, id 충돌 방지, 도중에 꺼진 회의 복구
- `WavRecorderTest` — WAV 헤더(16kHz 모노 PCM), 길이 계산, 헤더 갱신, 이전 파일 비우기
- `MeetingFormatTest` — 길이·날짜 표기
- `VersionMathTest` — `v1.10.0 > 1.9.9`, 사전 출시판 비교, 잘못된 태그
- `LangTest` — 인식기 언어 코드 매핑, 글자 종류로 언어 추정
- `ModelsTest` — 모델 주소·크기·파일명(실제 배포본 기준)
- `MeetingLayoutTest` (Robolectric + Compose) — 한국어 전용 한 칸 배치(원문이 화면 절반보다 넓게),
  화자 라벨, 번역 칸·언어 버튼이 없음, 녹음 버튼 동작, 방금 끝난 회의 재생 카드, 설정의 외부 인터넷 스위치
- `InternetGateTest` — 외부 인터넷 연결 기본 켜짐·끄면 기억됨, 폰에 있는 파일은 오프라인 사용, 안내 문구
- `HistoryLayoutTest` (Robolectric + Compose) — 회의 기록 목록(날짜·자막 수·녹음 길이), 다시 듣기,
  재생 바(▶/⏸·현재/전체 시간), 저장된 자막 표시

## 개인정보

- 음성은 기기 안에서만 처리합니다. 녹음 파일과 자막은 **폰 안 앱 저장 공간**에 저장되고,
  사용자가 내보내기·공유할 때만 밖으로 나갑니다(모델 다운로드와 업데이트 확인을 위한 GitHub API
  호출 제외 — 설정의 '외부 인터넷 연결 허용'을 끄면 이 통신도 멈춥니다).
- 회의 기록은 앱 안에서 언제든 지울 수 있습니다.

## 라이선스

- sherpa-onnx (Apache-2.0), SenseVoice (모델 라이선스는 배포처 참고), 3D-Speaker (Apache-2.0),
  Google ML Kit (Google 약관). 앱 코드 © 류지니.
