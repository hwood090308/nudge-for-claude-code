# Claude Focus

**Claude Code가 일하는 동안 폰을 보다가, 작업이 끝나면 폰이 알아서 화면을 덮고 영상을 멈춰 줘요.**

Claude Code에 일을 맡기고 기다리는 동안 유튜브나 릴스를 보다 보면, 작업이 끝난 줄도 모르고 10분, 20분이 지나가요.
Claude Focus는 작업이 끝나는 순간 폰 화면을 덮고 영상을 멈춰서 PC로 돌아가게 도와줘요. 내가 얼마나 늦게 돌아오는지도 기록해 줘요.

> Anthropic이 만든 공식 앱이 아니에요. Claude Code의 [훅(hooks)](https://docs.claude.com/en/docs/claude-code/hooks) 기능을 쓰는 개인 프로젝트예요.

## 이런 걸 해요

- **작업이 끝나면 폰 화면 덮기**: 유튜브, 릴스, 틱톡 등 어떤 앱 위에서든 화면 전체를 덮어요.
- **영상 멈추기**: 일시정지 신호를 보내요. 그 신호를 무시하는 앱이면 덮여 있는 동안만 소리를 꺼요.
- **알림 기준 정하기**: 폰에서 10초부터 10분까지 골라요. 기준보다 빨리 끝난 작업은 알리지 않아요.
- **기다릴 때도 알림**: 작업 도중 Claude가 권한 확인을 기다리면 그때도 알려 줘요.
- **기록과 통계**: Claude가 일한 시간과, 끝난 뒤 내가 돌아오기까지 걸린 시간을 PC에 기록해요.

`claude-focus stats`를 실행하면 이렇게 보여요 (예시 숫자).

```
최근 7일 (12/14 ~ 12/20)

Claude 작업
  횟수 42회 · 합계 3시간 12분 · 평균 4분 34초 · 가장 긴 작업 25분 3초

끝난 뒤 돌아오기까지 (폰으로 알림을 보낸 작업) · 15회
  평균 2분 10초 · 중간값 1분 5초 · 가장 늦게 12분 0초 · 합계 32분 30초
```

## 설치

[Releases](../../releases)에서 파일을 받으세요.

### 1. PC (Windows / Mac / Linux)

| OS | 파일 |
|---|---|
| Windows | `claude-focus-windows.exe` |
| Mac (Apple 칩) | `claude-focus-mac-arm64` |
| Mac (Intel) | `claude-focus-mac-amd64` |
| Linux | `claude-focus-linux-amd64` |

받은 파일을 **인자 없이 한 번 실행**하면 설치가 끝나요.
- 실행 파일을 `~/.claude-focus/bin/`에 복사해요.
- `~/.claude/settings.json`에 훅 3개를 추가해요. 기존 설정은 그대로 두고, 원본은 `settings.json.bak-claude-focus`로 백업해요.
- **연결 코드**(예: `ABCD-EFGH-JKLM`)를 보여 주고 폰 연결을 10분 동안 기다려요.

> **Windows**: 코드 서명이 없는 실행 파일이라 "Windows의 PC 보호" 창이 떠요. **추가 정보 → 실행**을 누르세요.
> **Mac**: 터미널에서 아래 두 명령을 먼저 실행하세요.
> ```
> xattr -d com.apple.quarantine claude-focus-mac-arm64
> chmod +x claude-focus-mac-arm64
> ```

훅은 **새로 연 Claude Code 세션부터** 적용돼요.

### 2. 안드로이드 폰

1. `claude-focus.apk`를 설치해요. "출처를 알 수 없는 앱"은 허용해 주세요.
2. PC에 나온 연결 코드를 넣고 **연결하기**를 눌러요. PC 창에 "연결됐어요"가 뜨면 성공이에요.
3. 앱에서 권한 세 가지를 켜요.
   - **다른 앱 위에 표시**: 화면을 덮으려면 꼭 필요해요.
   - **알림**
   - **배터리 최적화 제외**: 오래 켜 둬도 연결이 끊기지 않게 해 줘요.
4. PC에서 `claude-focus test`를 실행해서 화면이 덮이는지 확인해요.

안드로이드 8.0 이상에서 동작해요. iPhone은 지원하지 않아요.

## PC 명령

설치하면 `~/.claude-focus/bin/claude-focus`(Windows는 `.exe`)로 실행할 수 있어요.

| 명령 | 하는 일 |
|---|---|
| `claude-focus code` | 연결 코드 보기 |
| `claude-focus pair` | 폰 연결 다시 기다리기 |
| `claude-focus test` | 폰으로 테스트 알림 보내기 |
| `claude-focus stats [일수]` | 최근 통계 (기본 7일) |
| `claude-focus min <초>` | 이보다 짧은 작업은 폰에 보내지 않기 (기본 10초) |
| `claude-focus status` | 설치 상태 보기 |
| `claude-focus uninstall` | 훅 빼기 (기록은 `~/.claude-focus`에 남아요) |

완전히 지우려면 `uninstall`을 실행한 뒤 `~/.claude-focus` 폴더를 지우고, 폰 앱도 삭제하세요.

## 어떻게 동작하나요

```
Claude Code ──훅──▶ claude-focus (PC) ──HTTPS──▶ ntfy.sh ──▶ 폰 앱 ──▶ 화면 덮기 + 영상 멈춤
```

- PC 앱은 Claude Code의 `UserPromptSubmit`, `Stop`, `Notification` 훅으로 불려요.
  - 시각을 `~/.claude-focus/events.jsonl`에 기록하고, 작업이 끝나면 메시지를 보내요.
- 메시지는 공개 중계 서버 [ntfy.sh](https://ntfy.sh)를 거쳐요. 폰 앱은 백그라운드에서 이 서버에 계속 연결해 두고 기다려요.
- 폰 화면이 꺼져 있으면 화면은 덮지 않고 알림만 보내요.
- 10분보다 오래된 메시지로는 화면을 덮지 않아요.
- 끝난 뒤 3시간 넘게 돌아오지 않은 경우는 자리를 떠난 것으로 보고 통계에서 빼요.

### 개인정보

- 기록은 전부 내 PC(`~/.claude-focus`)에만 남아요. 따로 만든 서버나 수집하는 곳은 없어요.
- 폰으로 보내는 내용은 **작업 시간과 작업 폴더 이름**뿐이에요. 프롬프트나 코드는 보내지 않아요.
- ntfy.sh 토픽 이름은 연결 코드로 만들어요. 코드는 무작위 12자라 추측하기 어렵지만, **코드를 아는 사람은 알림 내용을 볼 수 있으니** 공유하지 마세요.
- 직접 운영하는 ntfy 서버를 쓰고 싶으면 PC에서는 `CF_RELAY` 환경 변수를 바꾸면 돼요. 폰에서는 `Prefs.RELAY` 값을 바꿔 빌드해야 해요.

## 직접 빌드하기

**PC** (Go 1.22 이상, 외부 라이브러리 없음)
```
cd pc
go build -o claude-focus .
```
Mac용은 `GOOS=darwin GOARCH=arm64 go build -o claude-focus-mac-arm64 .`처럼 빌드해요.

**안드로이드** (JDK 17 이상, Android SDK 37)
```
cd android
echo sdk.dir=<Android SDK 경로> > local.properties
./gradlew assembleRelease
```
서명된 APK가 필요하면 `keystore.properties.example`을 `keystore.properties`로 복사해서 채우세요. 없으면 서명 안 된 APK가 나와요.

## 디자인

폰 앱 UI에는 당근의 [SEED Design](https://github.com/daangn/seed-design)(Apache-2.0) 라이트 테마 토큰 값을 옮겨 썼어요.
- 옮긴 값: 색, 글자 크기, 간격, 모서리, Switch·Chip·List 치수
- 코드 위치: `Seed.java`, `SeedSwitch.java`
- 당근의 로고나 상표는 쓰지 않았어요.

## 라이선스

[MIT](LICENSE)

---

### English

Claude Focus pauses whatever you're watching on your Android phone when a Claude Code task on your PC finishes.
- A small Go binary hooks into Claude Code (`UserPromptSubmit` / `Stop` / `Notification`) and logs task and return times locally.
- When a task ends, it sends a message through [ntfy.sh](https://ntfy.sh). The Android app then covers the screen, sends a pause key, and mutes media if needed.
- Install by running the PC binary once and typing the pairing code into the app. Not affiliated with Anthropic.
