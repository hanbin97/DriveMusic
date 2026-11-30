# DriveMusic migration base

This branch is based on the upstream SimpMusic repository.

- Upstream: https://github.com/maxrave-dev/SimpMusic
- Source branch: dev
- Listen Together implementation: existing SimpMusic + pinned core submodule
- Browser guest client: Firebase Hosting, with catalog lookups handled by the host.
- Premium quality: preserve SimpMusic's existing Premium-aware stream selection; do not replace the playback engine.

The original Metrolist-based DriveMusic history is preserved in the remote backup branch:
`origin/backup/metrolist-before-simpmusic-2026-11-28`

Do not replace main until the migration branch builds and the app is installed and tested on the user's Galaxy S22+.

## 호스트 작업 브랜치

`codex/drivemusic`은 `test/drivemusic-device`의 호스트 재생 코드를 이어받는다. 호스트 홈에 현재 곡, 재생 포맷의 비트레이트 및 샘플레이트, 재생/일시정지, 다음 곡, 검색, 설정과 신청 목록을 표시한다. 기존 검색 결과에서 곡을 고르면 순차 대기열에 추가된다.

Android 앱을 처음 열면 YouTube 계정 연결과 Firebase 방 설정이 순서대로 표시된다. 이 버전에서 Firebase 비밀번호로 한 번 연결하면 앱은 Firebase 갱신 토큰을 Android Keystore의 키로 암호화해 보관한다. 같은 YouTube 로그인 세션으로 앱을 다시 열면 저장된 토큰으로 Firebase에 연결하고 활성 방을 재사용하거나 새 방을 연다. 로그인이 바뀌거나 토큰이 만료되면 다시 연결한다. Firebase 비밀번호는 저장하지 않는다. 현재 APK의 홈에서는 상단에 참여 QR이 표시된다. 신청곡 목록 오른쪽으로 옮기는 다음 시안은 PROJECT_HANDOFF.md를 참고한다. QR을 누르면 확대 화면에서 링크를 복사하거나 방을 종료할 수 있다.

호스트에서 직접 선택한 곡의 재생은 기존 SimpMusic의 스트림 선택을 사용한다. Android 호스트에서 방을 열 때 같은 YouTube Music 계정의 활성 Premium 가입을 직접 확인하면 동승자 신청곡이 순차 대기열에 추가된다. 신청곡은 호스트의 로컬 오디오 출력으로 재생되며 차량 Bluetooth에서도 시험할 수 있다.

호스트는 [YouTube 가입 관리](https://www.youtube.com/paid_memberships)에서 가입 상태를 직접 확인한다. 앱은 확인을 방과 현재 로그인에 묶어 메모리에 보관한다. 재생 직전에 얻은 오디오 포맷 중 Opus 774를 우선 사용하고, 774 포맷이 없으면 AAC 141을 사용한다. 두 포맷을 사용할 수 없거나 재생에 실패하면 해당 곡을 건너뛴다. 신청곡 재생 경로는 일반 캐시·다운로드·영상·라이브·Cast와 분리되어 있다. 방을 닫거나 로그인이 바뀌면 해당 방의 신청곡을 지운다.

## Firebase 프로젝트 설정

1. DriveMusic 전용 Firebase 프로젝트에 Realtime Database와 Hosting을 만들고 웹 앱을 등록한다. 기본 Hosting의 `/__/firebase/init.json`에 `apiKey`와 `databaseURL`이 모두 있는지 확인한다.
2. Authentication에서 **이메일/비밀번호**와 **익명**을 활성화한다. Authentication에 호스트 전용 이메일 계정을 생성하고, 해당 UID를 Realtime Database의 `hosts/<UID>`에 불리언 값 `true`로 넣는다. 호스트 비밀번호에는 전용 비밀번호를 사용한다.
3. Firebase CLI에서 `firebase deploy --only database,hosting --project <프로젝트-ID>`를 실행한다. 이 명령은 지정한 프로젝트의 Realtime Database 규칙과 기본 Hosting을 교체한다.
4. 앱을 열고 YouTube Music에 로그인한다. 이어지는 Firebase 연결 화면에서 공식 페이지로 같은 계정의 Premium 가입 상태를 확인하고 확인란을 선택한다. `<프로젝트-ID>.web.app`과 Firebase 호스트 이메일·비밀번호를 입력한 뒤 방을 연다. 설정을 완료한 기기에서 새 방을 열 때는 홈에서 **방 만들기**를 누른다.
5. 모바일 데이터를 쓰는 동승자 휴대전화로 QR을 열고 검색, 인기곡, 신청 결과, 호스트 대기열을 확인한다. 호스트가 **방 종료**를 누르면 게스트 접근이 차단된다.

방은 약 40분 동안 열리고 방마다 최대 12개의 게스트 슬롯이 있다. 브라우저가 30초마다 접속 상태를 갱신하며 호스트는 최근 75초에 신호가 들어온 슬롯만 참여자로 집계한다. 같은 브라우저는 익명 UID를 재사용하며 같은 방에 다시 접속할 때 기존 슬롯과 요청을 복구할 수 있다. 호스트가 강제 종료되면 서버 규칙이 만료 후 게스트 접근을 차단한다. 정리되지 않은 방 데이터는 콘솔에서 삭제할 수 있다.

동승자 검색은 YouTube Music 첫 페이지에서 최대 12곡을 반환한다. 방을 연 동안 호스트는 정상 연결에서 약 1초 간격으로 신청을 확인한다. 웹은 응답을 기다릴 때 짧은 간격으로 시작해 확인 간격을 늘린다. 이미 구성한 프로젝트에서 이 검색 업데이트를 적용하려면 호스트 APK를 업데이트하고 `firebase deploy --only database,hosting --project <프로젝트-ID>`로 웹을 배포한다.

Firebase는 방과 요청 전달을 담당한다. RTDB에는 사용자 쿠키, YouTube 토큰, 미디어 URL이 들어가지 않는다. 기본 요금제에서도 사용량 한도에 도달할 수 있으므로 Firebase 콘솔의 Authentication, Hosting 및 Realtime Database 사용량을 확인한다. Firebase에 배포하기 전에 `node --test firebase/test/*.test.mjs`와 로컬 Database 에뮬레이터 대상 `node firebase/test/rules.mjs`를 실행한다. 규칙 테스트는 `127.0.0.1:19000`과 `demo-drivemusic-default-rtdb`만 사용한다.

## APK 빌드 및 설치

1. JDK 21과 Android SDK 플랫폼 37.2를 준비하고 서브모듈을 재귀적으로 내려받는다. 이 작업 폴더에 설치된 SDK를 사용하려면 PowerShell에서 `$env:ANDROID_HOME = Join-Path (Get-Location) '.gradle/android-sdk'`를 설정한다.
2. 새 체크아웃이라면 저장소 루트에서 `git -C core apply ../patches/drivemusic-guest-audio.patch ../patches/drivemusic-guest-search.patch`를 한 번 적용한다. Windows에서 `gradlew.bat --no-daemon :androidApp:assembleDebug`를 실행하거나 GitHub Actions의 **DriveMusic SimpMusic migration check**에서 작업 브랜치 빌드의 **DriveMusic-SimpMusic-debug** 아티팩트를 받는다.
3. `androidApp/build/outputs/apk/`에서 생성한 debug APK 또는 아티팩트에서 압축을 푼 debug APK를 Galaxy로 옮긴다. ABI별 파일이 있다면 `arm64-v8a`를 선택한다.
4. Galaxy에서 APK를 열고 설치에 사용한 앱의 **알 수 없는 앱 설치**를 허용한다. ADB가 연결되어 있으면 `adb install -r <APK>`로도 설치할 수 있다. 같은 패키지의 기존 APK와 서명이 다르면 업데이트 설치가 거부되며, 기존 앱을 제거하면 로컬 데이터도 삭제된다.

## 기기 검증

- 테스트 기기의 첫 실행에서는 **YouTube Music 계정 연결 → Firebase 연결 → 홈** 순으로 넘어가는지 확인한다. 기존 로그인과 설정을 보존해야 하는 기기는 앱 데이터를 삭제하지 않고 업데이트 동작을 확인한다.
- Firebase 연결에 처음 시도할 때 잘못된 비밀번호를 한 번 입력해 오류 안내창이 열리는지 본다. 확인을 닫고 올바른 비밀번호로 다시 시도한 뒤 홈에 참여 QR이 바로 표시되는지 확인한다.
- Galaxy S22+와 S26에서 음악을 검색하고 세 곡을 연속 신청한다. 첫 곡이 즉시 시작되고 나머지 곡이 신청 순서대로 이어지며 마지막 곡 뒤에 멈추는지 확인한다.
- 첫 곡 중에 일시정지하고 신청 목록을 확인한다. 다시 재생할 때까지 다음 곡으로 넘어가지 않아야 한다. **다음 곡**과 **신청곡 정지 및 비우기**도 확인한다.
- 차량 Bluetooth에 연결하고 화면을 잠근 뒤 재생과 자동 전환을 확인한다. Premium 계정 로그인 후 재생 상세의 실제 포맷과 호스트 표시를 비교한다.
- 두 번째 휴대전화에서 QR을 스캔해 곡 두 개를 신청한다. 호스트에서 재생이 시작되고 이후 곡이 순서대로 이어지는지, 홈에 `itag 774` 또는 `itag 141`이 표시되는지 확인한다. 고음질 포맷이 없는 곡은 건너뛰고 다음 곡이 재생되어야 한다.
- 신청곡 재생 도중 방을 종료해 방의 재생 및 대기곡이 제거되는지 확인한다. 호스트가 직접 추가한 곡은 계속 사용할 수 있다.
